import Foundation

/// One analysed frame of the EXPERIMENTAL standalone ArUco capture, in the pixels of the calibration. Mirrors Kotlin.
public struct StandaloneFrame {
    public var timestampMs: Int64
    public var imageWidth: Int, imageHeight: Int
    public var calibration: StandaloneAruco.Calibration?
    public var corners: [Point2]?
    public var shoulder: Landmark?, elbow: Landmark?
    public var brightness: Double?, blurVariance: Double?, sleeveFraction: Double?
    public init(timestampMs: Int64, imageWidth: Int, imageHeight: Int, calibration: StandaloneAruco.Calibration?, corners: [Point2]?,
                shoulder: Landmark?, elbow: Landmark?, brightness: Double?, blurVariance: Double?, sleeveFraction: Double?) {
        self.timestampMs = timestampMs; self.imageWidth = imageWidth; self.imageHeight = imageHeight; self.calibration = calibration
        self.corners = corners; self.shoulder = shoulder; self.elbow = elbow
        self.brightness = brightness; self.blurVariance = blurVariance; self.sleeveFraction = sleeveFraction
    }
}

public enum StandaloneInstruction: String {
    case showCard = "SHOW_CARD", cardUnreliable = "CARD_UNRELIABLE", moveCloser = "MOVE_CLOSER", moveBack = "MOVE_BACK"
    case showArm = "SHOW_ARM", moreLight = "MORE_LIGHT", goToShade = "GO_TO_SHADE", holdStill = "HOLD_STILL"
    case uncoverArm = "UNCOVER_ARM", keepArmStill = "KEEP_ARM_STILL", turnAround = "TURN_AROUND", done = "DONE", failed = "FAILED"
}

public enum StandaloneCheck: String {
    case marker = "MARKER", markerPose = "MARKER_POSE", markerSize = "MARKER_SIZE", arm = "ARM", armInFrame = "ARM_IN_FRAME"
    case brightness = "BRIGHTNESS", blur = "BLUR", sleeve = "SLEEVE", motion = "MOTION", calibration = "CALIBRATION"
}

public enum StandaloneFailure: String {
    case timeout = "TIMEOUT", armOrCardMoved = "ARM_OR_CARD_MOVED", calibrationChanged = "CALIBRATION_CHANGED"
    case calibrationUnavailable = "CALIBRATION_UNAVAILABLE", interrupted = "INTERRUPTED", coverageTooSmall = "COVERAGE_TOO_SMALL"
}

/// Live state; every number comes from the current frame or the kept views (nil = cannot be computed yet, shown "—").
public struct StandaloneLive: Equatable {
    public var instruction: StandaloneInstruction = .showCard
    public var failed: Set<StandaloneCheck> = []
    public var markerFound = false
    public var markerSidePx: Double?
    public var reprojectionPx: Double?
    public var markerTiltDeg: Double?
    public var cameraToCardMm: Double?
    public var armFound = false
    public var motionMm: Double?
    public var validViews = 0
    public var targetViews = 0
    public var coverageDeg: Double?
    public var targetCoverageDeg = 0.0
    public var brightness: Double?
    public var blurVariance: Double?
    public var sleeveFraction: Double?
    public var done = false
    public var failure: StandaloneFailure?
    public init() {}
}

public struct StandaloneKeptView<T> {
    public var corners: [Point2]
    public var shoulder: Landmark, elbow: Landmark
    public var pose: StandaloneAruco.Pose
    public var payload: T
}

/// Live part of the EXPERIMENTAL standalone ArUco capture (no ARKit). Port of Kotlin `StandaloneCaptureSession`:
/// same checks, same order, same instructions. The card is never assumed to be in the arm's plane.
public final class StandaloneCaptureSession<T> {
    private let config: MeasurementConfig
    private let aruco: StandaloneAruco.Config
    private var s: MeasurementConfig.Standalone { config.standalone }
    public private(set) var views: [StandaloneKeptView<T>] = []
    public private(set) var sessionCalibration: StandaloneAruco.Calibration?
    private var startMs: Int64?
    private var motionRejections = 0
    private var finished: StandaloneLive?

