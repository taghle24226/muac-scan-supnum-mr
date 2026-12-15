package mr.supnum.muacscan.core.classification

import mr.supnum.muacscan.core.config.MeasurementConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class ClassifierTest {
    private val cfg = MeasurementConfig()

    @ParameterizedTest(name = "{0} mm → {1}, tape check {2}")
    @CsvSource(
        "110.0, SAM,    false",
        "111.9, SAM,    false",
        "112.0, SAM,    true",
        "114.0, SAM,    true",
        "115.0, MAM,    true",
        "117.0, MAM,    true",
        "118.0, MAM,    true",
        "118.1, MAM,    false",
        "121.9, MAM,    false",
        "122.0, MAM,    true",
        "124.0, MAM,    true",
        "125.0, NORMAL, true",
        "128.0, NORMAL, true",
        "128.1, NORMAL, false",
        "140.0, NORMAL, false",
    )
    fun `WHO thresholds and borderline band`(muac: Double, expected: NutritionClass, tape: Boolean) {
        val r = Classifier.classify(muac, Oedema.NO, 1.0, cfg)
        assertEquals(expected, r.nutritionClass)
        assertEquals(tape, r.needsTapeCheck)
        assertEquals(Classifier.colorOf(expected), r.color)
        assertFalse(r.decidedByOedema)
    }

    @Test
    fun `colors`() {
        assertEquals(ResultColor.RED, Classifier.classify(100.0, Oedema.NO, 0.0, cfg).color)
        assertEquals(ResultColor.YELLOW, Classifier.classify(120.0, Oedema.NO, 0.0, cfg).color)
        assertEquals(ResultColor.GREEN, Classifier.classify(140.0, Oedema.NO, 0.0, cfg).color)
    }

    @Test
    fun `bilateral oedema overrides MUAC`() {
        val r = Classifier.classify(150.0, Oedema.YES, 10.0, cfg)
        assertEquals(NutritionClass.SAM, r.nutritionClass)
        assertEquals(ResultColor.RED, r.color)
        assertTrue(r.decidedByOedema)
        assertTrue(r.needsTapeCheck)
        assertFalse(r.incompleteAssessment)
    }

    @Test
    fun `age and oedema determine eligibility before the MUAC thresholds`() {
        for (age in listOf(5, 60)) {
            assertEquals(NutritionClass.OUT_OF_RANGE, Classifier.classify(105.0, Oedema.UNKNOWN, 1.0, cfg, age).nutritionClass)
            assertEquals(NutritionClass.SAM, Classifier.classify(140.0, Oedema.YES, 1.0, cfg, age).nutritionClass)
        }
        for (age in listOf(6, 59)) {
            val pending = Classifier.classify(115.0, Oedema.UNKNOWN, 1.0, cfg, age)
            assertTrue(pending.incompleteAssessment && pending.needsTapeCheck)
            assertEquals(ResultColor.NEUTRAL, pending.color)
            assertEquals(NutritionClass.SAM, Classifier.classify(114.9, Oedema.UNKNOWN, 1.0, cfg, age).nutritionClass)
        }
        assertTrue(Classifier.classify(145.0, Oedema.NO, 1.0, cfg, limitedFit = true).needsTapeCheck)
    }

    @Test
    fun `high uncertainty requires tape check even far from thresholds`() {
        val r = Classifier.classify(140.0, Oedema.NO, 5.1, cfg)
        assertTrue(r.needsTapeCheck)
        assertEquals(setOf(TapeCheckReason.HIGH_UNCERTAINTY), r.tapeCheckReasons)
        assertFalse(Classifier.classify(140.0, Oedema.NO, 5.0, cfg).needsTapeCheck)
    }

    @Test
    fun `reasons identify the threshold`() {
        assertEquals(setOf(TapeCheckReason.NEAR_SAM_THRESHOLD), Classifier.classify(113.0, Oedema.NO, 1.0, cfg).tapeCheckReasons)
        assertEquals(setOf(TapeCheckReason.NEAR_MAM_THRESHOLD), Classifier.classify(126.0, Oedema.NO, 1.0, cfg).tapeCheckReasons)
    }

    @Test
    fun `configurable borderline band`() {
        val narrow = cfg.copy(classification = cfg.classification.copy(borderlineBandMm = 1.0))
        assertFalse(Classifier.classify(117.0, Oedema.NO, 1.0, narrow).needsTapeCheck)
    }

    @Test
    fun `age range 6 to 59 months`() {
        assertFalse(Classifier.isAgeInValidRange(5, cfg))
        assertTrue(Classifier.isAgeInValidRange(6, cfg))
        assertTrue(Classifier.isAgeInValidRange(59, cfg))
        assertFalse(Classifier.isAgeInValidRange(60, cfg))
    }
}
