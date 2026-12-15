import Foundation
import CryptoKit
import Security
import MuacCore

/// Research mode (Android research/ResearchStore.kt, protocol §2.6, T5.6, T5.7). Off by default, protected by a PIN,
/// and used for a session only when the parent gave the SPECIFIC research consent. Each session is one ZIP
/// (SessionArchive, same format as Android) encrypted with AES-256-GCM; the key stays in the Keychain of this phone
/// (never synced, never in a backup). Export decrypts into a ZIP of session ZIPs, shared with the iOS share sheet.
final class ResearchStore: ObservableObject {
    enum StoreError: Error { case noSpace, noSessions, keyUnavailable }

    @Published private(set) var enabled: Bool
    private let defaults: UserDefaults
    private let dir: URL
    private let exportDir: URL
    private let keyTag = "mr.supnum.muacscan.research-key"
    private static let pinKey = "research_pin_hash", enabledKey = "research_enabled"
    private static let suffix = ".zip.enc"
    private static let minSaveFreeBytes: Int64 = 20 * 1024 * 1024
    private static let minExportFreeBytes: Int64 = 50 * 1024 * 1024

    init(defaults: UserDefaults = .standard, directory: URL? = nil) {
        self.defaults = defaults
        let base = directory ?? FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        dir = base.appendingPathComponent("research")
        exportDir = FileManager.default.temporaryDirectory.appendingPathComponent("research_export")
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        var u = dir
        var values = URLResourceValues(); values.isExcludedFromBackup = true
        try? u.setResourceValues(values)
        enabled = defaults.bool(forKey: Self.enabledKey) && defaults.string(forKey: Self.pinKey) != nil
        clearExports()   // a decrypted export left by a closed app never survives the next launch
    }

    var hasPin: Bool { defaults.string(forKey: Self.pinKey) != nil }

    func setPin(_ pin: String) -> Bool {
        guard let h = PinHasher.hash(pin) else { return false }
        defaults.set(h, forKey: Self.pinKey)
        return true
    }

    func checkPin(_ pin: String) -> Bool { defaults.string(forKey: Self.pinKey).map { PinHasher.verify(pin, $0) } ?? false }

    /// Turning the mode on or off requires the PIN.
    func setEnabled(_ on: Bool, pin: String) -> Bool {
        guard checkPin(pin) else { return false }
        defaults.set(on, forKey: Self.enabledKey)
        enabled = on
        return true
    }

    func sessionCount() -> Int {
        ((try? FileManager.default.contentsOfDirectory(atPath: dir.path)) ?? []).filter { $0.hasSuffix(Self.suffix) }.count
    }

    /// Builds and stores one encrypted session (replaces it when called again with updated metadata, e.g. the tape
    /// MUAC entered later). Throws when it cannot be written: the caller shows "Retry".
    func save(sessionId: String, frames: [SessionArchive.Frame], mode: MeasurementMode, metadata: JsonObject, appVersion: String) throws {
        guard freeSpace(dir) >= Self.minSaveFreeBytes else { throw StoreError.noSpace }
        var meta = JsonObject([("session_id", sessionId), ("app_version", appVersion), ("mode", mode.rawValue), ("platform", "iOS")])
        meta.entries += metadata.entries
        let zip = SessionArchive.write(metadata: meta, frames: frames, convention: SessionArchive.arkitConvention)
        let sealed = try AES.GCM.seal(Data(zip), using: key())
        guard let combined = sealed.combined else { throw StoreError.keyUnavailable }
        try combined.write(to: dir.appendingPathComponent(sessionId + Self.suffix), options: [.atomic, .completeFileProtection])
    }

    /// Decrypts the selected (or all) sessions into one ZIP of session ZIPs, ready for the share sheet.
    /// nil = wrong PIN. Throws when nothing can be exported.
    func export(pin: String, only: String? = nil) throws -> URL? {
        guard checkPin(pin) else { return nil }
        let names = ((try? FileManager.default.contentsOfDirectory(atPath: dir.path)) ?? [])
            .filter { $0.hasSuffix(Self.suffix) && (only == nil || $0 == only! + Self.suffix) }.sorted()
        guard !names.isEmpty else { throw StoreError.noSessions }
        try FileManager.default.createDirectory(at: exportDir, withIntermediateDirectories: true)
        guard freeSpace(exportDir) >= Self.minExportFreeBytes else { throw StoreError.noSpace }
        var outer = ZipWriter()
        for n in names {
            let box = try AES.GCM.SealedBox(combined: Data(contentsOf: dir.appendingPathComponent(n)))
            outer.add(String(n.dropLast(Self.suffix.count)) + ".zip", [UInt8](try AES.GCM.open(box, using: key())))
        }
        let url = exportDir.appendingPathComponent(only == nil ? "sessions_muac.zip" : "session_\(only!).zip")
        try Data(outer.finish()).write(to: url, options: [.atomic, .completeFileProtection])
        return url
    }

