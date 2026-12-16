import Foundation
import CoreVideo
import MuacCore

/// Image of a kept view for MobileSAM after the capture: already resized (the camera has a small buffer pool, pixel
/// buffers are never retained), sensor orientation.
struct StandaloneImage {
    var width: Int, height: Int
    var resizedWidth: Int, resizedHeight: Int
    var resizedArgb: [UInt32]
}

struct StandaloneCapture {
    var views: [StandaloneKeptView<StandaloneImage>]
    var calibration: StandaloneAruco.Calibration
}

struct StandaloneUi {
    var live: StandaloneLive
    var camera: StandaloneCameraState = .opening
    /// Calibration as checked on the running camera (lens table conversion); notChecked until the first depth frame.
    var calibration: CalibrationStatus = .notChecked
    /// Overlay in SENSOR pixels of imageWidth × imageHeight (mapped by the preview layer).
    var marker: [Point2]?
    var shoulder: Point2?, elbow: Point2?
    var imageWidth = 0, imageHeight = 0
    var analysisFps = 0.0
    var captured: StandaloneCapture?
}

/// EXPERIMENTAL standalone ArUco capture (no ARKit), mirrors Android StandaloneCaptureController: one analysis queue,
/// one frame at a time. Per frame: marker (full resolution) → Apple Vision pose (reference model) → light / sharpness
/// around the arm → sleeve (Selfie Multiclass, every N frames) → MuacCore StandaloneCaptureSession. MobileSAM runs only
/// after the capture (MeasurementOrchestrator.measureStandalone), never together with another heavy model.
final class StandaloneCaptureController: ObservableObject {
    @Published private(set) var ui: StandaloneUi

    private let config: MeasurementConfig
    private let speak: (StandaloneInstruction) -> Void
    private let haptics: Haptics
    private let onFirstView: () -> Void
    private let queue = DispatchQueue(label: "muac-standalone-analysis", qos: .userInitiated)
    private let pose: PoseEstimator = (try? VisionModels.pose(VisionModels.reference.pose)) ?? PoseDetector()
    private let sleeve: ClothingDetector?
    private let converter = ImageConverter()
    private let aruco: ArucoDetector
    private let session: StandaloneCaptureSession<StandaloneImage>
    private let lock = NSLock()
    private var busy = false
    private var closed = false
    // Analysis-queue state.
    private var resetRequested = false
    private var lastSleeve: Double?
    private var analysed = 0
    private var lastMs: Int64 = 0
    private var fps = 0.0
    private var lastInstruction: StandaloneInstruction?
    private var lastSpokenMs = Int64.min / 2

    init(config: MeasurementConfig, haptics: Haptics, onFirstView: @escaping () -> Void, speak: @escaping (StandaloneInstruction) -> Void) {
        self.config = config; self.haptics = haptics; self.onFirstView = onFirstView; self.speak = speak
        aruco = ArucoDetector(config.card)
        session = StandaloneCaptureSession<StandaloneImage>(config: config)
        sleeve = VisionModels.clothing(VisionModels.reference.clothing, config: config.quality)
        var live = StandaloneLive()
        live.targetViews = config.standalone.targetViews
        live.targetCoverageDeg = config.standalone.targetCoverageDeg
        ui = StandaloneUi(live: live)
    }

    /// Camera queue: should this frame be analysed?
    func wantsFrame() -> Bool {
        lock.lock(); defer { lock.unlock() }
        return !closed && !busy
    }

    func onFrame(_ f: StandaloneCameraFrame) {
        lock.lock()
        if busy || closed { lock.unlock(); return }
        busy = true
        lock.unlock()
        queue.async { [self] in
            analyse(f)
            lock.lock(); busy = false; lock.unlock()
        }
    }

    func onCameraState(_ s: StandaloneCameraState) {
        publish { $0.camera = s }
        switch s {
        case .interrupted, .error:
            // Kept views are dropped: the phone may have moved, the calibration may differ.
            queue.async { [self] in
                let live = session.interrupt()
                publish { $0.live = live; $0.marker = nil; $0.shoulder = nil; $0.elbow = nil }
            }
        default: break
        }
    }

    func onCalibrationStatus(_ s: CalibrationStatus) { publish { $0.calibration = s } }

    /// "Recommencer": every kept view is dropped.
    func restart() {
        queue.async { self.resetRequested = true }
        publish { $0.captured = nil }
    }

    func close() { lock.lock(); closed = true; lock.unlock() }

