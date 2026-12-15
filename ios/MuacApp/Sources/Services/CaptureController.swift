import Foundation
import ARKit
import SwiftUI
import MuacCore

/// One kept keyframe: everything the measurement needs, already reduced (ARKit pixel buffers are never retained: the
/// camera has a small buffer pool). The image is stored resized for MobileSAM.
struct CapturedFrame {
    var timestampMs: Int64
    var pose: Pose
    var intrinsics: Intrinsics
    var imageWidth: Int
    var imageHeight: Int
    var resizedWidth: Int
    var resizedHeight: Int
    var resizedArgb: [UInt32]
    var depth: DepthMap?
    var evaluation: FrameEvaluation
    var cardMmPerPx: Double?
    var thetaRad: Double = .nan
    /// Pose landmarks of this frame (research archive).
    var shoulder: Landmark?
    var elbow: Landmark?
    var wrist: Landmark?
    /// Full-resolution JPEG, only in research mode with the specific consent (Android ResearchStore); nil otherwise:
    /// outside research no image is kept after the measurement.
    var jpeg: Data?
}

struct ArmOverlay { var shoulder: CGPoint; var elbow: CGPoint; var mid: CGPoint }

struct CaptureUi {
    var mode: MeasurementMode
    var state: CaptureState = .notTracking
    var message: GuidanceMessage = .notTracking
    var failed: Set<QualityCheck> = []
    var overlay: ArmOverlay?
    var distanceMm: Double?
    var analysisFps = 0.0
    /// Set when the state reaches .processing: the keyframes for the measurement.
    var captured: [CapturedFrame] = []
    var input: LiveFrameInput?
    var diag: FrameDiagnostics?
    var placement: ArmPlacement = .none
    var visionError = false
    /// Where the arm should appear on screen (view points), computed once from the camera.
    var target: TargetZone?
}

/// Guided capture. The main thread receives ARKit frames and drops them while the analysis queue is busy; the analysis
/// queue runs the pose detector, the sleeve segmenter (every N frames), the card detector, then the pure MuacCore
/// evaluator, quality checker and capture state machine. Pose, depth and image all come from the SAME frame.
final class CaptureController: ObservableObject {
    @Published private(set) var ui: CaptureUi

    let mode: MeasurementMode
    private let config: MeasurementConfig
    private let speak: (GuidanceMessage) -> Void
    private let haptics: Haptics
    private let queue = DispatchQueue(label: "muac-analysis", qos: .userInitiated)
    // Normal flow: always the stable reference models (VisionModels.reference).
    private let pose: PoseEstimator = (try? VisionModels.pose(VisionModels.reference.pose)) ?? PoseDetector()
    private let sleeve: ClothingDetector?
    private let converter = ImageConverter()
    private let evaluator: LiveFrameEvaluator
    private let checker: QualityChecker
    private let session: CaptureSession<CapturedFrame>
    private let announcer: GuidanceAnnouncer
    private let aruco: ArucoDetector

    // Analysis-queue state.
    private var busy = false
    private var closed = false
    private var analysed = 0
    private var lastSleeve: Double?
    private var lastAnalysisMs: Int64 = 0
    private var lastDiagMs: Int64 = 0
    private var fps = 0.0
    private var resetRequested = false
    private var viewSize: CGSize = .zero
    private var latestFrame: ARFrame?
    private var latestArm: (Point2, Point2, Point2)?

    /// Research session with consent: keep a JPEG of each keyframe.
    private let keepImages: Bool

    init(mode: MeasurementMode, config: MeasurementConfig, haptics: Haptics, keepImages: Bool = false,
         speak: @escaping (GuidanceMessage) -> Void) {
        self.keepImages = keepImages
        self.mode = mode
        self.config = config
        self.haptics = haptics
        self.speak = speak
        evaluator = LiveFrameEvaluator(config, mode: mode)
        checker = QualityChecker(config)
        session = CaptureSession<CapturedFrame>(config.capture)
        announcer = GuidanceAnnouncer(config.guidance)
        aruco = ArucoDetector(config.card)
        sleeve = VisionModels.clothing(VisionModels.reference.clothing, config: config.quality)
        ui = CaptureUi(mode: mode, visionError: false)
    }

    /// Main thread: called for every ARKit frame.
    func onFrame(_ frame: ARFrame, viewSize: CGSize) {
        if closed { return }
        self.viewSize = viewSize
        latestFrame = frame
        if ui.target == nil, viewSize.width > 0 { computeTarget(frame, viewSize) }
        if let (s, e, m) = latestArm {
            ui.overlay = ArmOverlay(shoulder: frame.toView(s, viewSize: viewSize), elbow: frame.toView(e, viewSize: viewSize),
                                    mid: frame.toView(m, viewSize: viewSize))
        } else if ui.overlay != nil {
            ui.overlay = nil
        }
        if busy { return }
        busy = true
        let size = viewSize
        let target = ui.target
        queue.async { [self] in
            analyse(frame, viewSize: size, target: target)
            DispatchQueue.main.async { self.busy = false }
        }
    }

    /// "Recommencer".
    func restart() { queue.async { self.resetRequested = true } }