    /// Decrypted exports are temporary: removed when the research or rejection screen closes.
    func clearExports() { try? FileManager.default.removeItem(at: exportDir) }

    private func freeSpace(_ url: URL) -> Int64 {
        (try? url.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey]))?.volumeAvailableCapacityForImportantUsage ?? 0
    }

    private func key() throws -> SymmetricKey {
        let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrAccount as String: keyTag,
                                    kSecReturnData as String: true]
        var item: CFTypeRef?
        if SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess, let data = item as? Data {
            return SymmetricKey(data: data)
        }
        let fresh = SymmetricKey(size: .bits256)
        let add: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrAccount as String: keyTag,
                                  kSecValueData as String: fresh.withUnsafeBytes { Data($0) },
                                  kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]
        guard SecItemAdd(add as CFDictionary, nil) == errSecSuccess else { throw StoreError.keyUnavailable }
        return fresh
    }
}

/// One measurement's research session: the capture (kept in memory for the flow only) and its metadata
/// (Android MeasurementFlow.researchMeta / archiveWrite).
struct ResearchSession {
    let id = UUID().uuidString
    let frames: [CapturedFrame]
    let mode: MeasurementMode

    func archiveFrames() -> [SessionArchive.Frame] {
        frames.enumerated().map { i, f in
            let e = f.evaluation
            let d = f.depth
            return SessionArchive.Frame(
                index: i, timestampMs: f.timestampMs, jpeg: f.jpeg.map { [UInt8]($0) }, imageWidth: f.imageWidth,
                imageHeight: f.imageHeight, intrinsics: f.intrinsics, pose: f.pose, thetaRad: f.thetaRad.isFinite ? f.thetaRad : nil,
                shoulder: f.shoulder, elbow: f.elbow, wrist: f.wrist, depthWidth: d?.width ?? 0, depthHeight: d?.height ?? 0,
                depthMm: d?.depthMm, confidence: d?.confidence,
                extra: JsonObject([
                    ("depth_uv", d.map { [$0.uvOriginX, $0.uvOriginY, $0.uvScaleX, $0.uvScaleY] }),
                    ("z_surface_live_mm", e.zSurfaceMm),
                    ("obliquity_deg", e.input.obliquityDeg),
                    ("blur_variance", e.input.blurVariance),
                    ("brightness", e.input.brightness),
                    ("sleeve_fraction", e.input.sleeveFraction),
                ]))
        }
    }

    static func metadata(child: ChildInfo, outcome: MeasurementOutcome?, oedema: Oedema? = nil, tapeMm: Double? = nil) -> JsonObject {
        var success: Any?
        var rejection: Any?
        switch outcome?.result {
        case let .success(r)?:
            success = JsonObject([("raw_perimeter_mm", r.rawPerimeterMm), ("corrected_muac_mm", r.correctedMuacMm),
                                  ("uncertainty_mm", r.uncertaintyMm), ("model", r.model.rawValue), ("a_mm", r.semiAxisAMm),
                                  ("b_mm", r.semiAxisBMm), ("coverage_deg", r.coverageDeg), ("fit_residual_mm", r.fitResidualMm),
                                  ("widths_mm", r.widthsMm), ("bound_active", r.boundActive)])
        case let .rejected(reason, detail)?:
            rejection = "\(reason.rawValue): \(detail)"
        case nil: break
        }
        let oedemaName: String? = oedema.map { $0 == .yes ? "YES" : $0 == .no ? "NO" : "UNKNOWN" }
        return JsonObject([
            ("child", JsonObject([("age_months", child.ageMonths), ("sex", child.sex == .f ? "F" : "M")])),
            ("result", success),
            ("rejection", rejection),
            ("oedema", oedemaName),
            ("tape_muac_mm", tapeMm),
            ("timings_ms", outcome.map { t in JsonObject([("conversion", t.timings.conversionMs), ("segmentation", t.timings.segmentationMs),
                                                          ("width", t.timings.widthMs), ("fit", t.timings.fitMs), ("total", t.timings.totalMs)]) }),
            ("keyframe_diagnostics", outcome.map { o in o.diagnostics.map { d -> Any? in
                d.map { JsonObject([("width_px", $0.widthPx), ("z_surface_mm", $0.zSurfaceMm), ("depth_pixels", $0.reliableDepthPixels),
                                    ("scan_lines", $0.validScanLines), ("mm_per_px", $0.mmPerPx)]) }
            } }),
        ])
    }
}