    private func analyse(_ f: StandaloneCameraFrame) {
        if resetRequested {
            resetRequested = false
            session.reset(); lastSleeve = nil; lastInstruction = nil
        }
        let buffer = f.buffer
        let w = CVPixelBufferGetWidth(buffer), h = CVPixelBufferGetHeight(buffer)
        let luma = CameraGeometry.luma(buffer)
        let marker = aruco.detect(gray: luma, width: w, height: h).first { $0.id == config.card.markerId }?.corners
        let arms = pose.detect(buffer)
        let s = arms?.shoulder, e = arms?.elbow
        var arm: ArmFrame?
        if let s, let e, case let .ok(a) = ArmGeometry.frame(shoulder: s, elbow: e, imageHeight: h, config: config.landmarks) { arm = a }
        var brightness: Double?, blur: Double?
        if let arm {
            let roi = armRoi(arm, 0.5 * config.landmarks.initialWidthFractionOfArmLength * arm.lengthPx)
            brightness = ImageQuality.meanBrightness(gray: luma, width: w, height: h, roi: roi)
            blur = ImageQuality.laplacianVariance(gray: luma, width: w, height: h, roi: roi)
            if analysed % config.guidance.sleeveEveryNFrames == 0 { lastSleeve = measureSleeve(buffer, arm: arm, sensorHeight: h) }
        }
        analysed += 1
        let before = session.views.count
        let samSide = config.segmentation.samInputSize
        let live = session.onFrame(StandaloneFrame(timestampMs: f.timestampMs, imageWidth: w, imageHeight: h, calibration: f.calibration,
                                                   corners: marker, shoulder: s, elbow: e, brightness: brightness, blurVariance: blur,
                                                   sleeveFraction: lastSleeve)) { [converter] in
            let r = converter.resizedArgb(buffer, longestSide: samSide)
            return StandaloneImage(width: w, height: h, resizedWidth: r?.width ?? 0, resizedHeight: r?.height ?? 0, resizedArgb: r?.pixels ?? [])
        }
        let after = session.views.count
        if lastMs > 0 && f.timestampMs > lastMs { fps = 0.8 * fps + 0.2 * (1000.0 / Double(f.timestampMs - lastMs)) }
        lastMs = f.timestampMs
        let toSpeak = announce(live.instruction, f.timestampMs)
        let captured: StandaloneCapture? = live.done ? session.sessionCalibration.map { StandaloneCapture(views: session.views, calibration: $0) } : nil
        let pulses = live.done ? 2 : live.failure != nil ? 3 : after > before ? 1 : 0
        let first = before == 0 && after == 1
        DispatchQueue.main.async { [haptics, speak, onFirstView] in
            if first { onFirstView() }
            if pulses > 0 { haptics.pulse(pulses) }
            if let m = toSpeak { speak(m) }
        }
        let fpsNow = fps
        publish {
            $0.live = live; $0.marker = marker; $0.shoulder = s?.point; $0.elbow = e?.point
            $0.imageWidth = w; $0.imageHeight = h; $0.analysisFps = fpsNow
            if let captured { $0.captured = captured }
        }
    }

    private func announce(_ i: StandaloneInstruction, _ nowMs: Int64) -> StandaloneInstruction? {
        let g = config.guidance
        if nowMs - lastSpokenMs < g.minAudioIntervalMs { return nil }
        if i == lastInstruction && nowMs - lastSpokenMs < g.repeatSameMessageMs { return nil }
        lastInstruction = i; lastSpokenMs = nowMs
        return i
    }

    /// Sleeve fraction on the upright, downsampled image (band size from the arm length only: no scale is assumed).
    private func measureSleeve(_ buffer: CVPixelBuffer, arm: ArmFrame, sensorHeight: Int) -> Double? {
        guard let detector = sleeve, let image = converter.upright(buffer, downsample: config.guidance.liveDownsample) else { return nil }
        let ds = Double(config.guidance.liveDownsample)
        func up(_ p: Point2) -> Landmark { Landmark(point: CameraGeometry.sensorToUpright(p, sensorHeight: sensorHeight) / ds, visibility: 1) }
        guard case let .ok(u) = ArmGeometry.frame(shoulder: up(arm.shoulder), elbow: up(arm.elbow), imageHeight: image.height,
                                                  config: config.landmarks) else { return nil }
        let halfWidth = 0.5 * config.landmarks.initialWidthFractionOfArmLength * u.lengthPx
        return detector.clothesFraction(image: image, arm: u, pxPerMm: u.lengthPx / config.guidance.assumedUpperArmMm, armHalfWidthPx: halfWidth)
    }

    private func armRoi(_ arm: ArmFrame, _ halfAcross: Double) -> Roi {
        let ex = abs(arm.normal.x) * halfAcross, ey = abs(arm.normal.y) * halfAcross
        return Roi(Int(min(arm.shoulder.x, arm.elbow.x) - ex), Int(min(arm.shoulder.y, arm.elbow.y) - ey),
                   Int(max(arm.shoulder.x, arm.elbow.x) + ex) + 1, Int(max(arm.shoulder.y, arm.elbow.y) + ey) + 1)
    }

    private func publish(_ change: @escaping (inout StandaloneUi) -> Void) {
        DispatchQueue.main.async { var u = self.ui; change(&u); self.ui = u }
    }
}