    func close() { closed = true }

    /// Target zone: image centre and one expected arm length along each image axis, mapped to the screen.
    private func computeTarget(_ frame: ARFrame, _ view: CGSize) {
        let intr = CameraGeometry.intrinsics(frame.camera)
        let len = ArmTargetGuide.armLengthInImagePx(intr, config)
        let c = Point2(Double(intr.width) / 2, Double(intr.height) / 2)
        func v(_ p: Point2) -> Point2 { let q = frame.toView(p, viewSize: view); return Point2(Double(q.x), Double(q.y)) }
        let zone = ArmTargetGuide.zone(centerView: v(c), alongImageXView: v(Point2(c.x + len, c.y)),
                                       alongImageYView: v(Point2(c.x, c.y + len)), config: config)
        if zone.lengthPx > 0 { ui.target = zone }
    }

    // MARK: Analysis queue

    private func analyse(_ frame: ARFrame, viewSize: CGSize, target: TargetZone?) {
        if resetRequested {
            resetRequested = false
            session.reset(); announcer.reset(); lastSleeve = nil; latestArm = nil
            publish { $0 = CaptureUi(mode: self.mode, target: $0.target) }
        }
        let before = session.state
        switch before {
        case .processing, .done, .failed: return
        default: break
        }
        let buffer = frame.capturedImage
        let tracking: Bool = { if case .normal = frame.camera.trackingState { return true } else { return false } }()
        let intrinsics = CameraGeometry.intrinsics(frame.camera)
        let w = intrinsics.width, h = intrinsics.height
        let nowMs = Int64(frame.timestamp * 1000)
        let cameraPose = CameraGeometry.pose(frame.camera.transform)

        var shoulder: Landmark?, elbow: Landmark?, rightShoulder: Landmark?, rightElbow: Landmark?
        var arms: ArmLandmarks?
        if tracking, let a = pose.detect(buffer) {
            arms = a; shoulder = a.shoulder; elbow = a.elbow; rightShoulder = a.rightShoulder; rightElbow = a.rightElbow
        }
        let luma = tracking ? CameraGeometry.luma(buffer) : nil
        var cardMmPerPx: Double?
        if mode == .card, let luma = luma { cardMmPerPx = detectCard(luma, w, h) }
        let depth = (tracking && mode == .arkit) ? CameraGeometry.depthMap(frame) : nil

        var evaluation = evaluator.evaluate(FrameObservation(
            tracking: tracking, cameraPose: cameraPose, intrinsics: intrinsics, shoulder: shoulder, elbow: elbow, depth: depth,
            cardMmPerPx: cardMmPerPx, luma: luma, sleeveFraction: lastSleeve, rightShoulder: rightShoulder, rightElbow: rightElbow))

        // Sleeve segmenter (slower) on one frame out of N, with this frame's scale.
        if let arm = evaluation.arm, arms != nil, analysed % config.guidance.sleeveEveryNFrames == 0 {
            lastSleeve = measureSleeve(buffer, arm: arm, sensorWidth: w, sensorHeight: h, sensorPxPerMm: evaluation.pxPerMm)
            evaluation.input.sleeveFraction = lastSleeve
        }
        latestArm = evaluation.arm.map { ($0.shoulder, $0.elbow, $0.mid) }
        let report = checker.evaluate(evaluation.input, mode: mode)
        let evalCopy = evaluation
        let landmarks = arms
        let state = session.onFrame(evalCopy, report: report, cameraPose: cameraPose, nowMs: nowMs) { [converter, config, keepImages] in
            let r = converter.resizedArgb(buffer, longestSide: config.segmentation.samInputSize)
            let jpeg = keepImages ? converter.jpeg(buffer) : nil
            return CapturedFrame(timestampMs: nowMs, pose: cameraPose, intrinsics: intrinsics, imageWidth: w, imageHeight: h,
                                 resizedWidth: r?.width ?? 0, resizedHeight: r?.height ?? 0, resizedArgb: r?.pixels ?? [],
                                 depth: depth, evaluation: evalCopy, cardMmPerPx: cardMmPerPx,
                                 shoulder: landmarks?.shoulder, elbow: landmarks?.elbow, wrist: landmarks?.wrist, jpeg: jpeg)
        }
        analysed += 1
        if lastAnalysisMs > 0 && nowMs > lastAnalysisMs { fps = 0.8 * fps + 0.2 * (1000.0 / Double(nowMs - lastAnalysisMs)) }
        lastAnalysisMs = nowMs
        onStateChange(before, state, report.message, nowMs)
        if nowMs - lastDiagMs >= 1000 {
            lastDiagMs = nowMs
            let i = evaluation.input, dg = evaluation.diag
            // One line per second, visible in the Xcode console: filter on "MuacDiag".
            func n(_ v: Int?) -> String { v.map(String.init) ?? "-" }
            func d(_ v: Double?) -> String { v.map { String(format: "%.2f", $0) } ?? "-" }
            var line = "MuacDiag state=\(state) msg=\(report.message) failed=\(report.failed)"
            line += " tracking=\(i.tracking) Y=\(n(i.brightness.map { Int($0) })) person=\(dg.personFound)"
            line += " visS=\(d(dg.shoulderVisibility)) visE=\(d(dg.elbowVisibility))"
            line += " arm=\(dg.armIssue.map { "\($0)" } ?? "OK") sleeve=\(d(i.sleeveFraction))"
            line += " distMm=\(n(i.distanceMm.map { Int($0) })) depthPx=\(n(dg.depthReliablePixels))"
            line += " card=\(i.markerDetected) angle=\(n(i.obliquityDeg.map { Int($0) })) blur=\(n(i.blurVariance.map { Int($0) }))"
            line += " fps=\(String(format: "%.1f", fps))"
            NSLog("%@", line)
        }
        let captured: [CapturedFrame] = {
            if case .processing = state { return session.machine.keyframes.map { var p = $0.payload; p.thetaRad = $0.thetaRad; return p } }
            return []
        }()
        let placement = placementFor(evaluation, frame: frame, viewSize: viewSize, target: target)
        publish {
            $0.state = state
            if case .capturing = state { $0.message = .perfect } else { $0.message = report.message }
            $0.failed = report.failed
            $0.distanceMm = evaluation.zSurfaceMm
            $0.analysisFps = self.fps
            $0.captured = captured
            $0.input = evaluation.input
            $0.diag = evaluation.diag
            $0.placement = placement
            $0.visionError = false
        }
    }

