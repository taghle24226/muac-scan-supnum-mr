import Foundation

/// Everything known about one analysed camera frame, in CPU-image (sensor) pixels and millimetres.
/// Built by the app from ARKit + the pose detector; evaluated here in pure Swift (testable).
public struct FrameObservation {
    public var tracking: Bool
    public var cameraPose: Pose
    public var intrinsics: Intrinsics
    /// Left shoulder and elbow of the child, sensor pixels; nil if no person was found.
    public var shoulder: Landmark?
    public var elbow: Landmark?
    /// Depth map (depth mode).
    public var depth: DepthMap?
    /// Card mode: mm per pixel at the card, nil if the marker was not found on this frame.
    public var cardMmPerPx: Double?
    /// Luminance of the CPU image (sensor orientation, intrinsics.width x intrinsics.height).
    public var luma: [Float]?
    /// Latest sleeve measurement (may come from a recent frame), nil if unknown.
    public var sleeveFraction: Double?
    /// Right shoulder and elbow, only to tell the agent the wrong arm is shown.
    public var rightShoulder: Landmark?
    public var rightElbow: Landmark?

    public init(tracking: Bool, cameraPose: Pose, intrinsics: Intrinsics, shoulder: Landmark?, elbow: Landmark?,
                depth: DepthMap?, cardMmPerPx: Double?, luma: [Float]?, sleeveFraction: Double?,
                rightShoulder: Landmark? = nil, rightElbow: Landmark? = nil) {
        self.tracking = tracking; self.cameraPose = cameraPose; self.intrinsics = intrinsics
        self.shoulder = shoulder; self.elbow = elbow; self.depth = depth; self.cardMmPerPx = cardMmPerPx
        self.luma = luma; self.sleeveFraction = sleeveFraction
        self.rightShoulder = rightShoulder; self.rightElbow = rightElbow
    }
}

/// Raw values behind the live checks, for the diagnostic panel and logs (why capture does not start).
public struct FrameDiagnostics {
    public var personFound = false
    public var shoulderVisibility: Double?
    public var elbowVisibility: Double?
    /// Why the arm was rejected: nil when accepted.
    public var armIssue: ArmIssue?
    /// |E - S| in CPU-image pixels, and the minimum required.
    public var armLengthPx: Double?
    public var minArmLengthPx: Double?
    /// Confident depth pixels around M (depth mode).
    public var depthReliablePixels: Int?
}

/// Result of LiveFrameEvaluator.evaluate: inputs for the quality checker + geometry for capture.
public struct FrameEvaluation {
    public var input: LiveFrameInput
    public var arm: ArmFrame?
    /// Surface depth at M (mm).
    public var zSurfaceMm: Double?
    public var pxPerMm: Double?
    /// Focal length along the arm normal (px).
    public var focalAlongNormalPx: Double?
    /// Arm axis end points in world coordinates (mm), for view angles.
    public var armStartWorld: Point3?
    public var armEndWorld: Point3?
    public var diag = FrameDiagnostics()
}

/// Turns one FrameObservation into the live checks and the arm geometry.
public struct LiveFrameEvaluator {
    private let config: MeasurementConfig
    private let mode: MeasurementMode
    private let sampler: DepthSampler

    public init(_ config: MeasurementConfig, mode: MeasurementMode) {
        self.config = config
        self.mode = mode
        self.sampler = DepthSampler(config.depth, edgeThreshold: config.geometry.edgeThreshold)
    }

