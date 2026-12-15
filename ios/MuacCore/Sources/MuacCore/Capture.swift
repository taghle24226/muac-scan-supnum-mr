import Foundation

/// Chooses 8-12 keyframes with view angles at least minKeyframeSpacingDeg apart. Generic over the payload so the
/// app can keep images, depth and poses with it.
public final class KeyFrameSelector<T> {
    public struct Candidate {
        public let thetaRad: Double
        public let payload: T
    }

    private let config: MeasurementConfig.Capture
    private var selected: [Candidate] = []
    /// Floating-point tolerance only, not a tunable threshold.
    private static var spacingEpsilonRad: Double { 1e-9 }

    public init(_ config: MeasurementConfig.Capture) { self.config = config }

    public var keyframes: [Candidate] { selected }
    public var count: Int { selected.count }
    public var coverageDeg: Double { Angles.toDeg(Angles.coverage(selected.map { $0.thetaRad })) }
    public var isFull: Bool { selected.count >= config.maxKeyframes }
    /// True once enough keyframes cover the target arc: capture can stop early.
    public var isComplete: Bool { selected.count >= config.minKeyframes && coverageDeg >= config.targetCoverageDeg }
    /// Minimum acceptable set (used at timeout): enough frames and the minimum coverage.
    public var isAcceptable: Bool { selected.count >= config.minKeyframes && coverageDeg >= config.minCoverageDeg }

    /// Offers a frame that already passed all quality checks. Returns true if it was kept.
    @discardableResult
    public func offer(thetaRad: Double, payload: T) -> Bool {
        if isFull { return false }
        let minSpacing = Angles.toRad(config.minKeyframeSpacingDeg) - Self.spacingEpsilonRad
        if selected.contains(where: { abs(Angles.wrap($0.thetaRad - thetaRad)) < minSpacing }) { return false }
        selected.append(Candidate(thetaRad: thetaRad, payload: payload))
        return true
    }

    public func clear() { selected.removeAll() }
}

public enum CaptureFailure: Equatable {
    /// Tracking lost during the capture.
    case trackingLost
    /// Capture time elapsed without enough good keyframes (child moving, arm hidden...).
    case captureIncomplete
    /// No capture could start within the search timeout.
    case searchTimeout
    /// On-device computation failed or was rejected.
    case processingFailed
}

public enum CaptureState: Equatable {
    case notTracking
    case searching(GuidanceMessage)
    case adjusting(GuidanceMessage, failed: Set<QualityCheck>)
    /// `misses`: non-green frames tolerated so far during the hold (see Capture.greenGraceFrames).
    case ready(greenSinceMs: Int64, misses: Int)
    case capturing(startMs: Int64, keyframes: Int, coverageDeg: Double, progress: Double)
    case processing
    case done
    case failed(CaptureFailure)
}

/// notTracking, searching, adjusting, ready, capturing, processing, done / failed. Pure logic: the app feeds one
/// QualityReport per analysed frame with a timestamp and the frame's view angle, and provides the keyframe
/// payload lazily (only built when kept).
public final class CaptureStateMachine<T> {
    private let config: MeasurementConfig.Capture
    private let selector: KeyFrameSelector<T>
    private var firstFrameMs: Int64?

    public private(set) var state: CaptureState = .notTracking

    public init(_ config: MeasurementConfig.Capture) {
        self.config = config
        self.selector = KeyFrameSelector<T>(config)
    }

    public var keyframes: [KeyFrameSelector<T>.Candidate] { selector.keyframes }

    @discardableResult
    public func onFrame(_ report: QualityReport, nowMs: Int64, thetaRad: Double?, payload: () -> T) -> CaptureState {
        let start = firstFrameMs ?? nowMs
        if firstFrameMs == nil { firstFrameMs = nowMs }
        switch state {
        case .processing, .done, .failed:
            break
        case let .capturing(startMs, _, _, _):
            state = capturing(startMs: startMs, report, nowMs, thetaRad, payload)
        default:
            state = beforeCapture(state, report, nowMs, start, thetaRad, payload)
        }
        return state
    }

