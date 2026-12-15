import Foundation

public enum Sex: String, Codable { case f = "F", m = "M" }

/// One saved measurement. No photo, ever, outside the research mode.
public struct MeasurementRecord: Equatable, Codable {
    public var id: String
    public var timestampMs: Int64
    public var ageMonths: Int
    public var sex: Sex
    public var householdCode: String?
    public var rawMuacMm: Double
    public var correctedMuacMm: Double
    public var uncertaintyMm: Double
    public var nutritionClass: String   // NutritionClass.rawValue (SAM, MAM, NORMAL, INCOMPLETE, OUT_OF_RANGE)
    public var color: String            // RED, YELLOW, GREEN
    public var needsTapeCheck: Bool
    public var oedema: String           // YES, NO, UNKNOWN
    public var mode: String             // MeasurementMode.rawValue (ARCORE = depth mode, CARD)
    public var model: String            // ELLIPSE, CIRCLE
    public var keyframesUsed: Int
    public var coverageDeg: Double
    public var fitResidualMm: Double
    public var computeMs: Int64
    public var appVersion: String
    public var tapeMuacMm: Double?
    /// Research session id when raw data were recorded (research mode only).
    public var researchSessionId: String?

    public init(id: String, timestampMs: Int64, ageMonths: Int, sex: Sex, householdCode: String?, rawMuacMm: Double,
                correctedMuacMm: Double, uncertaintyMm: Double, nutritionClass: String, color: String,
                needsTapeCheck: Bool, oedema: String, mode: String, model: String, keyframesUsed: Int,
                coverageDeg: Double, fitResidualMm: Double, computeMs: Int64, appVersion: String,
                tapeMuacMm: Double? = nil, researchSessionId: String? = nil) {
        self.id = id; self.timestampMs = timestampMs; self.ageMonths = ageMonths; self.sex = sex
        self.householdCode = householdCode; self.rawMuacMm = rawMuacMm; self.correctedMuacMm = correctedMuacMm
        self.uncertaintyMm = uncertaintyMm; self.nutritionClass = nutritionClass; self.color = color
        self.needsTapeCheck = needsTapeCheck; self.oedema = oedema; self.mode = mode; self.model = model
        self.keyframesUsed = keyframesUsed; self.coverageDeg = coverageDeg; self.fitResidualMm = fitResidualMm
        self.computeMs = computeMs; self.appVersion = appVersion; self.tapeMuacMm = tapeMuacMm
        self.researchSessionId = researchSessionId
    }
}

/// CSV export: French headers, ';' separator, ',' decimal mark and UTF-8 with BOM so that French-locale Excel opens it
/// directly. Same format as the Android export, so research notebooks read both:
/// `pd.read_csv(f, sep=";", decimal=",", encoding="utf-8-sig")`.
public enum CsvExporter {
    public static let header = [
        "identifiant", "date_heure", "age_mois", "sexe", "code_menage",
        "muac_brut_mm", "muac_corrige_mm", "incertitude_mm", "classe", "couleur", "verifier_ruban",
        "oedeme", "mode", "modele", "images_cles", "couverture_deg", "residu_mm", "temps_calcul_ms",
        "muac_ruban_mm", "version_app", "session_recherche",
    ]
    public static let bom = "\u{FEFF}"

    public static func toCsv(_ records: [MeasurementRecord], timeZone: TimeZone = .current) -> String {
        let fmt = DateFormatter()
        fmt.locale = Locale(identifier: "en_US_POSIX")
        fmt.timeZone = timeZone
        fmt.dateFormat = "yyyy-MM-dd HH:mm:ss"
        var out = bom + header.joined(separator: ";") + "\r\n"
        for r in records {
            let row: [String] = [
                r.id, fmt.string(from: Date(timeIntervalSince1970: Double(r.timestampMs) / 1000)), String(r.ageMonths),
                r.sex.rawValue, text(r.householdCode), num(r.rawMuacMm), num(r.correctedMuacMm), num(r.uncertaintyMm),
                r.nutritionClass, r.color, r.needsTapeCheck ? "oui" : "non", oedema(r.oedema), r.mode, r.model,
                String(r.keyframesUsed), num(r.coverageDeg, 0), num(r.fitResidualMm, 2), String(r.computeMs),
                r.tapeMuacMm.map { num($0) } ?? "", text(r.appVersion), text(r.researchSessionId),
            ]
            out += row.joined(separator: ";") + "\r\n"
        }
        return out
    }

    private static func oedema(_ o: String) -> String {
        switch o {
        case "YES": return "oui"
        case "NO": return "non"
        default: return "ne_sait_pas"
        }
    }

    private static func num(_ v: Double, _ decimals: Int = 1) -> String {
        String(format: "%.\(decimals)f", v).replacingOccurrences(of: ".", with: ",")
    }

    /// Free text: no separator, no line break, no leading formula character (CSV injection).
    private static func text(_ s: String?) -> String {
        guard let s = s else { return "" }
        let clean = s.replacingOccurrences(of: ";", with: ",").replacingOccurrences(of: "\r", with: " ")
            .replacingOccurrences(of: "\n", with: " ").trimmingCharacters(in: .whitespaces)
        if let first = clean.first, "=+-@".contains(first) { return "'" + clean }
        return clean
    }
}