    public func evaluate(_ o: FrameObservation) -> FrameEvaluation {
        let w = o.intrinsics.width
        let h = o.intrinsics.height
        var armResult: ArmFrameResult?
        if let s = o.shoulder, let e = o.elbow {
            armResult = ArmGeometry.frame(shoulder: s, elbow: e, imageHeight: h, config: config.landmarks)
        }
        var arm: ArmFrame?
        if case let .ok(frame)? = armResult { arm = frame }
        let minLen = config.landmarks.minArmLengthFractionOfHeight * Double(h)
        var issue: ArmIssue?
        switch armResult {
        case nil: issue = .noPerson
        case .lowVisibility?: issue = visibilityIssue(o)
        case .armTooShort?: issue = .tooShort
        case .ok(_)?: issue = nil
        }
        var diag = FrameDiagnostics(
            personFound: o.shoulder != nil && o.elbow != nil,
            shoulderVisibility: o.shoulder?.visibility, elbowVisibility: o.elbow?.visibility, armIssue: issue,
            armLengthPx: (o.shoulder != nil && o.elbow != nil) ? o.shoulder!.point.distance(to: o.elbow!.point) : nil,
            minArmLengthPx: minLen, depthReliablePixels: nil)

        guard let arm = arm else {
            var brightness: Double?
            if let luma = o.luma { brightness = ImageQuality.meanBrightness(gray: luma, width: w, height: h, roi: Roi(0, 0, w, h)) }
            let input = LiveFrameInput(tracking: o.tracking, brightness: brightness, armDetected: false, sleeveFraction: nil,
                                       distanceMm: nil, obliquityDeg: nil, blurVariance: nil,
                                       markerDetected: o.cardMmPerPx != nil, armProblem: diag.armIssue)
            return FrameEvaluation(input: input, arm: nil, zSurfaceMm: nil, pxPerMm: nil, focalAlongNormalPx: nil,
                                   armStartWorld: nil, armEndWorld: nil, diag: diag)
        }
        let f = ScaleConverter.focalAlong(arm.normal, o.intrinsics)
        var zM: Double?, zS: Double?, zE: Double?
        switch mode {
        case .arkit:
            let win = config.capture.depthWindowFractionOfArmLength * arm.lengthPx
            var sample: DepthSample?
            if let d = o.depth {
                sample = sampler.sampleRegion(d, imageWidth: w, imageHeight: h) { x, y in
                    let rel = Point2(x - arm.mid.x, y - arm.mid.y)
                    return abs(rel.dot(arm.axis)) <= win && abs(rel.dot(arm.normal)) <= win
                }
            }
            diag.depthReliablePixels = sample?.reliablePixels ?? 0
            if let s = sample, s.reliablePixels >= config.depth.minReliablePixels { zM = s.medianMm }
            if let d = o.depth {
                zS = sampler.sampleAround(d, imageWidth: w, imageHeight: h, center: arm.shoulder, halfWindowPx: win)?.medianMm
                zE = sampler.sampleAround(d, imageWidth: w, imageHeight: h, center: arm.elbow, halfWindowPx: win)?.medianMm
            }
        case .card:
            // Arm assumed in the card plane: Z = f x (mm per px).
            if let mm = o.cardMmPerPx { zM = f * mm }
            zS = zM
            zE = zM
        case .standaloneAruco:
            // Never assumes the arm in the card plane: no single-view scale (StandaloneCaptureSession).
            zM = nil; zS = nil; zE = nil
        }
        let pxPerMm = zM.map { f / $0 }
        var start: Point3?, end: Point3?, obliquity: Double?
        if let z = zM {
            let s = ViewAngleEstimator.unproject(pixel: arm.shoulder, depthMm: zS ?? z, intrinsics: o.intrinsics, cameraPose: o.cameraPose)
            let e = ViewAngleEstimator.unproject(pixel: arm.elbow, depthMm: zE ?? z, intrinsics: o.intrinsics, cameraPose: o.cameraPose)
            start = s
            end = e
            if (s - e).norm() > 0 { obliquity = ViewAngleEstimator(armStart: s, armEnd: e).obliquityDeg(o.cameraPose) }
        }
        var blur: Double?, brightness: Double?
        if let luma = o.luma {
            let roi = armRoi(arm, halfAcross: (pxPerMm ?? 1.0) * config.quality.qualityRegionHalfWidthMm)
            blur = ImageQuality.laplacianVariance(gray: luma, width: w, height: h, roi: roi)
            brightness = ImageQuality.meanBrightness(gray: luma, width: w, height: h, roi: roi)
        }
        let input = LiveFrameInput(tracking: o.tracking, brightness: brightness, armDetected: true,
                                   sleeveFraction: o.sleeveFraction, distanceMm: mode == .arkit ? zM : nil,
                                   obliquityDeg: obliquity, blurVariance: blur, markerDetected: o.cardMmPerPx != nil)
        return FrameEvaluation(input: input, arm: arm, zSurfaceMm: zM, pxPerMm: pxPerMm, focalAlongNormalPx: f,
                               armStartWorld: start, armEndWorld: end, diag: diag)
    }

    /// Which part is missing when the left arm landmarks are not visible enough.
    private func visibilityIssue(_ o: FrameObservation) -> ArmIssue {
        let min = config.landmarks.minVisibility
        let shoulderOk = (o.shoulder?.visibility ?? 0) >= min
        let elbowOk = (o.elbow?.visibility ?? 0) >= min
        let rightArmVisible = (o.rightShoulder?.visibility ?? 0) >= min && (o.rightElbow?.visibility ?? 0) >= min
        if rightArmVisible && !elbowOk { return .wrongArm }
        if rightArmVisible && !shoulderOk { return .wrongArm }
        if shoulderOk && !elbowOk { return .elbowHidden }
        if elbowOk && !shoulderOk { return .shoulderHidden }
        return .lowVisibility
    }

    /// Axis-aligned box around S-E enlarged by halfAcross along the normal.
    private func armRoi(_ arm: ArmFrame, halfAcross: Double) -> Roi {
        let ex = abs(arm.normal.x) * halfAcross
        let ey = abs(arm.normal.y) * halfAcross
        return Roi(Int(min(arm.shoulder.x, arm.elbow.x) - ex), Int(min(arm.shoulder.y, arm.elbow.y) - ey),
                   Int(max(arm.shoulder.x, arm.elbow.x) + ex) + 1, Int(max(arm.shoulder.y, arm.elbow.y) + ey) + 1)
    }
}
