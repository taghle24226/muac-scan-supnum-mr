import SwiftUI
import AVFoundation
import ARKit
import MuacCore

// MARK: Mode texts (Android ui/common/ModeTexts.kt)

enum ModeTexts {
    static func nameKey(_ m: MeasurementMode) -> String {
        switch m {
        case .arkit: return "mode_name_arcore"
        case .card: return "mode_name_card"
        case .standaloneAruco: return "mode_name_standalone"
        }
    }

    static func reasonKey(_ r: ModeUnavailable) -> String {
        switch r {
        case .arNotSupported: return "mode_reason_ar_not_supported"
        case .arNotChecked: return "mode_reason_ar_not_checked"
        case .noDepth: return "mode_reason_no_depth"
        case .depthNotChecked: return "mode_reason_depth_not_checked"
        case .noCamera: return "mode_reason_no_camera"
        case .calibrationNotChecked: return "mode_reason_calibration_not_checked"
        case .noFactoryIntrinsics: return "mode_reason_no_intrinsics"
        case .noFactoryDistortion: return "mode_reason_no_distortion"
        case .distortionCorrectionForced: return "mode_reason_correction_forced"
        case .calibrationSkewed: return "mode_reason_skewed"
        case .distortionConversionImprecise: return "mode_reason_conversion"
        case .segmentationMissing: return "mode_reason_segmentation"
        }
    }

    static func calibrationReasonKey(_ s: CalibrationStatus) -> String {
        let o = CaptureModes.options(DeviceCapabilities(arSupported: true, arDepth: true, calibration: s, segmentation: true))
        return o.first { $0.mode == .standaloneAruco }?.reasons.first.map(reasonKey) ?? "mode_available"
    }

    /// What this iPhone can do, read from the phone (no network): ARKit, LiDAR depth, depth camera for the factory
    /// calibration, MobileSAM runtime in this build.
    static func detect() -> [ModeOption] {
        let ar = ARWorldTrackingConfiguration.isSupported
        let sam = ModelCatalog.byId(ModelCatalog.mobileSam).map { VisionModels.unavailableReason($0) == nil } ?? false
        return CaptureModes.options(DeviceCapabilities(arSupported: ar, arDepth: ar ? ArSupport.depthSupported : nil,
                                                       calibration: StandaloneCameraInfo.probe().status, segmentation: sam))
    }
}

// MARK: Screen

/// EXPERIMENTAL standalone ArUco capture (no ARKit). Shown only when this mode was chosen; never replaces another mode.
struct StandaloneCaptureScreen: View {
    let config: MeasurementConfig
    let onBack: () -> Void
    let onCaptured: ((StandaloneCapture) -> Void)?
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore
    @State private var info = StandaloneCameraInfo.probe()
    @State private var controller: StandaloneCaptureController?
    @State private var camera: StandaloneCamera?
    @State private var delivered = false
    private let preview = PreviewBox()

    var body: some View {
        Group {
            if info.status != .available {
                StandaloneUnavailable(status: info.status, onBack: onBack)
            } else if let controller {
                StandaloneContent(controller: controller, preview: preview, session: camera?.session, onBack: onBack, onCaptured: { cap in
                    guard !delivered else { return }
                    delivered = true
                    onCaptured?(cap)
                })
            } else {
                Color.black.ignoresSafeArea()
            }
        }
        .onAppear(perform: start)
        .onDisappear(perform: stop)
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.willResignActiveNotification)) { _ in
            // Leaving the app (call, lock): an interruption; the kept views are dropped.
            controller?.onCameraState(.interrupted)
        }
    }

    private func start() {
        guard info.status == .available, controller == nil else { return }
        var cam: StandaloneCamera?
        let c = StandaloneCaptureController(config: config, haptics: model.haptics, onFirstView: { cam?.lockFocus() }) { [model, s] i in
            model.audio.speak(stem: "sa_" + i.rawValue.lowercased(), text: s.t(StandaloneTexts.instructionKey(i)))
        }
        cam = StandaloneCamera(info: info, cfg: config.standalone, wantFrame: c.wantsFrame, onFrame: c.onFrame,
                               onState: c.onCameraState, onCalibrationStatus: c.onCalibrationStatus)
        controller = c
        camera = cam
        UIApplication.shared.isIdleTimerDisabled = true
        cam?.start()
    }

    private func stop() {
        camera?.stop()
        controller?.close()
        UIApplication.shared.isIdleTimerDisabled = false
    }
}

enum StandaloneTexts {
    static func instructionKey(_ i: StandaloneInstruction) -> String { "sa_" + i.rawValue.lowercased() }

    static func failureKey(_ f: StandaloneFailure) -> String {
        switch f {
        case .timeout: return "sa_fail_timeout"
        case .armOrCardMoved: return "sa_fail_moved"
        case .calibrationChanged: return "sa_fail_calibration_changed"
        case .calibrationUnavailable: return "sa_fail_calibration"
        case .interrupted: return "sa_fail_interrupted"
        case .coverageTooSmall: return "sa_fail_coverage"
        }
    }

