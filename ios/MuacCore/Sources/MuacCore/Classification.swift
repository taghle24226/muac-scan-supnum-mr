import Foundation

public enum NutritionClass: String { case sam = "SAM", mam = "MAM", normal = "NORMAL", incomplete = "INCOMPLETE", outOfRange = "OUT_OF_RANGE" }
public enum ResultColor { case red, yellow, green, neutral }
public enum Oedema { case yes, no, unknown }
public enum TapeCheckReason: Hashable { case nearSamThreshold, nearMamThreshold, highUncertainty, oedema, unknownOedema, limitedFit }

public struct Classification: Equatable {
    public var nutritionClass: NutritionClass
    public var color: ResultColor
    /// True: show the most likely class AND "Verifier au ruban".
    public var needsTapeCheck: Bool
    public var tapeCheckReasons: Set<TapeCheckReason>
    /// True when bilateral oedema decided the class regardless of MUAC.
    public var decidedByOedema: Bool
    public var incompleteAssessment: Bool { nutritionClass == .incomplete }
}

/// WHO MUAC classification for children 6-59 months. Pure function.
public enum Classifier {
    public static func classify(muacMm: Double, oedema: Oedema, uncertaintyMm: Double,
                                config: MeasurementConfig, ageMonths: Int? = nil, limitedFit: Bool = false) -> Classification {
        let c = config.classification
        if oedema == .yes {
            return Classification(nutritionClass: .sam, color: .red, needsTapeCheck: true,
                                  tapeCheckReasons: [.oedema], decidedByOedema: true)
        }
        if let age = ageMonths, !isAgeInValidRange(ageMonths: age, config: config) {
            return Classification(nutritionClass: .outOfRange, color: .neutral, needsTapeCheck: false,
                                  tapeCheckReasons: [], decidedByOedema: false)
        }
        if oedema == .unknown && muacMm >= c.samThresholdMm {
            return Classification(nutritionClass: .incomplete, color: .neutral, needsTapeCheck: true,
                                  tapeCheckReasons: [.unknownOedema], decidedByOedema: false)
        }
        let cls: NutritionClass
        if muacMm < c.samThresholdMm { cls = .sam }
        else if muacMm < c.mamThresholdMm { cls = .mam }
        else { cls = .normal }
        var reasons = Set<TapeCheckReason>()
        if limitedFit { reasons.insert(.limitedFit) }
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
        case .incomplete, .outOfRange: return .neutral
        }
    }

    /// WHO thresholds are only valid for 6-59 months.
    public static func isAgeInValidRange(ageMonths: Int, config: MeasurementConfig) -> Bool {
        ageMonths >= config.classification.minAgeMonths && ageMonths <= config.classification.maxAgeMonths
    }
}