    private func beforeCapture(_ s: CaptureState, _ report: QualityReport, _ nowMs: Int64, _ startMs: Int64,
                               _ thetaRad: Double?, _ payload: () -> T) -> CaptureState {
        if nowMs - startMs >= config.searchTimeoutMs { return .failed(.searchTimeout) }
        if report.failed.contains(.tracking) { return .notTracking }
        // One flickering frame (child moves slightly, a detector misses once) must not restart the hold.
        // Capture itself only keeps all-green frames.
        if case let .ready(since, misses) = s, !report.allGreen, misses < config.greenGraceFrames {
            return .ready(greenSinceMs: since, misses: misses + 1)
        }
        if report.failed.contains(.armVisible) { return .searching(report.message) }
        if !report.allGreen { return .adjusting(report.message, failed: report.failed) }
        if case let .ready(since, _) = s {
            if nowMs - since >= config.greenHoldMs {
                selector.clear()
                if let theta = thetaRad { selector.offer(thetaRad: theta, payload: payload()) }
                return capturingState(startMs: nowMs)
            }
            return s
        }
        return .ready(greenSinceMs: nowMs, misses: 0)
    }

    private func capturing(startMs: Int64, _ report: QualityReport, _ nowMs: Int64, _ thetaRad: Double?,
                           _ payload: () -> T) -> CaptureState {
        if report.failed.contains(.tracking) { return .failed(.trackingLost) }
        if report.allGreen, let theta = thetaRad { selector.offer(thetaRad: theta, payload: payload()) }
        if selector.isComplete || (selector.isFull && selector.isAcceptable) { return .processing }
        if nowMs - startMs >= config.maxCaptureMs {
            return selector.isAcceptable ? .processing : .failed(.captureIncomplete)
        }
        return capturingState(startMs: startMs)
    }

    private func capturingState(startMs: Int64) -> CaptureState {
        let countRatio = Double(selector.count) / Double(config.minKeyframes)
        let coverageRatio = selector.coverageDeg / config.targetCoverageDeg
        return .capturing(startMs: startMs, keyframes: selector.count, coverageDeg: selector.coverageDeg,
                          progress: min(1.0, countRatio, coverageRatio))
    }

    @discardableResult
    public func onProcessingFinished(success: Bool) -> CaptureState {
        if state == .processing { state = success ? .done : .failed(.processingFailed) }
        return state
    }

    /// "Recommencer" button.
    public func reset() {
        selector.clear()
        firstFrameMs = nil
        state = .notTracking
    }
}

/// Glues CaptureStateMachine to view angles. Before the capture, the arm axis is refreshed on every frame; from the
/// frame that starts the capture on, it is frozen, so all keyframes share one reference.
public final class CaptureSession<T> {
    public let machine: CaptureStateMachine<T>
    public private(set) var estimator: ViewAngleEstimator?

    public init(_ config: MeasurementConfig.Capture) { machine = CaptureStateMachine<T>(config) }

    public var state: CaptureState { machine.state }

    @discardableResult
    public func onFrame(_ evaluation: FrameEvaluation, report: QualityReport, cameraPose: Pose, nowMs: Int64,
                        payload: () -> T) -> CaptureState {
        var capturing = false
        if case .capturing = machine.state { capturing = true }
        if !capturing {
            if let s = evaluation.armStartWorld, let e = evaluation.armEndWorld, s != e {
                estimator = ViewAngleEstimator.withFirstCamera(armStart: s, armEnd: e, firstCamera: cameraPose)
            } else {
                estimator = nil
            }
        }
        let theta = estimator?.thetaRad(cameraPose)
        return machine.onFrame(report, nowMs: nowMs, thetaRad: theta, payload: payload)
    }

