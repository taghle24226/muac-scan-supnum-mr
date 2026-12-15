import SwiftUI
import CoreVideo
import CoreGraphics
import MuacCore

/// One timing result (synthetic image: speed and memory only, never accuracy). Android ModelTiming.
struct ModelTiming: Identifiable {
    let id: String
    let runs: Int
    let medianMs: Int?
    let footprintDeltaMb: Int?
    let error: String?
}

/// Team diagnostic (Tools), Android ui/home/ModelDiagnosticScreen.kt: catalogue with versions, licences and bundled
/// files, and a timing benchmark of the selected RUNNABLE models on a synthetic image. The selection never changes the
/// measurement flow, which always uses `VisionModels.reference`.
struct ModelDiagnosticScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore
    @State private var selection: [ModelRole: String] = Dictionary(uniqueKeysWithValues: ModelRole.allCases.map { ($0, VisionModels.reference.id(for: $0)) })
    @State private var results: [ModelTiming] = []
    @State private var running = false
    @State private var shareItem: SharedFile?

    var body: some View {
        Screen(title: s.t("models_title"), onBack: { model.back() }, backLabel: s.t("back"), symbol: "cpu") {
            Text(s.t("models_explain")).font(Fonts.bodyMedium).foregroundColor(Brand.ink)
                .padding(14).frame(maxWidth: .infinity, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: 16).fill(Brand.saffron.opacity(0.10)))
                .overlay(RoundedRectangle(cornerRadius: 16).stroke(Brand.saffron.opacity(0.55), lineWidth: 1.5))
            ForEach(ModelRole.allCases, id: \.self) { role in
                Card {
                    VStack(alignment: .leading, spacing: 14) {
                        Text(s.t(roleKey(role))).font(Fonts.title).foregroundColor(Brand.ink)
                        ForEach(ModelCatalog.forRole(role, platform: .ios)) { d in row(d, role: role) }
                    }
                }
            }
            if !results.isEmpty {
                Card {
                    VStack(alignment: .leading, spacing: 10) {
                        Text(s.t("models_benchmark")).font(Fonts.title).foregroundColor(Brand.ink)
                        ForEach(results) { t in
                            let name = ModelCatalog.byId(t.id)?.displayName ?? t.id
                            Text(t.error.map { s.t("models_benchmark_failed", name, $0) }
                                 ?? s.t("models_benchmark_result", name, t.medianMs ?? 0, t.runs, t.footprintDeltaMb ?? 0))
                                .font(Fonts.body).foregroundColor(Brand.ink)
                        }
                        Text(s.t("models_benchmark_note")).font(Fonts.bodyMedium).foregroundColor(Brand.inkSoft)
                    }
                }
                SecondaryButton(title: s.t("models_share")) { shareItem = writeCsv().map(SharedFile.init(url:)) }
            }
            PrimaryButton(title: s.t(running ? "models_benchmark_running" : "models_benchmark"), enabled: !running) { run() }
                .accessibilityIdentifier("models_benchmark")
        }
        .sheet(item: $shareItem) { ShareSheet(url: $0.url) }
    }

    private func roleKey(_ r: ModelRole) -> String {
        switch r {
        case .pose: return "models_role_pose"
        case .armSegmentation: return "models_role_segmentation"
        case .clothing: return "models_role_clothing"
        }
    }

    @ViewBuilder private func row(_ d: ModelDescriptor, role: ModelRole) -> some View {
        let (key, color): (String, Color) = {
            switch d.status {
            case .reference: return ("models_status_reference", Brand.green)
            case .candidateLicencePending: return ("models_status_pending", Brand.saffron)
            case .candidateLicenceBlocked: return ("models_status_blocked", Brand.tapeRed)
            case .planned: return ("models_status_planned", Brand.inkSoft)
            }
        }()
        VStack(alignment: .leading, spacing: 6) {
            Text(d.displayName).font(Fonts.titleMedium).foregroundColor(Brand.ink)
            Text(s.t(key)).font(.system(size: 18, weight: .bold)).foregroundColor(color)
                .padding(.horizontal, 14).padding(.vertical, 6).background(Capsule().fill(color.opacity(0.14)))
            Text(s.t("models_version", d.version)).font(Fonts.bodyMedium).foregroundColor(Brand.ink)
            Text(s.t("models_licence", d.licence)).font(Fonts.bodyMedium).foregroundColor(Brand.ink)
            if !d.files.isEmpty {
                let sizes = d.files.map(bundledSizeMb)
                let present = sizes.allSatisfy { $0 != nil }
                Text(present ? s.t("models_file_present", String(format: "%.1f", sizes.compactMap { $0 }.reduce(0, +))) : s.t("models_file_missing"))
                    .font(Fonts.bodyMedium).foregroundColor(present ? Brand.green : Brand.inkSoft)
            }
            if let why = VisionModels.unavailableReason(d), d.runnable {
                Text(why).font(Fonts.bodyMedium).foregroundColor(Brand.inkSoft)
            } else if d.runnable {
                ChoiceChip(title: s.t("models_select"), selected: selection[role] == d.id) { selection[role] = d.id }
            }
        }
    }

    private func bundledSizeMb(_ file: String) -> Double? {
        let ns = file as NSString
        guard let p = Bundle.main.path(forResource: ns.deletingPathExtension, ofType: ns.pathExtension, inDirectory: "models")
                ?? Bundle.main.path(forResource: ns.deletingPathExtension, ofType: ns.pathExtension),
              let size = (try? FileManager.default.attributesOfItem(atPath: p))?[.size] as? NSNumber else { return nil }
        return size.doubleValue / 1e6
    }

    private func run() {
        running = true
        results = []
        let sel = selection
        Task.detached(priority: .userInitiated) {
            let r = ModelBenchmark.run(selection: sel, config: .default)
            await MainActor.run { results = r; running = false }
        }
    }

    private func writeCsv() -> URL? {
        var lines = ["platform,device,model,version,runs,median_ms,footprint_delta_mb,error,input"]
        let device = "\(UIDevice.current.model) iOS \(UIDevice.current.systemVersion)"
        for t in results {
            let fields = ["ios", device, t.id, ModelCatalog.byId(t.id)?.version ?? "", "\(t.runs)", t.medianMs.map(String.init) ?? "",
                          t.footprintDeltaMb.map(String.init) ?? "", t.error ?? "", "synthetic 720x960"]
            lines.append(fields.map { "\"" + $0.replacingOccurrences(of: "\"", with: "'") + "\"" }.joined(separator: ","))
        }
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("muac_model_timing.csv")
        do { try lines.joined(separator: "\n").write(to: url, atomically: true, encoding: .utf8) } catch { return nil }
        return url
    }
}

