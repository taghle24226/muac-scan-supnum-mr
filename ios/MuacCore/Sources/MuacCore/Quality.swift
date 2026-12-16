import Foundation

public enum ArmIssue: Equatable {
    case noPerson
    /// Left shoulder and elbow both poorly visible (and the right arm is not clearly visible either).
    case lowVisibility
    /// The child's right arm is clearly visible while the left one is not: wrong side shown.
    case wrongArm
    /// Left shoulder visible, left elbow not.
    case elbowHidden
    /// Left elbow visible, left shoulder not.
    case shoulderHidden
    case tooShort
}

/// Live guidance messages, in priority order. Only the first failing one is shown.
/// The UI maps each value to a localized string and an audio file (docs/AUDIO_MESSAGES.md).
/// Declaration order = priority: keep it identical to the Kotlin enum.
public enum GuidanceMessage: CaseIterable {
    case notTracking
    case moreLight
    case goToShade
    case showLeftArm
    /// The right arm is in view, not the left one.
    case wrongArm
    /// Left elbow hidden or out of frame.
    case showElbow
    /// Left shoulder hidden or out of frame.
    case showShoulder
    case uncoverArm
    case noDepth
    case showCard
    case moveCloser
    case moveBack
    case faceArm
    case holdStill
    case perfect

    var priority: Int { GuidanceMessage.allCases.firstIndex(of: self)! }
}

public enum QualityCheck: Hashable { case tracking, brightness, armVisible, sleeve, distance, card, angle, blur }

/// Measurements of one live frame. nil means "not measured on this frame" and is treated as a
/// failed check when the check is required (we never assume a value is fine).
public struct LiveFrameInput {
    public var tracking: Bool
    public var brightness: Double?
    public var armDetected: Bool
    public var sleeveFraction: Double?
    /// Camera to arm-surface distance (mm); depth mode only.
    public var distanceMm: Double?
    public var obliquityDeg: Double?
    public var blurVariance: Double?
    /// Card mode only: true when the ArUco marker is detected.
    public var markerDetected: Bool
    /// Why the left arm was not accepted (precise message), nil when unknown or accepted.
    public var armProblem: ArmIssue?

    public init(tracking: Bool, brightness: Double?, armDetected: Bool, sleeveFraction: Double?, distanceMm: Double?,
                obliquityDeg: Double?, blurVariance: Double?, markerDetected: Bool = false, armProblem: ArmIssue? = nil) {
        self.tracking = tracking; self.brightness = brightness; self.armDetected = armDetected
        self.sleeveFraction = sleeveFraction; self.distanceMm = distanceMm; self.obliquityDeg = obliquityDeg
        self.blurVariance = blurVariance; self.markerDetected = markerDetected; self.armProblem = armProblem
    }
}

public struct QualityReport {
    public var message: GuidanceMessage
    public var failed: Set<QualityCheck>
    public var allGreen: Bool { failed.isEmpty }

    public func toFlags() -> QualityFlags {
        QualityFlags(blurOk: !failed.contains(.blur),
                     brightnessOk: !failed.contains(.brightness),
                     distanceOk: !failed.contains(.distance) && !failed.contains(.card),
                     angleOk: !failed.contains(.angle),
                     sleeveOk: !failed.contains(.sleeve))
    }
}

/// Implements every quality check and the message priority.
public struct QualityChecker {
    private let config: MeasurementConfig
    public init(_ config: MeasurementConfig) { self.config = config }

    public func evaluate(_ input: LiveFrameInput, mode: MeasurementMode) -> QualityReport {
        let q = config.quality
        var failed = Set<QualityCheck>()
        var messages: [GuidanceMessage] = []

        // 1. Tracking: mandatory in both modes (poses are needed for view angles).
        if !input.tracking {
            failed.insert(.tracking)
            messages.append(.notTracking)
        }
        // 2. Brightness.
        if let y = input.brightness {
            if y < q.minBrightness { failed.insert(.brightness); messages.append(.moreLight) }
            else if y > q.maxBrightness { failed.insert(.brightness); messages.append(.goToShade) }
        } else {
            failed.insert(.brightness)
            messages.append(.moreLight)
        }
        // 3. Arm landmarks.
        if !input.armDetected {
            failed.insert(.armVisible)
            switch input.armProblem {
            case .wrongArm?: messages.append(.wrongArm)
            case .elbowHidden?: messages.append(.showElbow)
            case .shoulderHidden?: messages.append(.showShoulder)
            // Arm too small in the image = too far.
            case .tooShort?: messages.append(.moveCloser)
            default: messages.append(.showLeftArm)
            }
        } else {
            // 4. Sleeve (only meaningful once the arm is located).
            if let s = input.sleeveFraction, s < q.maxSleeveFraction {} else {
                failed.insert(.sleeve)
                messages.append(.uncoverArm)
            }
            // 5. Distance (depth) or marker presence (card).
            switch mode {
            case .arkit:
                if let d = input.distanceMm {
                    if d > q.maxDistanceMm { failed.insert(.distance); messages.append(.moveCloser) }
                    else if d < q.minDistanceMm { failed.insert(.distance); messages.append(.moveBack) }
                } else {
                    failed.insert(.distance)
                    messages.append(.noDepth)
                }
            // Standalone ArUco is checked by StandaloneCaptureSession; here the marker is required as in card mode.
            case .card, .standaloneAruco:
                if !input.markerDetected { failed.insert(.card); messages.append(.showCard) }
            }
            // 6. Angle.
            if let a = input.obliquityDeg, a < q.maxObliquityDeg {} else {
                failed.insert(.angle)
                messages.append(.faceArm)
            }
        }
        // 7. Blur.
        if let b = input.blurVariance, b > q.minBlurVariance {} else {
            failed.insert(.blur)
            messages.append(.holdStill)
        }
        let message = messages.min { $0.priority < $1.priority } ?? .perfect
        return QualityReport(message: message, failed: failed)
    }

    /// Keyframe-level depth check: enough confident depth pixels in the mask.
    public func depthOk(reliablePixels: Int) -> Bool { reliablePixels >= config.depth.minReliablePixels }

    /// Result-level consistency check.
    public func fitConsistent(rmsResidualMm: Double) -> Bool { rmsResidualMm < config.quality.maxFitResidualMm }
}