    private func placementFor(_ e: FrameEvaluation, frame: ARFrame, viewSize: CGSize, target: TargetZone?) -> ArmPlacement {
        guard let zone = target, viewSize.width > 0 else { return .none }
        let s = e.arm.map { frame.toView($0.shoulder, viewSize: viewSize) }
        let el = e.arm.map { frame.toView($0.elbow, viewSize: viewSize) }
        return ArmTargetGuide.placement(zone: zone, shoulder: s.map { Point2(Double($0.x), Double($0.y)) },
                                        elbow: el.map { Point2(Double($0.x), Double($0.y)) }, config: config)
    }

    private func onStateChange(_ before: CaptureState, _ after: CaptureState, _ message: GuidanceMessage, _ nowMs: Int64) {
        var wasCapturing = false
        if case .capturing = before { wasCapturing = true }
        // UIKit haptics and audio are main-thread APIs: side effects are dispatched to the main queue.
        var toSpeak: GuidanceMessage?
        var pulses = 0
        switch after {
        case .capturing where !wasCapturing:
            pulses = 1
            announcer.reset()
            toSpeak = announcer.offer(.perfect, nowMs: nowMs)
        case .processing: pulses = 2
        case .failed: pulses = 3
        case .capturing: break
        default: toSpeak = announcer.offer(message, nowMs: nowMs)
        }
        if pulses == 0 && toSpeak == nil { return }
        DispatchQueue.main.async { [haptics, speak] in
            if pulses > 0 { haptics.pulse(pulses) }
            if let m = toSpeak { speak(m) }
        }
    }

    /// Sleeve fraction on the upright, downsampled image; the arm frame is rebuilt in upright pixels.
    private func measureSleeve(_ buffer: CVPixelBuffer, arm: ArmFrame, sensorWidth: Int, sensorHeight: Int, sensorPxPerMm: Double?) -> Double? {
        guard let detector = sleeve, let image = converter.upright(buffer, downsample: config.guidance.liveDownsample) else { return nil }
        let ds = Double(config.guidance.liveDownsample)
        func up(_ p: Point2) -> Landmark {
            let u = CameraGeometry.sensorToUpright(p, sensorHeight: sensorHeight)
            return Landmark(point: u / ds, visibility: 1)
        }
        guard case let .ok(uarm) = ArmGeometry.frame(shoulder: up(arm.shoulder), elbow: up(arm.elbow), imageHeight: image.height,
                                                     config: config.landmarks) else { return nil }
        let pxPerMm = sensorPxPerMm.map { $0 / ds } ?? (uarm.lengthPx / config.guidance.assumedUpperArmMm)
        let halfWidth = 0.5 * config.landmarks.initialWidthFractionOfArmLength * uarm.lengthPx
        return detector.clothesFraction(image: image, arm: uarm, pxPerMm: pxPerMm, armHalfWidthPx: halfWidth)
    }

    private func detectCard(_ luma: [Float], _ w: Int, _ h: Int) -> Double? {
        let step = config.guidance.cardDownsample
        let sw = w / step, sh = h / step
        var small = [Float](repeating: 0, count: sw * sh)
        for y in 0..<sh { for x in 0..<sw { small[y * sw + x] = luma[y * step * w + x * step] } }
        guard let marker = aruco.detect(gray: small, width: sw, height: sh).first(where: { $0.id == config.card.markerId }) else { return nil }
        return CardScale.mmPerPx(marker: marker, markerSideMm: config.card.markerSideMm) / Double(step)
    }

    private func publish(_ change: @escaping (inout CaptureUi) -> Void) {
        DispatchQueue.main.async { var u = self.ui; change(&u); self.ui = u }
    }

    /// Failure reason for the UI.
    var failure: CaptureFailure? { if case let .failed(r) = session.state { return r } else { return nil } }
}