/// Timing of the selected models on a synthetic scene (no person, a vertical "arm"). Speed and memory only.
enum ModelBenchmark {
    static func footprintMb() -> Int? {
        var info = task_vm_info_data_t()
        var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<natural_t>.size)
        let kr = withUnsafeMutablePointer(to: &info) {
            $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) { task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count) }
        }
        return kr == KERN_SUCCESS ? Int(info.phys_footprint / 1_048_576) : nil
    }

    private static func median(_ runs: Int, _ block: () throws -> Void) rethrows -> Int {
        try block() // warm-up
        var ms: [Int] = []
        for _ in 0..<runs {
            let t0 = DispatchTime.now().uptimeNanoseconds
            try block()
            ms.append(Int((DispatchTime.now().uptimeNanoseconds - t0) / 1_000_000))
        }
        return ms.sorted()[ms.count / 2]
    }

    static func syntheticArgb(_ w: Int, _ h: Int) -> [UInt32] {
        var px = [UInt32](repeating: 0xFF46_505A, count: w * h)
        for y in Int(Double(h) * 0.1)..<Int(Double(h) * 0.9) {
            for x in Int(Double(w) * 0.4)..<Int(Double(w) * 0.6) { px[y * w + x] = 0xFFB0_785A }
        }
        return px
    }

    static func run(selection: [ModelRole: String], config: MeasurementConfig) -> [ModelTiming] {
        let w = 720, h = 960
        let argb = syntheticArgb(w, h)
        let s = Landmark(point: Point2(Double(w) * 0.5, Double(h) * 0.15), visibility: 1)
        let e = Landmark(point: Point2(Double(w) * 0.5, Double(h) * 0.85), visibility: 1)
        guard case .ok(let arm) = ArmGeometry.frame(shoulder: s, elbow: e, imageHeight: h, config: config.landmarks) else { return [] }
        let len = arm.lengthPx
        var out: [ModelTiming] = []
        func measure(_ id: String, runs: Int, _ body: () throws -> Void) {
            let before = footprintMb()
            do {
                let m = try median(runs, body)
                out.append(ModelTiming(id: id, runs: runs, medianMs: m, footprintDeltaMb: footprintMb().flatMap { a in before.map { a - $0 } }, error: nil))
            } catch {
                out.append(ModelTiming(id: id, runs: 0, medianMs: nil, footprintDeltaMb: nil, error: "\(error)"))
            }
        }
        if let id = selection[.pose] {
            measure(id, runs: 5) {
                let pose = try VisionModels.pose(id)
                guard let buffer = pixelBuffer(argb, w, h) else { throw ModelUnavailable.unknown("pixel buffer") }
                _ = pose.detect(buffer)
            }
        }
        if let id = selection[.clothing] {
            measure(id, runs: 5) {
                guard let det = VisionModels.clothing(id, config: config.quality), let image = cgImage(argb, w, h) else {
                    throw ModelUnavailable.notRunnable(ModelCatalog.byId(id)!, VisionModels.unavailableReason(ModelCatalog.byId(id)!) ?? "unavailable")
                }
                _ = det.clothesFraction(image: image, arm: arm, pxPerMm: 2.0, armHalfWidthPx: 0.2 * len)
            }
        }
        if let id = selection[.armSegmentation] {
            measure(id, runs: 3) {
                let sam = try VisionModels.armSegmenter(id, config: config)
                let (rw, rh) = SamTransforms.resizedSize(width: w, height: h, target: config.segmentation.samInputSize)
                let resized = syntheticArgb(rw, rh)
                _ = try sam.segment(resizedArgb: resized, width: w, height: h, arm: arm,
                                    prompts: SamTransforms.armPrompts(arm: arm, config: config.landmarks))
            }
        }
        return out
    }

    static func pixelBuffer(_ argb: [UInt32], _ w: Int, _ h: Int) -> CVPixelBuffer? {
        var pb: CVPixelBuffer?
        guard CVPixelBufferCreate(nil, w, h, kCVPixelFormatType_32BGRA, nil, &pb) == kCVReturnSuccess, let buffer = pb else { return nil }
        CVPixelBufferLockBaseAddress(buffer, [])
        defer { CVPixelBufferUnlockBaseAddress(buffer, []) }
        guard let base = CVPixelBufferGetBaseAddress(buffer) else { return nil }
        let stride = CVPixelBufferGetBytesPerRow(buffer)
        for y in 0..<h {
            let row = base.advanced(by: y * stride).assumingMemoryBound(to: UInt32.self)
            for x in 0..<w { row[x] = argb[y * w + x] } // 0xAARRGGBB read little-endian = B,G,R,A bytes = BGRA
        }
        return buffer
    }

    static func cgImage(_ argb: [UInt32], _ w: Int, _ h: Int) -> CGImage? {
        let data = argb.withUnsafeBufferPointer { Data(buffer: $0) }
        guard let provider = CGDataProvider(data: data as CFData) else { return nil }
        return CGImage(width: w, height: h, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: w * 4, space: CGColorSpaceCreateDeviceRGB(),
                       bitmapInfo: CGBitmapInfo(rawValue: CGBitmapInfo.byteOrder32Little.rawValue | CGImageAlphaInfo.premultipliedFirst.rawValue),
                       provider: provider, decode: nil, shouldInterpolate: false, intent: .defaultIntent)
    }
}
