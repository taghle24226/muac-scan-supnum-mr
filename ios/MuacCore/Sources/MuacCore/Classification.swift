import Foundation

public enum NutritionClass: String { case sam = "SAM", mam = "MAM", normal = "NORMAL" }
public enum ResultColor { case red, yellow, green }
public enum Oedema { case yes, no, unknown }
public enum TapeCheckReason: Hashable { case nearSamThreshold, nearMamThreshold, highUncertainty }

public struct Classification: Equatable {
    public var nutritionClass: NutritionClass
    public var color: ResultColor
    /// True: show the most likely class AND "Verifier au ruban".
    public var needsTapeCheck: Bool
    public var tapeCheckReasons: Set<TapeCheckReason>
    /// True when bilateral oedema decided the class regardless of MUAC.
    public var decidedByOedema: Bool
}

/// WHO MUAC classification for children 6-59 months. Pure function.
public enum Classifier {
    public static func classify(muacMm: Double, oedema: Oedema, uncertaintyMm: Double,
                                config: MeasurementConfig) -> Classification {
        let c = config.classification
        if oedema == .yes {
            return Classification(nutritionClass: .sam, color: .red, needsTapeCheck: false,
                                  tapeCheckReasons: [], decidedByOedema: true)
        }
        let cls: NutritionClass
        if muacMm < c.samThresholdMm { cls = .sam }
        else if muacMm < c.mamThresholdMm { cls = .mam }
        else { cls = .normal }
        var reasons = Set<TapeCheckReason>()
        if abs(muacMm - c.samThresholdMm) <= c.borderlineBandMm { reasons.insert(.nearSamThreshold) }
        if abs(muacMm - c.mamThresholdMm) <= c.borderlineBandMm { reasons.insert(.nearMamThreshold) }
        if uncertaintyMm > config.uncertainty.maxUncertaintyMm { reasons.insert(.highUncertainty) }
        return Classification(nutritionClass: cls, color: colorOf(cls), needsTapeCheck: !reasons.isEmpty,
                              tapeCheckReasons: reasons, decidedByOedema: false)
    }

    public static func colorOf(_ cls: NutritionClass) -> ResultColor {
        switch cls {
        case .sam: return .red
        case .mam: return .yellow
        case .normal: return .green
        }
    }

    /// WHO thresholds are only valid for 6-59 months.
    public static func isAgeInValidRange(ageMonths: Int, config: MeasurementConfig) -> Bool {
        ageMonths >= config.classification.minAgeMonths && ageMonths <= config.classification.maxAgeMonths
    }
}
