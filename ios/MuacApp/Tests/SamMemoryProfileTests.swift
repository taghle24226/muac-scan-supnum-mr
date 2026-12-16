import XCTest
import CoreGraphics
import ImageIO
import Darwin
import MuacCore
@testable import MuacScan
#if canImport(onnxruntime_objc)
import onnxruntime_objc
#endif

/// Memory of MobileSAM on iOS (docs/pre_anthrovision/MOBILE_MEMORY_OPTIMIZATION.md).
///
/// - `testComponentBreakdown`: footprint after each step (sessions, tensors, encoder run, decoder run) with ONNX Runtime
///   called directly, to attribute the memory to each component.
/// - `testVariant*`: SamSegmenter with one ONNX Runtime setting changed. Each variant must pass the SAME parity thresholds
///   as SamParityTests (raw IoU > 0.99, cleaned IoU > 0.95 against PyTorch). Run each variant in its own process
///   (`-only-testing:MuacScanTests/SamMemoryProfileTests/testVariantX`) to read its own peak; in one process the peak
///   is shared. With TEST_RUNNER_SAM_DUMP_DIR set, the raw masks are written (1 byte per pixel) for the before/after
///   comparison (research/scripts/compare_sam_masks.py).
/// Simulator numbers are the Mac's memory, not an iPhone's: they rank the variants, they do not predict iPhone RAM.
final class SamMemoryProfileTests: XCTestCase {
    private struct Case: Decodable { let name: String; let width: Int; let height: Int; let shoulder: [Double]; let elbow: [Double] }
    private struct Index: Decodable { let cases: [Case] }

    private var refDir: URL { Bundle(for: SamMemoryProfileTests.self).resourceURL!.appendingPathComponent("sam_reference") }

    private func cases() throws -> [Case] {
        try JSONDecoder().decode(Index.self, from: Data(contentsOf: refDir.appendingPathComponent("index.json"))).cases
    }

    private func argb(_ name: String) throws -> (Int, Int, [UInt32]) {
        let url = refDir.appendingPathComponent(name)
        guard let src = CGImageSourceCreateWithURL(url as CFURL, nil), let img = CGImageSourceCreateImageAtIndex(src, 0, nil) else {
            throw XCTSkip("cannot read \(name)")
        }
        let w = img.width, h = img.height
        var px = [UInt32](repeating: 0, count: w * h)
        px.withUnsafeMutableBytes { buf in
            let ctx = CGContext(data: buf.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
                                space: CGColorSpaceCreateDeviceRGB(),
                                bitmapInfo: CGBitmapInfo.byteOrder32Little.rawValue | CGImageAlphaInfo.premultipliedFirst.rawValue)!
            ctx.draw(img, in: CGRect(x: 0, y: 0, width: w, height: h))
        }
        return (w, h, px)
    }

    private func iou(_ a: [Bool], _ b: [Bool]) -> Double {
        var inter = 0, union = 0
        for i in a.indices { if a[i] && b[i] { inter += 1 }; if a[i] || b[i] { union += 1 } }
        return union == 0 ? 1 : Double(inter) / Double(union)
    }

