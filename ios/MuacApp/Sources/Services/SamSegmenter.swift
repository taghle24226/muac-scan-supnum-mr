import Foundation
import MuacCore

/// Arm mask at the original image resolution (sensor pixels) plus diagnostics.
struct SamResult {
    var width: Int
    var height: Int
    /// Cleaned binary mask (opening, closing, component containing M).
    var mask: [Bool]
    /// Thresholded decoder output before cleaning (parity tests against PyTorch, as Android rawMask).
    var rawMask: [Bool] = []
    var softMask: FloatMask
    var score: Float
    var encoderMs: Int
    var decoderMs: Int
}

enum SamError: Error { case modelMissing(String), badOutput(String) }

/// ONNX Runtime settings for MobileSAM. `.default` is the configuration validated by the parity tests
/// (SamParityTests); every other value must pass the same parity test before it is used in the app.
/// See docs/pre_anthrovision/MOBILE_MEMORY_OPTIMIZATION.md.
struct SamRuntimeOptions: Equatable {
    enum Accelerator: String, CaseIterable { case cpu, xnnpack, coreml }
    var accelerator: Accelerator = .cpu
    /// Run option `memory.enable_memory_arena_shrinkage=cpu:0`: the CPU arena gives its unused chunks back after each run.
    var shrinkArenaAfterRun = false
    /// Session option `session.use_device_allocator_for_initializers=1`: weights are allocated outside the arena.
    var initializersOutsideArena = false
    /// Configuration used by the app. Arena shrinkage: same masks pixel for pixel as `.baseline`, peak memory 782 → 456 MB
    /// and 704 → 107 MB between images on the simulator (15/12/2026, SamMemoryProfileTests).
    static let `default` = SamRuntimeOptions(shrinkArenaAfterRun: true)
    /// Configuration before the memory work (ONNX Runtime defaults), kept for before/after comparisons.
    static let baseline = SamRuntimeOptions()
}

#if canImport(onnxruntime_objc)
import onnxruntime_objc

/// MobileSAM encoder + decoder with ONNX Runtime (CocoaPods onnxruntime-objc, see ios/Podfile), the same two
/// .onnx files as Android (android/app/src/main/assets/models). Heavy: create once per capture session on a background
/// queue. Not thread-safe. ORT API names to verify against the installed package version.
final class SamSegmenter {
    private let env: ORTEnv
    private let encoder: ORTSession
    private let decoder: ORTSession
    private let config: MeasurementConfig
    private let target: Int

    private let runOptions: ORTRunOptions?
    let runtime: SamRuntimeOptions

    init(config: MeasurementConfig = .default, runtime: SamRuntimeOptions = .default) throws {
        self.config = config
        self.runtime = runtime
        self.target = config.segmentation.samInputSize
        env = try ORTEnv(loggingLevel: .warning)
        let options = try ORTSessionOptions()
        try options.setGraphOptimizationLevel(.all)
        switch runtime.accelerator {
        case .cpu:
            try options.setIntraOpNumThreads(Int32(config.segmentation.onnxThreads))
        case .xnnpack:
            // As on Android: XNNPACK owns the thread pool, ORT's own pool gets 1 thread.
            let x = ORTXnnpackExecutionProviderOptions()
            x.intra_op_num_threads = Int32(config.segmentation.onnxThreads)
            try options.appendXnnpackExecutionProvider(with: x)
            try options.setIntraOpNumThreads(1)
        case .coreml:
            let c = ORTCoreMLExecutionProviderOptions()
            c.createMLProgram = true
            try options.appendCoreMLExecutionProvider(with: c)
            try options.setIntraOpNumThreads(Int32(config.segmentation.onnxThreads))
        }
        if runtime.initializersOutsideArena {
            try options.addConfigEntry(withKey: "session.use_device_allocator_for_initializers", value: "1")
        }
        if runtime.shrinkArenaAfterRun {
            let r = try ORTRunOptions()
            try r.addConfigEntry(withKey: "memory.enable_memory_arena_shrinkage", value: "cpu:0")
            runOptions = r
        } else {
            runOptions = nil
        }
        func model(_ name: String) throws -> String {
            // project.yml bundles android/app/src/main/assets/models as a folder reference: <app>/models/<name>.onnx.
            guard let p = Bundle.main.path(forResource: name, ofType: "onnx", inDirectory: "models")
                    ?? Bundle.main.path(forResource: name, ofType: "onnx") else { throw SamError.modelMissing(name) }
            return p
        }
        encoder = try ORTSession(env: env, modelPath: model("mobile_sam_encoder"), sessionOptions: options)
        decoder = try ORTSession(env: env, modelPath: model("mobile_sam_decoder"), sessionOptions: options)
    }