    public func reset() {
        machine.reset()
        estimator = nil
    }
}

/// Decides when a guidance message is spoken: at most one message every minAudioIntervalMs, and the same
/// message is not repeated before repeatSameMessageMs.
public final class GuidanceAnnouncer {
    private let config: MeasurementConfig.Guidance
    private var lastSpoken: GuidanceMessage?
    private var lastSpokenMs: Int64 = Int64.min / 2

    public init(_ config: MeasurementConfig.Guidance) { self.config = config }

    /// Returns the message to play now, or nil.
    public func offer(_ message: GuidanceMessage, nowMs: Int64) -> GuidanceMessage? {
        if nowMs - lastSpokenMs < config.minAudioIntervalMs { return nil }
        if message == lastSpoken && nowMs - lastSpokenMs < config.repeatSameMessageMs { return nil }
        lastSpoken = message
        lastSpokenMs = nowMs
        return message
    }

    public func reset() {
        lastSpoken = nil
        lastSpokenMs = Int64.min / 2
    }
}

/// On-screen zone where the child's upper arm should appear (shoulder at the top, elbow at the bottom). View pixels.
public struct TargetZone: Equatable {
    public var center: Point2
    public var lengthPx: Double
    public var widthPx: Double
    public var shoulder: Point2 { Point2(center.x, center.y - lengthPx / 2) }
    public var elbow: Point2 { Point2(center.x, center.y + lengthPx / 2) }
}

/// How the detected arm sits relative to the TargetZone.
public enum ArmPlacement: Equatable {
    /// No arm detected: show the zone only.
    case none
    /// Mid-arm inside the zone and arm roughly vertical.
    case ok
    /// Arm detected but away from the zone: bring it into the frame.
    case offCenter
    /// Arm not hanging along the body (axis far from vertical).
    case tilted
}

/// Pure geometry of the arm placement guide (capture screen indicator).
public enum ArmTargetGuide {
    /// Expected upper-arm length (px) in the CPU image at the middle of the distance window.
    public static func armLengthInImagePx(_ intrinsics: Intrinsics, _ config: MeasurementConfig) -> Double {
        let q = config.quality
        let z = 0.5 * (q.minDistanceMm + q.maxDistanceMm)
        let f = 0.5 * (intrinsics.fx + intrinsics.fy)
        return f * config.guidance.guideUpperArmMm / z
    }

    /// Builds the zone from the view position of the image centre and of two points one arm length away along the
    /// image x and y axes (whichever maps to the screen vertical is the arm axis).
    public static func zone(centerView: Point2, alongImageXView: Point2, alongImageYView: Point2,
                            config: MeasurementConfig) -> TargetZone {
        let ax = alongImageXView - centerView
        let ay = alongImageYView - centerView
        let vertical = abs(ay.y) >= abs(ax.y) ? ay : ax
        let length = hypot(vertical.x, vertical.y)
        return TargetZone(center: centerView, lengthPx: length, widthPx: length * config.landmarks.initialWidthFractionOfArmLength)
    }

    public static func placement(zone: TargetZone, shoulder: Point2?, elbow: Point2?, config: MeasurementConfig) -> ArmPlacement {
        guard let shoulder = shoulder, let elbow = elbow else { return .none }
        let g = config.guidance
        let d = elbow - shoulder
        let len = hypot(d.x, d.y)
        if len <= 0 { return .none }
        // Angle between the arm and the screen vertical (either direction).
        let tilt = Angles.toDeg(acos(min(max(abs(d.y) / len, 0.0), 1.0)))
        if tilt > g.guideMaxTiltDeg { return .tilted }
        let mid = Point2((shoulder.x + elbow.x) / 2, (shoulder.y + elbow.y) / 2)
        let off = mid - zone.center
        let tolerance = g.guideCenterToleranceFraction * zone.lengthPx
        return abs(off.x) <= tolerance && abs(off.y) <= tolerance ? .ok : .offCenter
    }
}