    private func vmInfo() -> task_vm_info_data_t {
        var info = task_vm_info_data_t()
        var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<integer_t>.size)
        _ = withUnsafeMutablePointer(to: &info) {
            $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) { task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count) }
        }
        return info
    }
    /// Current footprint (what iOS counts against the app), MB.
    private func footprintMb() -> Double { Double(vmInfo().phys_footprint) / 1_048_576 }
    /// Highest footprint since the process started, MB.
    private func peakMb() -> Double { Double(vmInfo().ledger_phys_footprint_peak) / 1_048_576 }

    private func log(_ s: String) { print("SAM_MEMORY \(s)") }

    // MARK: - Component breakdown

    func testComponentBreakdown() throws {
        #if canImport(onnxruntime_objc)
        let config = MeasurementConfig.default
        func path(_ n: String) throws -> String {
            guard let p = Bundle.main.path(forResource: n, ofType: "onnx", inDirectory: "models") else { throw XCTSkip("\(n) missing") }
            return p
        }
        var last = footprintMb()
        func step(_ what: String) { let now = footprintMb(); log(String(format: "step %@: %+.0f MB (footprint %.0f MB, peak %.0f MB)", what, now - last, now, peakMb())); last = now }
        step("start")
        let env = try ORTEnv(loggingLevel: .warning)
        let opts = try ORTSessionOptions()
        try opts.setIntraOpNumThreads(Int32(config.segmentation.onnxThreads))
        try opts.setGraphOptimizationLevel(.all)
        let encoder = try ORTSession(env: env, modelPath: try path("mobile_sam_encoder"), sessionOptions: opts)
        step("encoder session (weights, fp16 file 16.6 MB)")
        let decoder = try ORTSession(env: env, modelPath: try path("mobile_sam_decoder"), sessionOptions: opts)
        step("decoder session (weights, fp16 file 8.4 MB)")

        let c = try cases()[0]
        let (w, h, px) = try argb("\(c.name).png")
        let target = config.segmentation.samInputSize
        let tensor = SamTransforms.toTensor(argb: px, width: w, height: h, target: target)
        let input = try ORTValue(tensorData: NSMutableData(bytes: tensor, length: tensor.count * 4), elementType: .float,
                                 shape: [1, 3, NSNumber(value: target), NSNumber(value: target)])
        step("input tensor 1x3x1024x1024 float32 (Swift array + NSData copy, 2 x 12.6 MB)")
        var embeddings = Data()
        try autoreleasepool {
            let out = try encoder.run(withInputs: ["image": input], outputNames: ["image_embeddings"], runOptions: nil)
            embeddings = try out["image_embeddings"]!.tensorData() as Data
        }
        step("encoder run (arena for activations; embeddings 1x256x64x64 = 4 MB)")
        try autoreleasepool {
            let out = try encoder.run(withInputs: ["image": input], outputNames: ["image_embeddings"], runOptions: nil)
            _ = try out["image_embeddings"]!.tensorData()
        }
        step("encoder second run (arena reused)")
        let arm = (ArmGeometry.frame(shoulder: Landmark(point: Point2(c.shoulder[0], c.shoulder[1]), visibility: 1), elbow: Landmark(point: Point2(c.elbow[0], c.elbow[1]), visibility: 1),
                                     imageHeight: h, config: config.landmarks))
        guard case .ok(let frame) = arm else { throw XCTSkip("arm frame") }
        let (coords, labels) = SamTransforms.decoderPoints(prompts: SamTransforms.armPrompts(arm: frame, config: config.landmarks), width: w, height: h, target: target)
        func t(_ v: [Float], _ s: [Int]) throws -> ORTValue {
            try ORTValue(tensorData: NSMutableData(bytes: v, length: v.count * 4), elementType: .float, shape: s.map { NSNumber(value: $0) })
        }
        var masksBytes = 0
        try autoreleasepool {
            let out = try decoder.run(withInputs: [
                "image_embeddings": try ORTValue(tensorData: NSMutableData(data: embeddings), elementType: .float, shape: [1, 256, 64, 64]),
                "point_coords": try t(coords, [1, labels.count, 2]), "point_labels": try t(labels, [1, labels.count]),
                "mask_input": try t([Float](repeating: 0, count: 256 * 256), [1, 1, 256, 256]),
                "has_mask_input": try t([0], [1]), "orig_im_size": try t([Float(h), Float(w)], [2]),
            ], outputNames: ["masks", "iou_predictions"], runOptions: nil)
            masksBytes = (try out["masks"]!.tensorData() as Data).count
        }
        step(String(format: "decoder run (masks output 1x4x%dx%d float32 = %.1f MB)", h, w, Double(masksBytes) / 1_048_576))
        log(String(format: "swift post-processing per image (computed): logits %.1f MB, raw+clean masks %.1f MB, soft mask %.1f MB",
                   Double(w * h * 4) / 1_048_576, Double(2 * w * h) / 1_048_576, Double(w * h * 4) / 1_048_576))
        log(String(format: "breakdown end: footprint %.0f MB, peak %.0f MB", footprintMb(), peakMb()))
        #else
        throw XCTSkip("ONNX Runtime not in this build")
        #endif
    }

    // MARK: - Variants (each must keep parity)

    private func runVariant(_ name: String, _ runtime: SamRuntimeOptions) throws {
        guard SamSegmenter.runtimeAvailable else { throw XCTSkip("ONNX Runtime not in this build") }
        let config = MeasurementConfig.default
        let dump = ProcessInfo.processInfo.environment["SAM_DUMP_DIR"].map { URL(fileURLWithPath: $0).appendingPathComponent(name) }
        if let d = dump { try FileManager.default.createDirectory(at: d, withIntermediateDirectories: true) }
        let start = footprintMb()
        let t0 = Date()
        let sam = try SamSegmenter(config: config, runtime: runtime)
        let loadMs = Int(Date().timeIntervalSince(t0) * 1000)
        let loaded = footprintMb()
        var raw: [Double] = [], clean: [Double] = [], enc: [Int] = [], dec: [Int] = []
        for c in try cases() {
            let (w, h, px) = try argb("\(c.name).png")
            guard case .ok(let arm) = ArmGeometry.frame(shoulder: Landmark(point: Point2(c.shoulder[0], c.shoulder[1]), visibility: 1),
                                                        elbow: Landmark(point: Point2(c.elbow[0], c.elbow[1]), visibility: 1), imageHeight: h, config: config.landmarks)
            else { XCTFail("arm frame \(c.name)"); continue }
            let r = try sam.segment(resizedArgb: px, width: w, height: h, arm: arm, prompts: SamTransforms.armPrompts(arm: arm, config: config.landmarks))
            raw.append(iou(r.rawMask, try argb("\(c.name)_mask.png").2.map { (($0 >> 16) & 0xFF) > 127 }))
            clean.append(iou(r.mask, try argb("\(c.name)_mask_clean.png").2.map { (($0 >> 16) & 0xFF) > 127 }))
            enc.append(r.encoderMs); dec.append(r.decoderMs)
            if let d = dump {
                try Data(r.rawMask.map { $0 ? 1 : 0 }).write(to: d.appendingPathComponent("\(c.name)_raw.u8"))
                try Data(r.mask.map { $0 ? 1 : 0 }).write(to: d.appendingPathComponent("\(c.name)_clean.u8"))
            }
        }
        let median = { (v: [Int]) in v.sorted()[v.count / 2] }
        log(String(format: "variant %@: load %d ms, encoder median %d ms, decoder median %d ms, footprint start %.0f / loaded %.0f / end %.0f MB, peak %.0f MB, IoU vs PyTorch min raw %.4f clean %.4f",
                   name, loadMs, median(enc), median(dec), start, loaded, footprintMb(), peakMb(), raw.min()!, clean.min()!))
        XCTAssertGreaterThan(raw.min()!, 0.99, "T3.4 \(name)")
        XCTAssertGreaterThan(clean.min()!, 0.95, "T3.5 \(name)")
    }

    /// Stability over successive captures (default options): 5 captures of the 10 reference images with one segmenter,
    /// then 3 captures each with a new segmenter (as after closing and reopening the capture screen). The footprint after
    /// each capture must not drift and the masks must be identical from one capture to the next.
    func testRepeatedCapturesAreStable() throws {
        guard SamSegmenter.runtimeAvailable else { throw XCTSkip("ONNX Runtime not in this build") }
        let config = MeasurementConfig.default
        let inputs = try cases().map { c -> ([UInt32], Int, Int, ArmFrame) in
            let (w, h, px) = try argb("\(c.name).png")
            guard case .ok(let arm) = ArmGeometry.frame(shoulder: Landmark(point: Point2(c.shoulder[0], c.shoulder[1]), visibility: 1),
                                                        elbow: Landmark(point: Point2(c.elbow[0], c.elbow[1]), visibility: 1), imageHeight: h, config: config.landmarks)
            else { throw XCTSkip("arm frame \(c.name)") }
            return (px, w, h, arm)
        }
        func capture(_ sam: SamSegmenter) throws -> [[Bool]] {
            try inputs.map { px, w, h, arm in
                try sam.segment(resizedArgb: px, width: w, height: h, arm: arm, prompts: SamTransforms.armPrompts(arm: arm, config: config.landmarks)).rawMask
            }
        }
        var ends: [Double] = []
        var reference: [[Bool]]? = nil
        // The shared segmenter is released before the new-session captures, as the app releases it when the capture
        // screen closes. Keeping it alive counted two live sessions (~45 MB of weights) as "drift" whenever the
        // allocator had returned the previous test's memory (failure of 16/12/2026: 147 MB -> 203 MB, test order).
        do {
            let shared = try SamSegmenter(config: config, runtime: .default)
            for n in 1...5 {
                let masks = try autoreleasepool { try capture(shared) }
                if let r = reference { XCTAssertEqual(masks, r, "capture \(n) masks differ") } else { reference = masks }
                ends.append(footprintMb())
                log(String(format: "repeated same-session capture %d: footprint %.0f MB, peak %.0f MB", n, footprintMb(), peakMb()))
            }
        }
        for n in 1...3 {
            let masks = try autoreleasepool { () -> [[Bool]] in
                let sam = try SamSegmenter(config: config, runtime: .default)
                return try capture(sam)
            }
            XCTAssertEqual(masks, reference, "new-session capture \(n) masks differ")
            ends.append(footprintMb())
            log(String(format: "repeated new-session capture %d: footprint %.0f MB, peak %.0f MB", n, footprintMb(), peakMb()))
        }
        // Drift inside each series (same session: capture 2 -> 5; new sessions: 1 -> 3), so the release of the shared
        // session between the two series can neither hide nor fake a growth.
        let drift = max(ends[4] - ends[1], ends[7] - ends[5])
        log(String(format: "repeated captures: drift same-session %.1f MB, new-session %.1f MB", ends[4] - ends[1], ends[7] - ends[5]))
        XCTAssertLessThan(drift, 40, "footprint keeps growing over captures")
    }

    func testVariantBaseline() throws { try runVariant("baseline", .baseline) }
    func testVariantDefault() throws { try runVariant("default", .default) }
    func testVariantShrinkArenaInitializers() throws {
        try runVariant("shrink_arena_initializers", SamRuntimeOptions(shrinkArenaAfterRun: true, initializersOutsideArena: true))
    }
    func testVariantXnnpack() throws { try runVariant("xnnpack", SamRuntimeOptions(accelerator: .xnnpack)) }
    /// Known incompatibility (16/12/2026, simulator): the CoreML execution provider rejects the encoder ("Invalid shape for
    /// output feature _encoder_layers_1_blocks_0_Pad_output_0"). Kept to see it if a later ORT or iOS fixes it; never used
    /// by the app. Must be re-checked on a physical iPhone (Neural Engine) before any conclusion.
    func testVariantCoreML() throws {
        XCTExpectFailure("CoreML EP cannot run the MobileSAM encoder (Pad output shape)", strict: false)
        try runVariant("coreml", SamRuntimeOptions(accelerator: .coreml))
    }
}
