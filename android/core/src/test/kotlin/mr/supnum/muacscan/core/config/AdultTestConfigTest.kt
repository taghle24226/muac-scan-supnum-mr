package mr.supnum.muacscan.core.config

import mr.supnum.muacscan.core.Synthetic
import mr.supnum.muacscan.core.fit.EllipseFitter
import mr.supnum.muacscan.core.fit.WidthObservation
import mr.supnum.muacscan.core.model.PerimeterModel
import mr.supnum.muacscan.core.util.Angles
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Adult test mode: only the arm size and the MobileSAM prompts differ from the child configuration. */
class AdultTestConfigTest {
    private val child = MeasurementConfig.DEFAULT
    private val adult = MeasurementConfig.ADULT_TEST

    @Test
    fun `child configuration is unchanged`() {
        assertEquals(MeasurementConfig(), child)
        assertEquals(60.0, child.fit.maxSemiAxisMm)
        assertEquals(150.0, child.guidance.guideUpperArmMm)
    }

    @Test
    fun `adult mode keeps every check and formula, changes only the arm size and prompts`() {
        val sizeOnly = adult.copy(
            landmarks = adult.landmarks.copy(useNegativePrompts = true),
            fit = adult.fit.copy(maxSemiAxisMm = child.fit.maxSemiAxisMm),
            guidance = adult.guidance.copy(guideUpperArmMm = child.guidance.guideUpperArmMm, assumedUpperArmMm = child.guidance.assumedUpperArmMm),
        )
        assertEquals(child, sizeOnly)
        assertTrue(child.landmarks.useNegativePrompts)
        assertEquals(90.0, adult.fit.maxSemiAxisMm)
        assertEquals(300.0, adult.guidance.guideUpperArmMm)
    }

    private fun widths(a: Double, b: Double) = List(10) { i ->
        val t = Angles.toRad(90.0 * i / 9)
        WidthObservation(t, Synthetic.orthoWidth(a, b, Angles.toRad(15.0), t))
    }

    @Test
    fun `adult arm of 380 mm is recovered with the adult bounds`() {
        val fit = EllipseFitter(adult.fit, adult.capture, adult.uncertainty).fit(widths(70.0, 50.0))
        assertEquals(PerimeterModel.ELLIPSE, fit.model)
        assertEquals(Synthetic.ramanujan(70.0, 50.0), fit.perimeterMm, 1e-2)
    }

    @Test
    fun `child bounds would cut the same adult arm short`() {
        val fit = EllipseFitter(child.fit, child.capture, child.uncertainty).fit(widths(70.0, 50.0))
        assertTrue(fit.perimeterMm < Synthetic.ramanujan(70.0, 50.0) - 10.0)
    }
}