    public init(config: MeasurementConfig = MeasurementConfig(), aruco: StandaloneAruco.Config = StandaloneAruco.Config()) {
        self.config = config; self.aruco = aruco
    }

    public func reset() { views = []; sessionCalibration = nil; startMs = nil; motionRejections = 0; finished = nil }

    /// The camera stopped (interruption): the kept views are dropped, the agent starts again.
    public func interrupt() -> StandaloneLive { reset(); return fail(.interrupted) }

    private func base() -> StandaloneLive {
        var l = StandaloneLive()
        l.validViews = views.count; l.targetViews = s.targetViews; l.targetCoverageDeg = s.targetCoverageDeg; l.coverageDeg = coverage()
        return l
    }

    private func fail(_ f: StandaloneFailure) -> StandaloneLive {
        var l = base(); l.instruction = .failed; l.failure = f; finished = l; return l
    }

    private func done(_ live: StandaloneLive) -> StandaloneLive {
        var l = live; l.instruction = .done; l.done = true; finished = l; return l
    }

    public func onFrame(_ f: StandaloneFrame, payload: () -> T) -> StandaloneLive {
        if let fin = finished { return fin }
        let start = startMs ?? f.timestampMs
        startMs = start
        if f.timestampMs - start > s.timeoutMs { return fail(.timeout) }
        var live = base()
        live.brightness = f.brightness; live.blurVariance = f.blurVariance; live.sleeveFraction = f.sleeveFraction
        func stop(_ i: StandaloneInstruction, _ c: StandaloneCheck) -> StandaloneLive { var l = live; l.instruction = i; l.failed.insert(c); return l }

        guard let k = f.calibration, k.source == .factory, k.distortion != nil else { return fail(.calibrationUnavailable) }
        if let c = sessionCalibration, !CameraCalibration.compatible(c, k, s) { return fail(.calibrationChanged) }

        // 1. Card.
        guard let corners = f.corners else { return stop(.showCard, .marker) }
        let side = (0..<4).map { corners[$0].distance(to: corners[($0 + 1) % 4]) }.reduce(0, +) / 4
        live.markerFound = true; live.markerSidePx = side
        if side < aruco.minMarkerSidePx * s.closerMarginFactor { return stop(.moveCloser, .markerSize) }
        guard let pose = try? StandaloneAruco.markerPose(corners, k, sideMm: aruco.markerSideMm) else { return stop(.cardUnreliable, .markerPose) }
        live.reprojectionPx = pose.reprojectionPx; live.markerTiltDeg = pose.tiltDeg
        live.cameraToCardMm = pose.t.reduce(0) { $0 + $1 * $1 }.squareRoot()
        let poseOk = pose.reprojectionPx <= aruco.maxReprojectionPx
            && !(pose.ambiguityRatio < aruco.minAmbiguityRatio && pose.alternativeCentreMm > aruco.maxAmbiguousCentreMm)
            && pose.tiltDeg <= aruco.maxMarkerTiltDeg
        if !poseOk { return stop(.cardUnreliable, .markerPose) }

        // 2. Arm, entirely in the image.
        guard let sh = f.shoulder, let el = f.elbow else { return stop(.showArm, .arm) }
        switch ArmGeometry.frame(shoulder: sh, elbow: el, imageHeight: f.imageHeight, config: config.landmarks) {
        case .ok: break
        case .armTooShort: return stop(.moveCloser, .arm)
        case .lowVisibility: return stop(.showArm, .arm)
        }
        live.armFound = true
        let mx = s.borderMarginFraction * Double(f.imageWidth), my = s.borderMarginFraction * Double(f.imageHeight)
        func inside(_ p: Point2) -> Bool { p.x >= mx && p.y >= my && p.x <= Double(f.imageWidth) - mx && p.y <= Double(f.imageHeight) - my }
        if !inside(sh.point) || !inside(el.point) { return stop(.moveBack, .armInFrame) }

        // 3. Image quality around the arm (thresholds of the AR modes).
        let q = config.quality
        guard let b = f.brightness, b >= q.minBrightness else { return stop(.moreLight, .brightness) }
        if b > q.maxBrightness { return stop(.goToShade, .brightness) }
        guard let blur = f.blurVariance, blur >= q.minBlurVariance else { return stop(.holdStill, .blur) }
        guard let sleeve = f.sleeveFraction, sleeve < q.maxSleeveFraction else { return stop(.uncoverArm, .sleeve) }

        // 4. Rays of this frame vs kept views.
        if !views.isEmpty {
            let obs = views.map { ($0.pose, $0.shoulder.point, $0.elbow.point) } + [(pose, sh.point, el.point)]
            let motion = axisResidual(obs, k)
            live.motionMm = motion
            if motion == nil || motion! > s.maxLiveAxisResidualMm {
                motionRejections += 1
                if motionRejections >= s.maxConsecutiveMotionRejections { return fail(.armOrCardMoved) }
                return stop(.keepArmStill, .motion)
            }
        }
        motionRejections = 0

        // 5. A new angle around the arm?
        if views.count >= s.maxViews {
            if let cov = coverage(), cov >= aruco.minCoverageDeg { return done(live) }
            return fail(.coverageTooSmall)
        }
        if !isNewAngle(pose, sh.point, el.point, k) {
            if views.count >= s.targetViews && (coverage() ?? 0) >= s.targetCoverageDeg { return done(live) }
            live.instruction = .turnAround
            return live
        }
        views.append(StandaloneKeptView(corners: corners, shoulder: sh, elbow: el, pose: pose, payload: payload()))
        if sessionCalibration == nil { sessionCalibration = k }
        live.validViews = views.count; live.coverageDeg = coverage()
        if views.count >= s.targetViews && (live.coverageDeg ?? 0) >= s.targetCoverageDeg { return done(live) }
        live.instruction = .turnAround
        return live
    }