    static func symbol(_ i: StandaloneInstruction) -> String {
        switch i {
        case .showCard, .cardUnreliable: return "qrcode"
        case .moveCloser, .moveBack: return "arrow.up.and.down"
        case .showArm: return "figure.arms.open"
        case .moreLight: return "sun.max.fill"
        case .goToShade: return "sun.haze.fill"
        case .holdStill, .keepArmStill: return "hand.raised.fill"
        case .uncoverArm: return "tshirt"
        case .turnAround: return "arrow.triangle.2.circlepath"
        case .done: return "checkmark.circle.fill"
        case .failed: return "xmark.octagon.fill"
        }
    }
}

struct StandaloneUnavailable: View {
    let status: CalibrationStatus
    let onBack: () -> Void
    @EnvironmentObject var s: SettingsStore
    var body: some View {
        Screen(title: s.t("sa_title"), onBack: onBack, backLabel: s.t("back"), symbol: "camera.fill") {
            Card { VStack(alignment: .leading, spacing: 8) {
                Text(s.t("sa_unavailable_title")).font(Fonts.title)
                Text(s.t(ModeTexts.calibrationReasonKey(status))).font(Fonts.body).accessibilityIdentifier("sa_unavailable_reason")
                Text(s.t("sa_unavailable_help")).font(Fonts.body).foregroundColor(Brand.inkSoft)
            } }
        }
    }
}

/// Holds the preview layer so the overlay can map sensor pixels to the screen (rotation and fill crop included).
final class PreviewBox {
    weak var layer: AVCaptureVideoPreviewLayer?
    func toView(_ p: Point2, _ w: Int, _ h: Int) -> CGPoint? {
        guard let layer, w > 0, h > 0 else { return nil }
        return layer.layerPointConverted(fromCaptureDevicePoint: CGPoint(x: p.x / Double(w), y: p.y / Double(h)))
    }
}

private final class PreviewUIView: UIView {
    override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
    var previewLayer: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }
}

private struct CameraPreview: UIViewRepresentable {
    let session: AVCaptureSession?
    let box: PreviewBox
    func makeUIView(context: Context) -> PreviewUIView {
        let v = PreviewUIView()
        v.previewLayer.videoGravity = .resizeAspectFill
        v.previewLayer.session = session
        box.layer = v.previewLayer
        return v
    }
    func updateUIView(_ v: PreviewUIView, context: Context) {
        if v.previewLayer.session !== session { v.previewLayer.session = session }
        if let c = v.previewLayer.connection, c.isVideoOrientationSupported { c.videoOrientation = .portrait }
        box.layer = v.previewLayer
    }
}

private struct StandaloneContent: View {
    @ObservedObject var controller: StandaloneCaptureController
    let preview: PreviewBox
    let session: AVCaptureSession?
    let onBack: () -> Void
    let onCaptured: (StandaloneCapture) -> Void

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            CameraPreview(session: session, box: preview).ignoresSafeArea()
            StandaloneOverlayView(ui: controller.ui, toView: { preview.toView($0, controller.ui.imageWidth, controller.ui.imageHeight) },
                                  onRestart: controller.restart, onBack: onBack)
        }
        .onChange(of: controller.ui.captured != nil) { has in
            if has, let c = controller.ui.captured { onCaptured(c) }
        }
    }
}

/// Stateless overlay: every value shown comes from `ui`; unknown values are not shown, never estimated.
struct StandaloneOverlayView: View {
    let ui: StandaloneUi
    let toView: (Point2) -> CGPoint?
    let onRestart: () -> Void
    let onBack: () -> Void
    @EnvironmentObject var s: SettingsStore

    private var color: Color {
        let l = ui.live
        if l.failure != nil { return Brand.error }
        if l.done || l.instruction == .turnAround { return .green }
        return l.markerFound && l.armFound ? .orange : Brand.error
    }

    var body: some View {
        let l = ui.live
        ZStack {
            Canvas { ctx, _ in
                if let m = ui.marker, m.count == 4, let pts = Optional(m.compactMap(toView)), pts.count == 4 {
                    var path = Path(); path.addLines(pts); path.closeSubpath()
                    let bad = l.failed.contains(.markerPose) || l.failed.contains(.markerSize)
                    ctx.stroke(path, with: .color(bad ? .orange : .green), lineWidth: 3)
                }
                if let sp = ui.shoulder, let ep = ui.elbow, let a = toView(sp), let b = toView(ep) {
                    var line = Path(); line.move(to: a); line.addLine(to: b)
                    ctx.stroke(line, with: .color(color), lineWidth: 3)
                    let mid = CGPoint(x: (a.x + b.x) / 2, y: (a.y + b.y) / 2)
                    for (p, c) in [(a, Color.orange), (b, Color.purple), (mid, Color.white)] {
                        ctx.fill(Path(ellipseIn: CGRect(x: p.x - 8, y: p.y - 8, width: 16, height: 16)), with: .color(c))
                    }
                }
            }
            .allowsHitTesting(false)
            .ignoresSafeArea()
            RoundedRectangle(cornerRadius: 0).stroke(color, lineWidth: 8).ignoresSafeArea().allowsHitTesting(false)
            VStack(spacing: 8) {
                Text(s.t("sa_title")).font(Fonts.label).foregroundColor(.white)
                    .frame(maxWidth: .infinity).padding(8).background(Color.black.opacity(0.85))
                HStack(spacing: 12) {
                    Image(systemName: StandaloneTexts.symbol(l.instruction)).font(.system(size: 34)).foregroundColor(.white)
                    Text(s.t(StandaloneTexts.instructionKey(l.instruction))).font(Fonts.title).foregroundColor(.white)
                        .accessibilityIdentifier("sa_instruction")
                    Spacer(minLength: 0)
                }
                .padding(12).background(color.opacity(0.9)).clipShape(RoundedRectangle(cornerRadius: 12))
                if l.validViews == 0 && l.failure == nil {
                    Text(s.t("sa_hint")).font(Fonts.bodyMedium).foregroundColor(.white).padding(8).background(Color.black.opacity(0.85))
                }
                Spacer()
                if let f = l.failure {
                    bottomCard(s.t(StandaloneTexts.failureKey(f)), Brand.error, restart: true)
                } else if l.done {
                    bottomCard(s.t("sa_done"), .green, restart: false)
                } else {
                    panel
                    SecondaryButton(title: s.t("back"), action: onBack)
                }
            }
            .padding(12)
        }
    }

