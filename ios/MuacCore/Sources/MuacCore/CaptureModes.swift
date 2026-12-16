import Foundation

/// State of the camera's factory calibration, as read from the phone (never estimated or assumed). Mirrors Kotlin.
public enum CalibrationStatus: String {
    case available = "AVAILABLE", notChecked = "NOT_CHECKED", noIntrinsics = "NO_INTRINSICS", noDistortion = "NO_DISTORTION"
    case distortionCorrectionForced = "DISTORTION_CORRECTION_FORCED", skewed = "SKEWED"
    case conversionImprecise = "CONVERSION_IMPRECISE", noCamera = "NO_CAMERA"
}

/// What the phone can do, as detected (nil = not known yet).
public struct DeviceCapabilities: Equatable {
    public var arSupported: Bool?
    public var arDepth: Bool?
    public var calibration: CalibrationStatus
    public var segmentation: Bool
    public init(arSupported: Bool?, arDepth: Bool?, calibration: CalibrationStatus, segmentation: Bool) {
        self.arSupported = arSupported; self.arDepth = arDepth; self.calibration = calibration; self.segmentation = segmentation
    }
}

public enum ModeUnavailable: String {
    case arNotSupported = "AR_NOT_SUPPORTED", arNotChecked = "AR_NOT_CHECKED", noDepth = "NO_DEPTH"
    case depthNotChecked = "DEPTH_NOT_CHECKED", noCamera = "NO_CAMERA", calibrationNotChecked = "CALIBRATION_NOT_CHECKED"
    case noFactoryIntrinsics = "NO_FACTORY_INTRINSICS", noFactoryDistortion = "NO_FACTORY_DISTORTION"
    case distortionCorrectionForced = "DISTORTION_CORRECTION_FORCED", calibrationSkewed = "CALIBRATION_SKEWED"
    case distortionConversionImprecise = "DISTORTION_CONVERSION_IMPRECISE", segmentationMissing = "SEGMENTATION_MISSING"
}

public struct ModeOption: Equatable {
    public var mode: MeasurementMode
    public var reasons: [ModeUnavailable]
    public var available: Bool { reasons.isEmpty }
}

/// User preference. auto never selects the experimental standalone mode: it must be chosen explicitly.
public enum ModeChoice: String { case auto = "AUTO", card = "CARD", standaloneAruco = "STANDALONE_ARUCO" }

/// The three capture modes and why each one is or is not usable. Chosen BEFORE the capture; never switched during it.
public enum CaptureModes {
    public static func options(_ c: DeviceCapabilities) -> [ModeOption] {
        let seg: [ModeUnavailable] = c.segmentation ? [] : [.segmentationMissing]
        let ar: [ModeUnavailable]
        switch c.arSupported { case .some(true): ar = []; case .some(false): ar = [.arNotSupported]; case .none: ar = [.arNotChecked] }
        let depth: [ModeUnavailable]
        if c.arSupported == false || c.arDepth == true { depth = [] } else if c.arDepth == false { depth = [.noDepth] } else { depth = [.depthNotChecked] }
        let cal: [ModeUnavailable]
        switch c.calibration {
        case .available: cal = []
        case .notChecked: cal = [.calibrationNotChecked]
        case .noIntrinsics: cal = [.noFactoryIntrinsics]
        case .noDistortion: cal = [.noFactoryDistortion]
        case .distortionCorrectionForced: cal = [.distortionCorrectionForced]
        case .skewed: cal = [.calibrationSkewed]
        case .conversionImprecise: cal = [.distortionConversionImprecise]
        case .noCamera: cal = [.noCamera]
        }
        return [
            ModeOption(mode: .arkit, reasons: ar + depth + seg),
            ModeOption(mode: .card, reasons: ar + seg),
            ModeOption(mode: .standaloneAruco, reasons: cal + seg),
        ]
    }

    /// Mode for the next capture, nil when the chosen mode is unavailable (nothing else is tried).
    public static func resolve(_ choice: ModeChoice, _ options: [ModeOption]) -> MeasurementMode? {
        func ok(_ m: MeasurementMode) -> Bool { options.first { $0.mode == m }?.available == true }
        switch choice {
        case .auto: return ok(.arkit) ? .arkit : (ok(.card) ? .card : nil)
        case .card: return ok(.card) ? .card : nil
        case .standaloneAruco: return ok(.standaloneAruco) ? .standaloneAruco : nil
        }
    }
}