    private typealias Obs = (StandaloneAruco.Pose, Point2, Point2)

    private func axis(_ extra: Obs?) -> ([Double], [Double])? {
        guard let k = sessionCalibration else { return nil }
        var obs: [Obs] = views.map { ($0.pose, $0.shoulder.point, $0.elbow.point) }
        if let e = extra { obs.append(e) }
        guard obs.count >= 2,
              let sp = try? StandaloneAruco.triangulate(obs.map { StandaloneAruco.rayInCard($0.0, $0.1, k) }).0,
              let ep = try? StandaloneAruco.triangulate(obs.map { StandaloneAruco.rayInCard($0.0, $0.2, k) }).0 else { return nil }
        return (sp, ep)
    }

    private func axisResidual(_ obs: [Obs], _ k: StandaloneAruco.Calibration) -> Double? {
        guard let rs = try? StandaloneAruco.triangulate(obs.map { StandaloneAruco.rayInCard($0.0, $0.1, k) }).1,
              let re = try? StandaloneAruco.triangulate(obs.map { StandaloneAruco.rayInCard($0.0, $0.2, k) }).1 else { return nil }
        return max(rs, re)
    }

    private func anglesAroundAxis(_ poses: [StandaloneAruco.Pose], _ se: ([Double], [Double])) -> [Double]? {
        let (sp, ep) = se
        let d = (0..<3).map { ep[$0] - sp[$0] }
        let n = d.reduce(0) { $0 + $1 * $1 }.squareRoot()
        if n < 1e-6 { return nil }
        let axis = d.map { $0 / n }
        let mid = (0..<3).map { (sp[$0] + ep[$0]) / 2 }
        var e1 = cross(axis, [0, 0, 1])
        if norm(e1) < 1e-6 { e1 = cross(axis, [1, 0, 0]) }
        let n1 = norm(e1); e1 = e1.map { $0 / n1 }
        let e2 = cross(axis, e1)
        return poses.map { p in
            let c = p.cameraCentre
            let r = (0..<3).map { c[$0] - mid[$0] }
            return atan2(dot(r, e2), dot(r, e1))
        }
    }

