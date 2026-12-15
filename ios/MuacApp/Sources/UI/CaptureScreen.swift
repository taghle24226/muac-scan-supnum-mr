import SwiftUI
import ARKit
import MuacCore

/// E4 - guided capture: camera, arm target zone, live guidance message, progress, diagnostics (debug builds).
struct CaptureScreen: View {
    let mode: MeasurementMode
    let config: MeasurementConfig
    let onBack: () -> Void
    /// Measurement flow: called once with the keyframes; nil = stand-alone capture screen (team tools).
    let onCaptured: (([CapturedFrame]) -> Void)?
    /// Title of the "not compatible" screen (stand-alone tools give their own).
    var titleKey = "home_new_measurement"
    /// Research session with the specific consent: keyframe images are kept (encrypted archive).
    var keepImages = false
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore
    @StateObject private var ar = ArSessionController()
    @State private var controller: CaptureController?

    var body: some View {
        Group {
            if !ArSupport.worldTrackingSupported {
                Screen(title: s.t(titleKey), onBack: onBack, backLabel: s.t("back"), symbol: "camera.fill") {
                    Card { Text(s.t("ar_unsupported")).font(Fonts.body) }
                }
            } else if let controller {
                CaptureContent(controller: controller, ar: ar, mode: mode, config: config, onBack: onBack, onCaptured: onCaptured)
            } else {
                Color.black.ignoresSafeArea()
            }
        }
        .onAppear {
            guard ArSupport.worldTrackingSupported, controller == nil else { return }
            controller = CaptureController(mode: mode, config: config, haptics: model.haptics, keepImages: keepImages) { m in model.audio.speak(m) }
            UIApplication.shared.isIdleTimerDisabled = true   // keep the screen on during the live camera
            ar.start(withDepth: mode == .arkit)
        }
        .onDisappear {
            ar.pause()
            controller?.close()
            UIApplication.shared.isIdleTimerDisabled = false
        }
    }
}

private struct CaptureContent: View {
    @ObservedObject var controller: CaptureController
    let ar: ArSessionController
    let mode: MeasurementMode
    let config: MeasurementConfig
    let onBack: () -> Void
    let onCaptured: (([CapturedFrame]) -> Void)?
    @EnvironmentObject var s: SettingsStore
    @State private var showAll = false
    @State private var delivered = false

    var body: some View {
        GeometryReader { geo in
            ZStack {
                ArCameraView(controller: ar).ignoresSafeArea()
                    .onAppear {
                        let c = controller
                        ar.onFrame = { [weak c] f in c?.onFrame(f, viewSize: geo.size) }
                    }
                overlay
                VStack(spacing: 0) {
                    topBar
                    Spacer()
                    bottomPanel
                }
            }
        }
        .background(Color.black)
        .toolbar(.hidden, for: .navigationBar)
        .onChange(of: controller.ui.state) { state in
            if case .processing = state, !delivered, !controller.ui.captured.isEmpty {
                delivered = true
                onCaptured?(controller.ui.captured)
            }
        }
    }

    private var ui: CaptureUi { controller.ui }

    private var frameColor: Color {
        switch ui.state {
        case .capturing, .processing, .done: return Brand.tapeGreen
        case .ready: return Brand.tapeGreen
        case .adjusting: return Brand.tapeYellow
        default: return Brand.tapeRed
        }
    }

    // MARK: Overlay: target zone, arm, progress

