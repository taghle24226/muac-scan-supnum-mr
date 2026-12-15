import Foundation
import MuacCore

/// Phase 1 log of "test objet" measurements (Android data/ObjectTestLog.kt, T1.3). Objects only, no personal data,
/// so a plain CSV in the app's private storage is acceptable. Same file name, columns and format as Android:
/// UTF-8 with BOM, ';' separator, '.' decimal point. Read by research/notebooks/05_evaluation.ipynb.
final class ObjectTestLog {
    enum Light: String, CaseIterable, Identifiable {
        case shade = "ombre", sun = "soleil", indoor = "interieur"
        var id: String { rawValue }
        var labelKey: String { switch self { case .shade: return "light_shade"; case .sun: return "light_sun"; case .indoor: return "light_indoor" } }
    }

    static let fileName = "objets_T1.3.csv"
    static let header = ["horodatage", "objet", "perimetre_ref_mm", "distance_cm", "lumiere",
                         "z_surface_mm", "largeur_px", "focale_px",
                         "diametre_stenope_mm", "perimetre_stenope_mm", "diametre_mm", "perimetre_mm",
                         "pixels_profondeur", "sigma_profondeur_mm", "profondeur_fiable", "telephone", "version_app"]

    let url: URL
    private let appVersion: String

    init(directory: URL? = nil, appVersion: String) {
        let base = directory ?? FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        let dir = base.appendingPathComponent("phase1")
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        url = dir.appendingPathComponent(Self.fileName)
        self.appVersion = appVersion
    }

    func count() -> Int {
        guard let text = try? String(contentsOf: url, encoding: .utf8) else { return 0 }
        return max(0, text.split(separator: "\n").count - 1)
    }

    func append(_ r: ObjectTestResult, objectId: String, refPerimeterMm: Double?, distanceCm: Int?, light: Light) throws {
        let ts: String = {
            let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM-dd'T'HH:mm:ss"
            return f.string(from: Date())
        }()
        let row = [ts, clean(objectId), refPerimeterMm.map { f($0) } ?? "", distanceCm.map(String.init) ?? "", light.rawValue,
                   f(r.zSurfaceMm, 0), f(r.widthPx, 2), f(r.focalPx, 1),
                   f(r.diameterPinholeMm, 2), f(r.perimeterPinholeMm, 2), f(r.diameterMm, 2), f(r.perimeterMm, 2),
                   String(r.reliableDepthPixels), f(r.depthSigmaMm, 1), r.depthReliable ? "1" : "0",
                   clean(Self.model()), appVersion].joined(separator: ";") + "\n"
        if !FileManager.default.fileExists(atPath: url.path) {
            try ("\u{FEFF}" + Self.header.joined(separator: ";") + "\n").write(to: url, atomically: true, encoding: .utf8)
        }
        let h = try FileHandle(forWritingTo: url)
        defer { try? h.close() }
        try h.seekToEnd()
        try h.write(contentsOf: Data(row.utf8))
    }

    private func f(_ v: Double, _ decimals: Int = 1) -> String { String(format: "%.\(decimals)f", locale: Locale(identifier: "en_US_POSIX"), v) }
    private func clean(_ s: String) -> String {
        s.replacingOccurrences(of: ";", with: ",").replacingOccurrences(of: "\n", with: " ").trimmingCharacters(in: .whitespaces)
    }

    /// Hardware model ("iPhone16,1"), like Android Build.MODEL; never the user-given device name.
    static func model() -> String {
        var info = utsname(); uname(&info)
        return withUnsafeBytes(of: &info.machine) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }
    }
}
