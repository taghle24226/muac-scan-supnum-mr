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

    enum StoreError: Error { case historyUnreadable, simulatedFailure }

    /// Test hook (UI tests only, launch argument `-fail_next_save`): the first save fails once.
    private static var simulatedFailures: Int = {
        #if DEBUG
        return ProcessInfo.processInfo.arguments.contains("-fail_next_save") ? 1 : 0
        #else
        return 0
        #endif
    }()

    /// Saves before anything is shown as saved: on failure the in-memory history is left unchanged and the error is
    /// thrown, so the screen can offer to retry (Android MeasurementFlow `Step.Saving`).
    func add(_ r: MeasurementRecord) throws {
        records.insert(r, at: 0)
        do { try save() } catch { records.removeFirst(); throw error }
    }

    func setTapeMuac(id: String, mm: Double) throws {
        guard let i = records.firstIndex(where: { $0.id == id }) else { return }
        let previous = records[i].tapeMuacMm
        records[i].tapeMuacMm = mm
        do { try save() } catch { records[i].tapeMuacMm = previous; throw error }
    }

    func csv() -> String { CsvExporter.toCsv(records.sorted { $0.timestampMs < $1.timestampMs }) }

    // MARK: Encryption

    private func load() throws -> [MeasurementRecord] {
        guard FileManager.default.fileExists(atPath: url.path) else { return [] }
        let box = try AES.GCM.SealedBox(combined: Data(contentsOf: url))
        let plain = try AES.GCM.open(box, using: key())
        return try JSONDecoder().decode([MeasurementRecord].self, from: plain)
    }

    private func save() throws {
        if loadFailed { throw StoreError.historyUnreadable }
        if Self.simulatedFailures > 0 { Self.simulatedFailures -= 1; throw StoreError.simulatedFailure }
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
            throw error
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