    private var overlay: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 0).stroke(frameColor, lineWidth: 8).ignoresSafeArea()
            if let zone = ui.target {
                let ok = ui.placement == .ok
                RoundedRectangle(cornerRadius: 24)
                    .stroke(ok ? Brand.tapeGreen : Color.white, style: StrokeStyle(lineWidth: 3, dash: [12, 8]))
                    .frame(width: zone.widthPx, height: zone.lengthPx)
                    .position(x: zone.center.x, y: zone.center.y)
                if mode == .arkit {
                    ForEach([(zone.shoulder, "guide_shoulder"), (zone.center, "guide_mid"), (zone.elbow, "guide_elbow")], id: \.1) { p, key in
                        Text(s.t(key)).font(.system(size: 16, weight: .bold)).foregroundColor(.white)
                            .padding(.horizontal, 10).padding(.vertical, 4).background(Capsule().fill(Color.black.opacity(0.5)))
                            .position(x: p.x, y: p.y)
                    }
                } else {
                    Text(s.t("guide_card")).font(.system(size: 16, weight: .bold)).foregroundColor(.white)
                        .padding(8).background(Capsule().fill(Color.black.opacity(0.5)))
                        .position(x: zone.center.x + zone.widthPx, y: zone.center.y)
                }
            }
            if let o = ui.overlay {
                Path { p in p.move(to: o.shoulder); p.addLine(to: o.elbow) }.stroke(Brand.tapeGreen, lineWidth: 5)
                ForEach(Array([o.shoulder, o.mid, o.elbow].enumerated()), id: \.offset) { _, pt in Circle().fill(Color.white).frame(width: 18, height: 18).position(pt) }
            }
            if case let .capturing(_, _, _, progress) = ui.state {
                ZStack {
                    Circle().stroke(Color.white.opacity(0.35), lineWidth: 12)
                    Circle().trim(from: 0, to: progress).stroke(Brand.tapeGreen, style: StrokeStyle(lineWidth: 12, lineCap: .round)).rotationEffect(.degrees(-90))
                }.frame(width: 120, height: 120)
            }
        }
        .allowsHitTesting(false)
    }

    // MARK: Bars

    private var topBar: some View {
        HStack {
            Button(action: onBack) {
                Image(systemName: "chevron.backward").font(.system(size: 22, weight: .bold)).foregroundColor(.white).frame(width: 56, height: 56)
                    .background(Circle().fill(Color.black.opacity(0.45)))
            }.accessibilityLabel(s.t("back"))
            Spacer()
            if mode == .card { Text(s.t("capture_card_mode")).font(.system(size: 14, weight: .semibold)).foregroundColor(.white).padding(8).background(Capsule().fill(Color.black.opacity(0.45))) }
        }.padding(.horizontal, 12).padding(.top, 8)
    }

    private var bottomPanel: some View {
        VStack(spacing: 10) {
            #if DEBUG
            diagnostics
            #else
            Text(s.t("capture_debug", ui.distanceMm.map { String(Int($0)) } ?? "—", Int(ui.analysisFps)))
                .font(Fonts.bodyMedium).foregroundColor(Brand.inkSoft)
            #endif
            if case let .failed(reason) = ui.state {
                Text(s.t(failureKey(reason))).font(Fonts.title).foregroundColor(Brand.ink).multilineTextAlignment(.center)
                PrimaryButton(title: s.t("restart")) { controller.restart() }
            } else {
                HStack(spacing: 14) {
                    Image(systemName: symbol(for: ui.message)).font(.system(size: 30)).foregroundColor(frameColor == Brand.tapeYellow ? Brand.ink : .white)
                        .frame(width: 56, height: 56).background(Circle().fill(frameColor))
                    Text(guidanceText).font(Fonts.title).foregroundColor(Brand.ink)
                    Spacer(minLength: 0)
                }
                if case let .capturing(_, kf, cov, _) = ui.state {
                    Text(s.t("capture_progress", kf, Int(cov))).font(Fonts.bodyMedium).foregroundColor(Brand.inkSoft)
                }
            }
        }
        .padding(18).frame(maxWidth: .infinity)
        .background(RoundedCorner(radius: 28, corners: [.topLeft, .topRight]).fill(Color.white).ignoresSafeArea())
    }

    /// Placement guide first (arm found but not in the zone, tilted, well placed), otherwise the quality message.
    private var guidanceText: String {
        if case .capturing = ui.state { return s.t(GuidanceAudio.names(.perfect).key) }
        if ui.input?.armDetected == true {
            if ui.placement == .tilted { return s.t("guide_vertical") }
            if ui.placement == .offCenter && !ui.failed.contains(.distance) { return s.t("guide_center") }
            if ui.placement == .ok && ui.failed.isEmpty { return s.t("guide_ok") }
        } else if ui.target != nil && ui.message == .showLeftArm {
            return s.t("guide_place_arm")
        }
        return s.t(GuidanceAudio.names(ui.message).key)
    }

    private func failureKey(_ r: CaptureFailure) -> String {
        switch r {
        case .trackingLost: return "failure_tracking_lost"
        case .captureIncomplete: return "failure_capture_incomplete"
        case .searchTimeout: return "failure_search_timeout"
        case .processingFailed: return "failure_processing"
        }
    }

    private func symbol(for m: GuidanceMessage) -> String {
        switch m {
        case .notTracking: return "iphone.gen3.radiowaves.left.and.right"
        case .moreLight: return "lightbulb.fill"
        case .goToShade: return "cloud.sun.fill"
        case .showLeftArm, .wrongArm, .showElbow, .showShoulder: return "hand.raised.fill"
        case .uncoverArm: return "tshirt.fill"
        case .noDepth: return "dot.viewfinder"
        case .showCard: return "rectangle.portrait"
        case .moveCloser: return "arrow.up.left.and.arrow.down.right"
        case .moveBack: return "arrow.down.right.and.arrow.up.left"
        case .faceArm: return "arrow.triangle.2.circlepath"
        case .holdStill: return "hand.raised.slash.fill"
        case .perfect: return "checkmark"
        }
    }

    #if DEBUG
    /// Field diagnostic (debug builds, Android DiagnosticPanel): each check with its raw value and threshold.
    /// Compact by default (failing checks only); tap to show all.
    private var diagnostics: some View {
        let q = config.quality, lm = config.landmarks, depthMin = config.depth.minReliablePixels
        let i = ui.input, d = ui.diag, failed = ui.failed
        func f2(_ v: Double?) -> String { v.map { String(format: "%.2f", locale: Locale(identifier: "en_US_POSIX"), $0) } ?? "—" }
        func n(_ v: Double?) -> String { v.map { String(Int($0)) } ?? "—" }
        var rows: [(Bool, String)] = []
        if ui.visionError { rows.append((false, s.t("diag_models_error"))) }
        rows.append((!failed.contains(.tracking), s.t("diag_tracking")))
        rows.append((!failed.contains(.brightness), s.t("diag_light", n(i?.brightness), n(q.minBrightness), n(q.maxBrightness))))
        let armOk = !failed.contains(.armVisible)
        let sv = f2(d?.shoulderVisibility), ev = f2(d?.elbowVisibility), mv = f2(lm.minVisibility)
        switch d?.armIssue {
        case .none, .noPerson?: rows.append((armOk, armOk ? s.t("diag_arm_ok", sv, ev) : s.t("diag_no_person")))
        case .lowVisibility?: rows.append((armOk, s.t("diag_low_visibility", sv, ev, mv)))
        case .wrongArm?: rows.append((armOk, s.t("diag_wrong_arm", sv, ev)))
        case .elbowHidden?: rows.append((armOk, s.t("diag_elbow_hidden", sv, ev, mv)))
        case .shoulderHidden?: rows.append((armOk, s.t("diag_shoulder_hidden", sv, ev, mv)))
        case .tooShort?: rows.append((armOk, s.t("diag_too_short", n(d?.armLengthPx), n(d?.minArmLengthPx))))
        }
        if armOk {
            rows.append((!failed.contains(.sleeve), s.t("diag_sleeve", i?.sleeveFraction.map { n($0 * 100) } ?? "—", n(q.maxSleeveFraction * 100))))
            if mode == .arkit {
                rows.append((!failed.contains(.distance), s.t("diag_distance", n(i?.distanceMm), n(q.minDistanceMm), n(q.maxDistanceMm),
                                                             d?.depthReliablePixels.map(String.init) ?? "—", depthMin)))
            } else {
                rows.append((!failed.contains(.card), s.t("diag_card")))
            }
            rows.append((!failed.contains(.angle), s.t("diag_angle", n(i?.obliquityDeg), n(q.maxObliquityDeg))))
        }
        if i?.blurVariance == nil && !armOk { rows.append((true, s.t("diag_blur_unknown"))) }
        else { rows.append((!failed.contains(.blur), s.t("diag_blur", n(i?.blurVariance), n(q.minBlurVariance)))) }
        let shown = showAll ? rows : rows.filter { !$0.0 }
        return VStack(alignment: .leading, spacing: 2) {
            Text(s.t("diag_title", Int(ui.analysisFps))).font(.system(size: 14, weight: .bold))
            ForEach(Array(shown.enumerated()), id: \.offset) { _, r in
                Text((r.0 ? "✓ " : "✗ ") + r.1).foregroundColor(r.0 ? Color(hex: 0x8BE28F) : Color(hex: 0xFF8A80))
            }
        }
        .font(.system(size: 13)).foregroundColor(.white).padding(8)
        .frame(maxWidth: .infinity, alignment: .leading).background(RoundedRectangle(cornerRadius: 10).fill(Color.black.opacity(0.75)))
        .onTapGesture { showAll.toggle() }
    }
    #endif
}
