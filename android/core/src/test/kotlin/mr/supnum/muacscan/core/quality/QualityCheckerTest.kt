package mr.supnum.muacscan.core.quality

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.ArmFrame
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.Point2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class QualityCheckerTest {
    private val cfg = MeasurementConfig()
    private val checker = QualityChecker(cfg)
    private val good = LiveFrameInput(
        tracking = true, brightness = 120.0, armDetected = true, sleeveFraction = 0.05,
        distanceMm = 600.0, obliquityDeg = 10.0, blurVariance = 300.0, markerDetected = true,
    )

    private fun eval(i: LiveFrameInput, mode: MeasurementMode = MeasurementMode.ARCORE) = checker.evaluate(i, mode)

    @Test
    fun `all green gives PERFECT`() {
        val r = eval(good)
        assertTrue(r.allGreen)
        assertEquals(GuidanceMessage.PERFECT, r.message)
        assertTrue(r.toFlags().allOk)
    }

    @Test
    fun `each check individually`() {
        assertEquals(GuidanceMessage.NOT_TRACKING, eval(good.copy(tracking = false)).message)
        assertEquals(GuidanceMessage.MORE_LIGHT, eval(good.copy(brightness = 59.9)).message)
        assertEquals(GuidanceMessage.MORE_LIGHT, eval(good.copy(brightness = null)).message)
        assertEquals(GuidanceMessage.GO_TO_SHADE, eval(good.copy(brightness = 220.1)).message)
        assertEquals(GuidanceMessage.SHOW_LEFT_ARM, eval(good.copy(armDetected = false)).message)
        assertEquals(GuidanceMessage.UNCOVER_ARM, eval(good.copy(sleeveFraction = 0.2)).message)
        assertEquals(GuidanceMessage.UNCOVER_ARM, eval(good.copy(sleeveFraction = null)).message)
        assertEquals(GuidanceMessage.MOVE_CLOSER, eval(good.copy(distanceMm = 701.0)).message)
        assertEquals(GuidanceMessage.MOVE_BACK, eval(good.copy(distanceMm = 499.0)).message)
        assertEquals(GuidanceMessage.NO_DEPTH, eval(good.copy(distanceMm = null)).message)
        assertEquals(GuidanceMessage.FACE_ARM, eval(good.copy(obliquityDeg = 30.0)).message)
        assertEquals(GuidanceMessage.FACE_ARM, eval(good.copy(obliquityDeg = null)).message)
        assertEquals(GuidanceMessage.HOLD_STILL, eval(good.copy(blurVariance = 100.0)).message)
        assertEquals(GuidanceMessage.HOLD_STILL, eval(good.copy(blurVariance = null)).message)
    }

    @Test
    fun `boundaries inside the window are green`() {
        assertTrue(eval(good.copy(brightness = 60.0, distanceMm = 500.0)).allGreen)
        assertTrue(eval(good.copy(brightness = 220.0, distanceMm = 700.0, obliquityDeg = 29.9)).allGreen)
    }

    @Test
    fun `priority order follows the spec`() {
        val allBad = LiveFrameInput(false, 10.0, true, 0.9, 900.0, 60.0, 5.0)
        val order = listOf(
            allBad to GuidanceMessage.NOT_TRACKING,
            allBad.copy(tracking = true) to GuidanceMessage.MORE_LIGHT,
            allBad.copy(tracking = true, brightness = 100.0, armDetected = false) to GuidanceMessage.SHOW_LEFT_ARM,
            allBad.copy(tracking = true, brightness = 100.0) to GuidanceMessage.UNCOVER_ARM,
            allBad.copy(tracking = true, brightness = 100.0, sleeveFraction = 0.0) to GuidanceMessage.MOVE_CLOSER,
            allBad.copy(tracking = true, brightness = 100.0, sleeveFraction = 0.0, distanceMm = 600.0) to GuidanceMessage.FACE_ARM,
            allBad.copy(tracking = true, brightness = 100.0, sleeveFraction = 0.0, distanceMm = 600.0, obliquityDeg = 0.0) to GuidanceMessage.HOLD_STILL,
        )
        for ((input, expected) in order) assertEquals(expected, eval(input).message, "for $input")
        val r = eval(allBad)
        assertEquals(
            setOf(QualityCheck.TRACKING, QualityCheck.BRIGHTNESS, QualityCheck.SLEEVE, QualityCheck.DISTANCE, QualityCheck.ANGLE, QualityCheck.BLUR),
            r.failed,
        )
    }

    @Test
    fun `card mode replaces distance by marker presence`() {
        assertTrue(eval(good.copy(distanceMm = null), MeasurementMode.CARD).allGreen)
        val r = eval(good.copy(markerDetected = false), MeasurementMode.CARD)
        assertEquals(GuidanceMessage.SHOW_CARD, r.message)
        assertFalse(r.toFlags().distanceOk)
    }

    @Test
    fun `depth and consistency checks`() {
        assertFalse(checker.depthOk(29))
        assertTrue(checker.depthOk(30))
        assertTrue(checker.fitConsistent(2.99))
        assertFalse(checker.fitConsistent(3.0))
    }

    @Test
    fun `flags map failed checks`() {
        val f = eval(good.copy(blurVariance = 1.0, sleeveFraction = 0.5)).toFlags()
        assertFalse(f.blurOk); assertFalse(f.sleeveOk); assertTrue(f.angleOk); assertTrue(f.distanceOk)
        assertFalse(f.allOk)
    }

    @Test
    fun `sleeve fraction in the band`() {
        val arm = ArmFrame(Point2(50.0, 0.0), Point2(50.0, 100.0), Point2(50.0, 50.0), Point2(0.0, 1.0), Point2(1.0, 0.0), 100.0)
        // 100×100 map: clothes above y=45 (sleeve reaching the band), skin below; background elsewhere (0).
        val map = IntArray(100 * 100) { i ->
            val x = i % 100; val y = i / 100
            when {
                x !in 40 until 60 -> 0
                y < 45 -> 4
                else -> 2
            }
        }
        val f = SleeveAnalyzer.clothesFraction(map, 100, 100, 100, 100, arm, 10.0, 10.0, skinClass = 2, clothesClass = 4)!!
        assertEquals(0.25, f, 1e-9)
        // No skin or clothes pixels in the band → unknown.
        val none = SleeveAnalyzer.clothesFraction(IntArray(100 * 100), 100, 100, 100, 100, arm, 10.0, 10.0, 2, 4)
        assertNull(none)
    }
}
