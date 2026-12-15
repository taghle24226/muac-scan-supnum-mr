import Foundation
import CryptoKit
import Security
import MuacCore

/// Encrypted local storage of the measurement history (Android: Room + SQLCipher, key in the Android Keystore).
/// iOS: one JSON document encrypted with AES-256-GCM (CryptoKit); the key lives in the Keychain, readable only after
/// the first unlock, never synced to iCloud and never in a backup. The file also has iOS Data Protection.
final class SecureStore: ObservableObject {
    @Published private(set) var records: [MeasurementRecord] = []
    private let url: URL
    private let keyTag = "mr.supnum.muacscan.history-key"
    /// True when an existing file could not be read (key unavailable, corrupted): saving would erase it.
    private var loadFailed = false

    init(directory: URL? = nil) {
        let dir = directory ?? FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        url = dir.appendingPathComponent("history.enc")
        do { records = try load() } catch {
            records = []
            loadFailed = FileManager.default.fileExists(atPath: url.path)
            NSLog("MuacScan: history could not be read, saving disabled to protect it: \(error)")
        }
    }

    func add(_ r: MeasurementRecord) {
        records.insert(r, at: 0)
        save()
    }

    func setTapeMuac(id: String, mm: Double) {
        guard let i = records.firstIndex(where: { $0.id == id }) else { return }
        records[i].tapeMuacMm = mm
        save()
    }

    func csv() -> String { CsvExporter.toCsv(records.sorted { $0.timestampMs < $1.timestampMs }) }

    // MARK: Encryption

    private func load() throws -> [MeasurementRecord] {
        guard FileManager.default.fileExists(atPath: url.path) else { return [] }
        let box = try AES.GCM.SealedBox(combined: Data(contentsOf: url))
        let plain = try AES.GCM.open(box, using: key())
        return try JSONDecoder().decode([MeasurementRecord].self, from: plain)
    }

    private func save() {
        if loadFailed { return }
        do {
            let plain = try JSONEncoder().encode(records)
            let box = try AES.GCM.seal(plain, using: key())
            try box.combined!.write(to: url, options: [.atomic, .completeFileProtection])
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            var u = url
            try u.setResourceValues(values)
        } catch {
            NSLog("MuacScan: history could not be saved: \(error)")
        }
    }

    private func key() throws -> SymmetricKey {
        let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrAccount as String: keyTag,
                                    kSecReturnData as String: true]
        var item: CFTypeRef?
        if SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess, let data = item as? Data {
            return SymmetricKey(data: data)
        }
        let fresh = SymmetricKey(size: .bits256)
        let data = fresh.withUnsafeBytes { Data($0) }
        let add: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrAccount as String: keyTag,
                                  kSecValueData as String: data,
                                  kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]
        guard SecItemAdd(add as CFDictionary, nil) == errSecSuccess else { throw CocoaError(.fileWriteUnknown) }
        return fresh
    }
}

/// Adult test mode log (phase 1 volunteers, jury demonstrations). Same CSV as Android (adultes_test.csv): volunteers
/// are identified by a code only (V01...), never by name, and kept apart from the children's encrypted history.
final class AdultTestLog {
    static let fileName = "adultes_test.csv"
    static let header = [
        "horodatage", "volontaire", "essai", "statut",
        "muac_app_mm", "perimetre_brut_mm", "incertitude_mm", "muac_ruban_mm", "ecart_mm",
        "distance_mm", "images_cles", "couverture_deg", "modele", "residu_mm", "a_mm", "b_mm",
        "mode", "temps_calcul_ms", "telephone", "version_app",
    ]
    let url: URL

    init() {
        let dir = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("phase1")
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        url = dir.appendingPathComponent(Self.fileName)
    }

    func count() -> Int {
        guard let s = try? String(contentsOf: url, encoding: .utf8) else { return 0 }
        return max(0, s.split(separator: "\n").count - 1)
    }

    /// One scan of one volunteer: a measurement, or a refusal (kept: the refusal rate is a project target).
    func append(volunteer: String, attempt: Int, result: MeasurementResult, tapeMm: Double?, distanceMm: Double?,
                computeMs: Int64, device: String, appVersion: String) {
        var out = ""
        if !FileManager.default.fileExists(atPath: url.path) { out = "\u{FEFF}" + Self.header.joined(separator: ";") + "\n" }
        let fmt = DateFormatter()
        fmt.locale = Locale(identifier: "en_US_POSIX")
        fmt.dateFormat = "yyyy-MM-dd'T'HH:mm:ss"
        var row: [String]
        switch result {
        case let .success(r):
            row = [fmt.string(from: Date()), clean(volunteer), String(attempt), "mesure", f(r.correctedMuacMm), f(r.rawPerimeterMm),
                   f(r.uncertaintyMm), tapeMm.map { f($0) } ?? "", tapeMm.map { f(r.correctedMuacMm - $0) } ?? "",
                   distanceMm.map { f($0, 0) } ?? "", String(r.keyframesUsed), f(r.coverageDeg, 0), r.model.rawValue,
                   f(r.fitResidualMm, 2), f(r.semiAxisAMm), f(r.semiAxisBMm), r.mode.rawValue, String(computeMs),
                   clean(device), appVersion]
        case let .rejected(reason, _):
            row = [fmt.string(from: Date()), clean(volunteer), String(attempt), "refus:" + reason.rawValue, "", "", "",
                   tapeMm.map { f($0) } ?? "", "", distanceMm.map { f($0, 0) } ?? "", "", "", "", "", "", "", "",
                   String(computeMs), clean(device), appVersion]
        }
        out += row.joined(separator: ";") + "\n"
        if let h = try? FileHandle(forWritingTo: url) {
            h.seekToEndOfFile(); h.write(out.data(using: .utf8)!); try? h.close()
        } else {
            try? out.write(to: url, atomically: true, encoding: .utf8)
        }
    }

    private func f(_ v: Double, _ decimals: Int = 1) -> String { String(format: "%.\(decimals)f", v) }
    private func clean(_ s: String) -> String { s.replacingOccurrences(of: ";", with: ",").replacingOccurrences(of: "\n", with: " ").trimmingCharacters(in: .whitespaces) }
}
