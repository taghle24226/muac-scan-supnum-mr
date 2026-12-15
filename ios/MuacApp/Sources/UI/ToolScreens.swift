import SwiftUI
import ARKit
import MuacCore

/// Team test tools (Android ui/phase1/Phase1Screens.kt): distance at the screen centre (T1.2) and the tube test (T1.3).
/// Both need the LiDAR depth; without ARKit (simulator) they show the same "not compatible" message as the capture.

/// Live depth at the screen centre, and the object test, computed off the main thread (one frame at a time).
final class ArProbe: ObservableObject {
    struct Live: Equatable {
        var tracking = false
        var centerDistanceMm: Double?
        var centerReliablePixels = 0
        var depthWidth = 0, depthHeight = 0
        var focalPx: Double?
    }
    enum ObjectOutcome: Equatable { case noDepth, notTracking, ok(ObjectTestResult) }

    @Published private(set) var live = Live()
    @Published private(set) var objectTest: ObjectOutcome?
    let ar = ArSessionController()
    private let config = MeasurementConfig.default
    private lazy var sampler = DepthSampler(config.depth, edgeThreshold: config.geometry.edgeThreshold)
    private lazy var calculator = ObjectTestCalculator(config)
    private let queue = DispatchQueue(label: "muac-probe", qos: .userInitiated)
    private var busy = false
    private var pendingEdges: (CGPoint, CGPoint)?
    var viewSize: CGSize = .zero

    func start() {
        ar.onFrame = { [weak self] f in self?.onFrame(f) }
        ar.start(withDepth: true)
    }
    func stop() { ar.pause(); ar.onFrame = nil }

    func requestObjectTest(_ a: CGPoint, _ b: CGPoint) { pendingEdges = (a, b) }
    func clearObjectTest() { pendingEdges = nil; objectTest = nil }

    private func onFrame(_ frame: ARFrame) {
        guard !busy, viewSize != .zero else { return }
        busy = true
        let size = viewSize, edges = pendingEdges
        pendingEdges = nil
        queue.async { [weak self] in
            guard let self else { return }
            let (live, outcome) = self.process(frame, size, edges)
            DispatchQueue.main.async {
                self.live = live
                if let outcome { self.objectTest = outcome }
                self.busy = false
            }
        }
    }

    private func process(_ frame: ARFrame, _ size: CGSize, _ edges: (CGPoint, CGPoint)?) -> (Live, ObjectOutcome?) {
        guard case .normal = frame.camera.trackingState else { return (Live(), edges == nil ? nil : .notTracking) }
        let intrinsics = CameraGeometry.intrinsics(frame.camera)
        let depth = CameraGeometry.depthMap(frame)
        let center = frame.toSensor(CGPoint(x: size.width / 2, y: size.height / 2), viewSize: size)
        let sample = depth.flatMap { sampler.sampleAround($0, imageWidth: intrinsics.width, imageHeight: intrinsics.height,
                                                          center: center, halfWindowPx: config.depth.centerWindowHalfPx) }
        let live = Live(tracking: true, centerDistanceMm: sample?.medianMm, centerReliablePixels: sample?.reliablePixels ?? 0,
                        depthWidth: depth?.width ?? 0, depthHeight: depth?.height ?? 0, focalPx: intrinsics.fx)
        guard let edges else { return (live, nil) }
        let a = frame.toSensor(edges.0, viewSize: size), b = frame.toSensor(edges.1, viewSize: size)
        let r = depth.flatMap { calculator.compute(edgeA: a, edgeB: b, depth: $0, intrinsics: intrinsics) }
        return (live, r.map { .ok($0) } ?? .noDepth)
    }
}

private let overlayFill = Color.black.opacity(0.8)
private func fmt(_ v: Double, _ decimals: Int = 1) -> String { String(format: "%.\(decimals)f", locale: Locale(identifier: "en_US_POSIX"), v) }

/// Shared frame of both tools: camera, status banner, bottom panel. Without ARKit: the "not compatible" card.
private struct ArToolScaffold<Top: View, Bottom: View>: View {
    let title: String
    @ObservedObject var probe: ArProbe
    let onBack: () -> Void
    var onTap: ((CGPoint) -> Void)?
    @ViewBuilder var top: () -> Top
    @ViewBuilder var bottom: () -> Bottom
    @EnvironmentObject var s: SettingsStore