    private func fmt(_ v: Double?, _ digits: Int = 0) -> String { v.map { String(format: "%.\(digits)f", locale: Locale(identifier: "en_US_POSIX"), $0) } ?? "—" }

    private var panel: some View {
        let l = ui.live
        let q = MeasurementConfig.default.quality, sc = MeasurementConfig.default.standalone, a = StandaloneAruco.Config()
        var rows: [(Bool, String)] = []
        switch ui.camera {
        case .opening: rows.append((false, s.t("sa_camera_opening")))
        case .error(let code): rows.append((false, s.t("sa_camera_error", Int(code) ?? -1)))
        default: break
        }
        if ui.calibration != .available && ui.calibration != .notChecked { rows.append((false, s.t(ModeTexts.calibrationReasonKey(ui.calibration)))) }
        rows.append((l.markerFound, s.t(l.markerFound ? "sa_marker_found" : "sa_marker_missing")))
        if let r = l.reprojectionPx { rows.append((!l.failed.contains(.markerPose), s.t("sa_marker_pose", fmt(r, 2), fmt(a.maxReprojectionPx, 1)))) }
        if let d = l.cameraToCardMm { rows.append((true, s.t("sa_distance", fmt(d / 10)))) }
        if let m = l.motionMm { rows.append((!l.failed.contains(.motion), s.t("sa_motion", fmt(m, 1), fmt(sc.maxLiveAxisResidualMm)))) }
        if l.armFound {
            rows.append((!l.failed.contains(.brightness), s.t("sa_check_light", fmt(l.brightness), fmt(q.minBrightness), fmt(q.maxBrightness))))
            rows.append((!l.failed.contains(.blur), s.t("sa_check_blur", fmt(l.blurVariance), fmt(q.minBlurVariance))))
            rows.append((!l.failed.contains(.sleeve), s.t("sa_check_sleeve", fmt(l.sleeveFraction.map { $0 * 100 }), fmt(q.maxSleeveFraction * 100))))
        }
        return VStack(alignment: .leading, spacing: 4) {
            Text(s.t("sa_views", l.validViews, l.targetViews)).font(Fonts.titleMedium).foregroundColor(.white).accessibilityIdentifier("sa_views")
            ProgressView(value: min(1, Double(l.validViews) / Double(max(l.targetViews, 1)))).tint(.green)
            if let c = l.coverageDeg {
                Text(s.t("sa_coverage", fmt(c), fmt(l.targetCoverageDeg))).font(Fonts.bodyMedium).foregroundColor(.white)
                ProgressView(value: min(1, c / l.targetCoverageDeg)).tint(.green)
            } else {
                Text(s.t("sa_coverage_unknown")).font(Fonts.bodyMedium).foregroundColor(.white)
            }
            ForEach(Array(rows.enumerated()), id: \.offset) { _, r in
                Text((r.0 ? "✓ " : "✗ ") + r.1).font(Fonts.bodyMedium).foregroundColor(r.0 ? Color(red: 0.55, green: 0.89, blue: 0.56) : Color(red: 1, green: 0.54, blue: 0.5))
            }
            if ui.analysisFps > 0 { Text(s.t("sa_fps", fmt(ui.analysisFps, 1))).font(.caption).foregroundColor(.white) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(10).background(Color.black.opacity(0.85)).clipShape(RoundedRectangle(cornerRadius: 12))
    }

    private func bottomCard(_ text: String, _ c: Color, restart: Bool) -> some View {
        VStack(spacing: 12) {
            Text(text).font(Fonts.title).foregroundColor(c).accessibilityIdentifier("sa_final")
            if restart { PrimaryButton(title: s.t("restart"), action: onRestart) }
            SecondaryButton(title: s.t("back"), action: onBack)
        }
        .padding(16).background(Color.black.opacity(0.85)).clipShape(RoundedRectangle(cornerRadius: 12))
    }
}
