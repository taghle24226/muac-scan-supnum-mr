package mr.supnum.muacscan.core.classification

import mr.supnum.muacscan.core.config.MeasurementConfig
import kotlin.math.abs

enum class NutritionClass { SAM, MAM, NORMAL, INCOMPLETE, OUT_OF_RANGE }

enum class ResultColor { RED, YELLOW, GREEN, NEUTRAL }

enum class Oedema { YES, NO, UNKNOWN }

enum class TapeCheckReason { NEAR_SAM_THRESHOLD, NEAR_MAM_THRESHOLD, HIGH_UNCERTAINTY, OEDEMA, UNKNOWN_OEDEMA, LIMITED_FIT }

data class Classification(
    val nutritionClass: NutritionClass,
    val color: ResultColor,
    /** True → show the most likely class AND "Vérifier au ruban" (§2.3). */
    val needsTapeCheck: Boolean,
    val tapeCheckReasons: Set<TapeCheckReason>,
    /** True when bilateral oedema decided the class regardless of MUAC. */
    val decidedByOedema: Boolean,
) {
    val incompleteAssessment: Boolean get() = nutritionClass == NutritionClass.INCOMPLETE
}

/** WHO MUAC classification for children 6–59 months (§2.3, §5.8). Pure function. */
object Classifier {
    fun classify(
        muacMm: Double,
        oedema: Oedema,
        uncertaintyMm: Double,
        config: MeasurementConfig,
        ageMonths: Int? = null,
        limitedFit: Boolean = false,
    ): Classification {
        val c = config.classification
        if (oedema == Oedema.YES) {
            return Classification(NutritionClass.SAM, ResultColor.RED, true, setOf(TapeCheckReason.OEDEMA), true)
        }
        if (ageMonths != null && !isAgeInValidRange(ageMonths, config)) {
            return Classification(NutritionClass.OUT_OF_RANGE, ResultColor.NEUTRAL, false, emptySet(), false)
        }
        if (oedema == Oedema.UNKNOWN && muacMm >= c.samThresholdMm) {
            return Classification(NutritionClass.INCOMPLETE, ResultColor.NEUTRAL, true, setOf(TapeCheckReason.UNKNOWN_OEDEMA), false)
        }
        val cls = when {
            muacMm < c.samThresholdMm -> NutritionClass.SAM
            muacMm < c.mamThresholdMm -> NutritionClass.MAM
            else -> NutritionClass.NORMAL
        }
        val reasons = linkedSetOf<TapeCheckReason>()
        if (limitedFit) reasons += TapeCheckReason.LIMITED_FIT
        if (abs(muacMm - c.samThresholdMm) <= c.borderlineBandMm) reasons += TapeCheckReason.NEAR_SAM_THRESHOLD
        if (abs(muacMm - c.mamThresholdMm) <= c.borderlineBandMm) reasons += TapeCheckReason.NEAR_MAM_THRESHOLD
        if (uncertaintyMm > config.uncertainty.maxUncertaintyMm) reasons += TapeCheckReason.HIGH_UNCERTAINTY
        return Classification(cls, colorOf(cls), reasons.isNotEmpty(), reasons, false)
    }

    fun colorOf(cls: NutritionClass): ResultColor = when (cls) {
        NutritionClass.SAM -> ResultColor.RED
        NutritionClass.MAM -> ResultColor.YELLOW
        NutritionClass.NORMAL -> ResultColor.GREEN
        NutritionClass.INCOMPLETE, NutritionClass.OUT_OF_RANGE -> ResultColor.NEUTRAL
    }

    /** WHO thresholds are only valid for 6–59 months (E2 warning). */
    fun isAgeInValidRange(ageMonths: Int, config: MeasurementConfig): Boolean =
        ageMonths in config.classification.minAgeMonths..config.classification.maxAgeMonths
}