    var body: some View {
        if !ArSupport.worldTrackingSupported {
            Screen(title: title, onBack: onBack, backLabel: s.t("back"), symbol: "ruler") {
                Card { Text(s.t("ar_unsupported")).font(Fonts.body) }
            }
        } else {
            GeometryReader { geo in
                ZStack {
                    ArCameraView(controller: probe.ar).ignoresSafeArea()
                    Color.clear.contentShape(Rectangle()).gesture(SpatialTapGesture().onEnded { onTap?($0.location) })
                    VStack(spacing: 0) {
                        if !ArSupport.depthSupported { banner(s.t("ar_no_depth_api")) }
                        else if let e = probe.ar.status { banner(s.t("ar_error", e)) }
                        else if !probe.live.tracking { banner(s.t("guidance_not_tracking")) }
                        top()
                        Spacer()
                        VStack(alignment: .leading, spacing: 8) {
                            bottom()
                            Button(action: onBack) {
                                Text(s.t("back")).font(Fonts.label).foregroundColor(.white).frame(maxWidth: .infinity, minHeight: 56)
                                    .overlay(RoundedRectangle(cornerRadius: 28).stroke(Color.white, lineWidth: 2))
                            }
                        }.padding(14).background(overlayFill.ignoresSafeArea(edges: .bottom))
                    }
                }
                .onAppear { probe.viewSize = geo.size; probe.start(); UIApplication.shared.isIdleTimerDisabled = true }
                .onChange(of: geo.size) { probe.viewSize = $0 }
                .onDisappear { probe.stop(); UIApplication.shared.isIdleTimerDisabled = false }
            }
            .background(Color.black)
            .toolbar(.hidden, for: .navigationBar)
        }
    }

    private func banner(_ text: String) -> some View {
        Text(text).font(Fonts.body).foregroundColor(.white).padding(16).frame(maxWidth: .infinity, alignment: .leading)
            .background(Brand.tapeRed)
    }
}

/// T1.2: camera preview + median raw depth at the screen centre.
struct DistanceScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore
    @StateObject private var probe = ArProbe()

    var body: some View {
        let q = MeasurementConfig.default.quality
        ArToolScaffold(title: s.t("menu_distance"), probe: probe, onBack: { model.back() }) {
            EmptyView()
        } bottom: {
            let d = probe.live.centerDistanceMm
            let color: Color = d == nil ? Brand.tapeRed : (d! < q.minDistanceMm || d! > q.maxDistanceMm) ? Brand.tapeYellow : Brand.tapeGreen
            Text(d.map { s.t("distance_value", fmt($0, 0)) } ?? s.t("distance_unknown"))
                .font(.system(size: 40, weight: .bold)).foregroundColor(color)
            Text(s.t("distance_details", probe.live.centerReliablePixels, probe.live.depthWidth, probe.live.depthHeight,
                     probe.live.focalPx.map { fmt($0, 0) } ?? "—")).font(Fonts.bodyMedium).foregroundColor(.white)
        }
        .overlay {
            if ArSupport.worldTrackingSupported {
                ZStack { Circle().stroke(Color.white, lineWidth: 3).frame(width: 48, height: 48); Circle().fill(Color.white).frame(width: 8, height: 8) }
                    .allowsHitTesting(false)
            }
        }
    }
}