    /// - Parameter resizedArgb: the image resized so its longest side is samInputSize (SamTransforms.resizedSize);
    ///   `width`/`height` are the ORIGINAL dimensions, in which `arm` is expressed and the mask is returned.
    func segment(resizedArgb: [UInt32], width: Int, height: Int, arm: ArmFrame, prompts: SamTransforms.Prompts) throws -> SamResult {
        // ORTValue / NSData / output dictionaries are autoreleased Objective-C objects: drain them after every image,
        // otherwise repeated segmentations on one thread keep ~30 MB per image alive (measured on the simulator).
        try autoreleasepool {
            try segmentOnce(resizedArgb: resizedArgb, width: width, height: height, arm: arm, prompts: prompts)
        }
    }

    private func segmentOnce(resizedArgb: [UInt32], width: Int, height: Int, arm: ArmFrame, prompts: SamTransforms.Prompts) throws -> SamResult {
        let (rw, rh) = SamTransforms.resizedSize(width: width, height: height, target: target)
        precondition(resizedArgb.count == rw * rh, "expected a \(rw)x\(rh) image")
        let t0 = Date()
        let tensor = SamTransforms.toTensor(argb: resizedArgb, width: rw, height: rh, target: target)
        let input = try ORTValue(tensorData: NSMutableData(bytes: tensor, length: tensor.count * 4), elementType: .float,
                                 shape: [1, 3, NSNumber(value: target), NSNumber(value: target)])
        let encOut = try encoder.run(withInputs: ["image": input], outputNames: Set([try encoder.outputNames()[0]]), runOptions: runOptions)
        guard let emb = encOut.values.first else { throw SamError.badOutput("encoder") }
        let embeddings = try emb.tensorData() as Data
        let t1 = Date()

        let (coords, labels) = SamTransforms.decoderPoints(prompts: prompts, width: width, height: height, target: target)
        let n = labels.count
        func makeTensor(_ values: [Float], _ shape: [Int]) throws -> ORTValue {
            try ORTValue(tensorData: NSMutableData(bytes: values, length: values.count * 4), elementType: .float,
                         shape: shape.map { NSNumber(value: $0) })
        }
        let inputs: [String: ORTValue] = [
            "image_embeddings": try ORTValue(tensorData: NSMutableData(data: embeddings), elementType: .float, shape: [1, 256, 64, 64]),
            "point_coords": try makeTensor(coords, [1, n, 2]),
            "point_labels": try makeTensor(labels, [1, n]),
            "mask_input": try makeTensor([Float](repeating: 0, count: 256 * 256), [1, 1, 256, 256]),
            "has_mask_input": try makeTensor([0], [1]),
            "orig_im_size": try makeTensor([Float(height), Float(width)], [2]),
        ]
        let out = try decoder.run(withInputs: inputs, outputNames: ["masks", "iou_predictions"], runOptions: runOptions)
        guard let masksValue = out["masks"], let iouValue = out["iou_predictions"] else { throw SamError.badOutput("decoder") }
        let iou = floats(try iouValue.tensorData() as Data)
        let best = SamTransforms.bestMaskIndex(iouPredictions: iou)
        let plane = width * height
        let all = floats(try masksValue.tensorData() as Data)
        let logits = Array(all[(best * plane)..<((best + 1) * plane)])
        let t2 = Date()

        let threshold = config.segmentation.maskLogitThreshold
        let raw = SamTransforms.binaryMask(logits: logits, index: 0, width: width, height: height, threshold: threshold)
        let clean = MaskOps.clean(raw, width, height, mid: arm.mid, kernelSize: config.segmentation.morphKernelPx)
        let soft = MaskOps.softMaskFromLogits(logits: logits, cleanMask: clean, width: width, height: height,
                                              logitThreshold: threshold, edgeThreshold: config.geometry.edgeThreshold)
        return SamResult(width: width, height: height, mask: clean, rawMask: raw, softMask: soft, score: iou[best],
                         encoderMs: Int(t1.timeIntervalSince(t0) * 1000), decoderMs: Int(t2.timeIntervalSince(t1) * 1000))
    }

    private func floats(_ data: Data) -> [Float] {
        data.withUnsafeBytes { Array($0.bindMemory(to: Float.self)) }
    }
}
#else
/// Without ONNX Runtime (package not resolved) segmentation is unavailable.
final class SamSegmenter {
    let runtime = SamRuntimeOptions.default
    init(config: MeasurementConfig = .default, runtime: SamRuntimeOptions = .default) throws { throw SamError.modelMissing("onnxruntime-objc") }
    func segment(resizedArgb: [UInt32], width: Int, height: Int, arm: ArmFrame, prompts: SamTransforms.Prompts) throws -> SamResult {
        throw SamError.modelMissing("onnxruntime-objc")
    }
}
#endif
