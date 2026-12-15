import Foundation
import CoreGraphics
import CoreVideo
import MuacCore

/// Interchangeable vision models (Android vision/VisionModels.kt). The measurement engine (MuacCore) only sees
/// landmarks, masks and a clothes fraction; which model produced them is chosen here. The normal flow always uses
/// `VisionModels.reference`; other models are only reachable from the team diagnostic screen, and only once their
/// weights are bundled with a confirmed licence.
protocol PoseEstimator: AnyObject {
    var descriptor: ModelDescriptor { get }
    /// Left shoulder, elbow, wrist in SENSOR pixels of `buffer`; nil if no person. Detector latency included.
    func detect(_ buffer: CVPixelBuffer) -> ArmLandmarks?
}

/// Arm mask of one keyframe; `arm` and the mask are in pixels of the original image.
protocol ArmSegmenter: AnyObject {
    var descriptor: ModelDescriptor { get }
    func segment(resizedArgb: [UInt32], width: Int, height: Int, arm: ArmFrame, prompts: SamTransforms.Prompts) throws -> SamResult
}

/// Fraction of clothes over skin + clothes in a band around M.
protocol ClothingDetector: AnyObject {
    var descriptor: ModelDescriptor { get }
    var lastHistogram: [Int]? { get }
    func clothesFraction(image: CGImage, arm: ArmFrame, pxPerMm: Double, armHalfWidthPx: Double) -> Double?
}

enum ModelUnavailable: Error, CustomStringConvertible {
    case unknown(String), notRunnable(ModelDescriptor, String)
    var description: String {
        switch self {
        case .unknown(let id): return "unknown model \(id)"
        case .notRunnable(let d, let why): return "\(d.id): \(why)"
        }
    }
}

enum VisionModels {
    static let reference = ModelCatalog.reference(.ios)

    /// Why `d` cannot be instantiated on iOS in this build, or nil if it can.
    static func unavailableReason(_ d: ModelDescriptor) -> String? {
        if !d.platforms.contains(.ios) { return "not available on iOS" }
        if !d.runnable { return "status \(d.status.rawValue): \(d.licence)" }
        if d.id == ModelCatalog.mobileSam && !SamSegmenter.runtimeAvailable { return "ONNX Runtime not in this build (Podfile)" }
        if d.id == ModelCatalog.selfieMulticlass && !SleeveDetector.runtimeAvailable { return "MediaPipe not in this build (Podfile)" }
        return nil
    }

    private static func check(_ id: String, _ role: ModelRole) throws -> ModelDescriptor {
        guard let d = ModelCatalog.byId(id), d.role == role else { throw ModelUnavailable.unknown(id) }
        if let why = unavailableReason(d) { throw ModelUnavailable.notRunnable(d, why) }
        return d
    }

    static func pose(_ id: String) throws -> PoseEstimator {
        let d = try check(id, .pose)
        switch id {
        case ModelCatalog.appleVisionBody: return PoseDetector()
        default: throw ModelUnavailable.notRunnable(d, "no iOS implementation")
        }
    }

    static func armSegmenter(_ id: String, config: MeasurementConfig) throws -> ArmSegmenter {
        let d = try check(id, .armSegmentation)
        switch id {
        case ModelCatalog.mobileSam: return try SamSegmenter(config: config)
        default: throw ModelUnavailable.notRunnable(d, "no iOS implementation")
        }
    }

    /// nil when the model cannot run (then the sleeve is "unknown" and capture never starts, as before).
    static func clothing(_ id: String, config: MeasurementConfig.Quality) -> ClothingDetector? {
        guard (try? check(id, .clothing)) != nil else { return nil }
        switch id {
        case ModelCatalog.selfieMulticlass: return SleeveDetector(config: config)
        default: return nil
        }
    }
}

extension PoseDetector: PoseEstimator {
    var descriptor: ModelDescriptor { ModelCatalog.byId(ModelCatalog.appleVisionBody)! }
}

extension SamSegmenter: ArmSegmenter {
    var descriptor: ModelDescriptor { ModelCatalog.byId(ModelCatalog.mobileSam)! }
    #if canImport(onnxruntime_objc)
    static let runtimeAvailable = true
    #else
    static let runtimeAvailable = false
    #endif
}

extension SleeveDetector: ClothingDetector {
    var descriptor: ModelDescriptor { ModelCatalog.byId(ModelCatalog.selfieMulticlass)! }
    #if canImport(MediaPipeTasksVision)
    static let runtimeAvailable = true
    #else
    static let runtimeAvailable = false
    #endif
}