/// T1.3: tap the two edges of a tube -> diameter and perimeter, logged to CSV for 05_evaluation.
struct ObjectTestScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore
    @StateObject private var probe = ArProbe()
    @State private var taps: [CGPoint] = []
    @State private var objectId = ""
    @State private var refMm = ""
    @State private var distanceCm = ""
    @State private var light: ObjectTestLog.Light = .shade
    @State private var savedCount = 0
    @State private var shareItem: SharedFile?
    @State private var writeFailed = false
    private var log: ObjectTestLog { ObjectTestLog(appVersion: model.appVersion) }

    var body: some View {
        ArToolScaffold(title: s.t("menu_object_test"), probe: probe, onBack: { model.back() }, onTap: tap) {
            Text(s.t(taps.count < 2 ? "object_test_hint" : "object_test_hint_again")).font(Fonts.bodyMedium).foregroundColor(.white)
                .padding(12).frame(maxWidth: .infinity, alignment: .leading).background(overlayFill)
        } bottom: {
            outcomeView
            HStack(spacing: 8) {
                field("object_id", $objectId, .default)
                field("object_ref_mm", $refMm, .decimalPad)
                field("object_distance_cm", $distanceCm, .numberPad)
            }
            HStack(spacing: 8) {
                ForEach(ObjectTestLog.Light.allCases) { l in ChoiceChip(title: s.t(l.labelKey), selected: light == l) { light = l } }
            }
            HStack(spacing: 8) {
                PrimaryButton(title: s.t("object_save"), enabled: okResult != nil && !objectId.trimmingCharacters(in: .whitespaces).isEmpty, action: save)
                Button { shareItem = SharedFile(url: log.url) } label: {
                    Text(s.t("object_share", savedCount)).font(Fonts.label).foregroundColor(.white).frame(maxWidth: .infinity, minHeight: 56)
                        .overlay(RoundedRectangle(cornerRadius: 28).stroke(Color.white, lineWidth: 2))
                }.disabled(savedCount == 0)
            }
            if writeFailed { Text(s.t("export_failed")).font(Fonts.bodyMedium).foregroundColor(Brand.tapeRed) }
        }
        .overlay {
            ZStack {
                ForEach(Array(taps.enumerated()), id: \.offset) { _, p in Circle().fill(Color.yellow).frame(width: 28, height: 28).position(p) }
                if taps.count == 2 { Path { $0.move(to: taps[0]); $0.addLine(to: taps[1]) }.stroke(Color.yellow, lineWidth: 4) }
            }.allowsHitTesting(false)
        }
        .onAppear { savedCount = log.count() }
        .sheet(item: $shareItem) { ShareSheet(url: $0.url) }
    }

    private var okResult: ObjectTestResult? { if case let .ok(r) = probe.objectTest { return r } else { return nil } }

    @ViewBuilder private var outcomeView: some View {
        switch probe.objectTest {
        case nil:
            Text(probe.live.centerDistanceMm.map { s.t("distance_value", fmt($0, 0)) } ?? s.t("distance_unknown"))
                .font(Fonts.bodyMedium).foregroundColor(.white)
        case .noDepth: Text(s.t("object_test_no_depth")).font(Fonts.bodyMedium).foregroundColor(Brand.tapeRed)
        case .notTracking: Text(s.t("guidance_not_tracking")).font(Fonts.bodyMedium).foregroundColor(Brand.tapeRed)
        case let .ok(r):
            Text(s.t("object_test_perimeter", fmt(r.perimeterMm))).font(.system(size: 32, weight: .bold))
                .foregroundColor(r.depthReliable ? Brand.tapeGreen : Brand.tapeYellow)
            Text(s.t("object_test_details", fmt(r.diameterMm), fmt(r.perimeterPinholeMm), fmt(r.widthPx), fmt(r.zSurfaceMm, 0),
                     fmt(r.focalPx, 0), r.reliableDepthPixels)).font(Fonts.bodyMedium).foregroundColor(.white)
            if !r.depthReliable { Text(s.t("object_test_depth_weak")).font(Fonts.bodyMedium).foregroundColor(Brand.tapeYellow) }
        }
    }

    private func field(_ key: String, _ text: Binding<String>, _ keyboard: UIKeyboardType) -> some View {
        TextField(s.t(key), text: text).keyboardType(keyboard).font(Fonts.bodyMedium).foregroundColor(.white)
            .padding(10).overlay(RoundedRectangle(cornerRadius: 10).stroke(Color.white.opacity(0.7), lineWidth: 1.5))
    }

    private func tap(_ p: CGPoint) {
        if taps.count >= 2 { taps.removeAll(); probe.clearObjectTest() }
        taps.append(p)
        if taps.count == 2 { probe.requestObjectTest(taps[0], taps[1]) }
    }

    private func save() {
        guard let r = okResult else { return }
        do {
            try log.append(r, objectId: objectId, refPerimeterMm: Double(refMm.replacingOccurrences(of: ",", with: ".")),
                           distanceCm: Int(distanceCm), light: light)
            writeFailed = false
            savedCount = log.count()
            taps.removeAll()
            probe.clearObjectTest()
        } catch { writeFailed = true }
    }
}