    private func coverage() -> Double? {
        guard let se = axis(nil), let a = anglesAroundAxis(views.map { $0.pose }, se) else { return nil }
        return StandaloneAruco.coverageDeg(a)
    }

    private func isNewAngle(_ pose: StandaloneAruco.Pose, _ sh: Point2, _ el: Point2, _ k: StandaloneAruco.Calibration) -> Bool {
        if views.isEmpty { return true }
        let minSep = s.minViewSeparationDeg * .pi / 180
        if views.count >= 2, let se = axis((pose, sh, el)) {
            guard let a = anglesAroundAxis(views.map { $0.pose } + [pose], se) else { return false }
            let mine = a.last!
            return a.dropLast().allSatisfy { angularDistance($0, mine) >= minSep }
        }
        let c1 = views[0].pose.cameraCentre, c2 = pose.cameraCentre
        let cosv = dot(c1, c2) / (norm(c1) * norm(c2))
        return acos(min(1, max(-1, cosv))) >= minSep
    }

    private func angularDistance(_ a: Double, _ b: Double) -> Double {
        let d = abs(a - b).truncatingRemainder(dividingBy: 2 * .pi)
        return min(d, 2 * .pi - d)
    }
    private func dot(_ a: [Double], _ b: [Double]) -> Double { zip(a, b).reduce(0) { $0 + $1.0 * $1.1 } }
    private func norm(_ a: [Double]) -> Double { dot(a, a).squareRoot() }
    private func cross(_ a: [Double], _ b: [Double]) -> [Double] { [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]] }
}

/// EXPERIMENTAL standalone views → `MeasurementResult` (mode standaloneAruco). Port of Kotlin `StandaloneMeasurement`.
public enum StandaloneMeasurement {
    public static func run(_ views: [StandaloneAruco.View], _ k: StandaloneAruco.Calibration, config: MeasurementConfig = MeasurementConfig(),
                           aruco: StandaloneAruco.Config = StandaloneAruco.Config()) -> MeasurementResult {
        switch StandaloneAruco.measure(views, k, aruco) {
        case .rejected(let r, let detail, _): return .rejected(reason(r), detail: detail)
        case .success(let r):
            let cal = Calibration(config.calibration)
            let floor = config.uncertainty.standaloneFloorMm
            return .success(MeasurementSuccess(
                rawPerimeterMm: r.perimeterMm, correctedMuacMm: cal.apply(r.perimeterMm),
                uncertaintyMm: abs(cal.alpha) * (floor * floor + r.tangentRmsMm * r.tangentRmsMm).squareRoot(),
                model: .ellipse, semiAxisAMm: r.aMm, semiAxisBMm: r.bMm, orientationRad: 0, coverageDeg: r.coverageDeg,
                fitResidualMm: r.tangentRmsMm, keyframesUsed: r.viewsUsed, widthsMm: [], mode: .standaloneAruco))
        }
    }

    public static func reason(_ r: StandaloneAruco.Rejection) -> RejectionReason {
        switch r {
        case .INTRINSICS_UNKNOWN: return .calibrationUnavailable
        case .NOT_ENOUGH_VIEWS: return .notEnoughKeyframes
        case .AXIS_INCONSISTENT, .INCONSISTENT_VIEWS: return .armOrCardMoved
        case .CARD_TOO_FAR: return .cardTooFar
        case .COVERAGE_TOO_SMALL: return .coverageTooSmall
        case .FIT_FAILED: return .fitFailed
        case .IMPLAUSIBLE_SECTION: return .implausibleSection
        }
    }
}
