package mr.supnum.muacscan.core.util

import org.junit.jupiter.api.Assertions.assertFalse
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.correction.Calibration
import mr.supnum.muacscan.core.correction.UncertaintyEstimator
import mr.supnum.muacscan.core.fit.EllipseFit
import mr.supnum.muacscan.core.geometry.ArmFrame
import mr.supnum.muacscan.core.geometry.DepthMap
import mr.supnum.muacscan.core.geometry.DepthSampler
import mr.supnum.muacscan.core.geometry.FloatMask
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.PerimeterModel
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.model.Point3
import mr.supnum.muacscan.core.model.Pose
import mr.supnum.muacscan.core.model.Quaternion
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI

class MiscTest {
    @Test
    fun `stats`() {
        assertEquals(2.0, Stats.median(listOf(3.0, 1.0, 2.0)))
        assertEquals(2.5, Stats.median(listOf(4.0, 1.0, 2.0, 3.0)))
        assertEquals(2.5, Stats.mean(listOf(1.0, 2.0, 3.0, 4.0)))
        assertEquals(1.0, Stats.stdDev(listOf(1.0, 2.0, 3.0)), 1e-12)
        assertEquals(0.0, Stats.stdDev(listOf(1.0)))
        assertEquals(0.0, Stats.robustSigma(listOf(1.0)))
        assertEquals(1.4826, Stats.robustSigma(listOf(1.0, 2.0, 3.0)), 1e-9)
        assertThrows(IllegalArgumentException::class.java) { Stats.median(emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { Stats.mean(emptyList()) }
    }

    @Test
    fun `angles`() {
        assertEquals(PI, Angles.wrap(-PI), 1e-12)
        assertEquals(-PI / 2, Angles.wrap(3 * PI / 2), 1e-12)
        assertEquals(PI / 2, Angles.wrap(PI / 2 + 4 * PI), 1e-12)
        // Coverage across the ±π seam.
        assertEquals(40.0, Angles.toDeg(Angles.coverage(listOf(Angles.toRad(170.0), Angles.toRad(-170.0), Angles.toRad(150.0)))), 1e-9)
        assertEquals(0.0, Angles.coverage(listOf(1.0)))
    }

    @Test
    fun `vectors and quaternions`() {
        val q = Quaternion.fromAxisAngle(Point3(0.0, 0.0, 1.0), PI / 2)
        val v = q.rotate(Point3(1.0, 0.0, 0.0))
        assertEquals(0.0, v.x, 1e-12); assertEquals(1.0, v.y, 1e-12)
        val pose = Pose(Point3(1.0, 2.0, 3.0), Quaternion.IDENTITY)
        assertEquals(Point3(1.0, 2.0, 2.0), pose.transformPoint(Point3(0.0, 0.0, -1.0)))
        assertEquals(Point3(0.0, 0.0, -1.0), pose.forward())
        assertEquals(Point3(-1.0, -2.0, -3.0), -pose.translation)
        assertEquals(Point2(2.0, 4.0), Point2(1.0, 2.0) * 2.0)
        assertEquals(5.0, Point2(3.0, 4.0).norm(), 1e-12)
    }

    @Test
    fun `calibration and uncertainty`() {
        val cfg = MeasurementConfig()
        assertEquals(130.0, Calibration(MeasurementConfig.Calibration(1.0, 0.0)).apply(130.0))
        assertEquals(129.6, Calibration(MeasurementConfig.Calibration(1.02, -3.0)).apply(130.0), 1e-9)
        val est = UncertaintyEstimator(cfg)
        val fit = EllipseFit(PerimeterModel.ELLIPSE, 22.0, 18.0, 0.0, 126.0, 0.5, 1.0, 90.0, 5)
        val base = est.estimate(fit, listOf(600.0, 600.0, 600.0), MeasurementMode.ARCORE, 1.0)
        assertEquals(1.0, base, 1e-9) // only the fit term
        val dispersed = est.estimate(fit, listOf(560.0, 600.0, 640.0, 600.0), MeasurementMode.ARCORE, 1.0)
        assertTrue(dispersed > base)
        val lowCoverage = est.estimate(fit.copy(coverageDeg = 30.0), listOf(600.0), MeasurementMode.ARCORE, 1.0)
        assertEquals(kotlin.math.sqrt(1.0 + 1.5 * 1.5), lowCoverage, 1e-9)
        val circle = est.estimate(fit.copy(model = PerimeterModel.CIRCLE), emptyList(), MeasurementMode.CARD, 2.0)
        assertEquals(2 * kotlin.math.sqrt(1.0 + 16.0 + 2.25), circle, 1e-9)
        val dense = est.estimate(fit, listOf(600.0, 600.0, 600.0), MeasurementMode.ARCORE, 1.0, denseDepth = true)
        assertEquals(kotlin.math.sqrt(1.0 + 1.5 * 1.5), dense, 1e-9)
    }

    @Test
    fun `depth sampler takes confident pixels inside the mask near M`() {
        val cfg = MeasurementConfig()
        // Image 160×120, depth 40×30 (ratio 4). Arm: vertical band x ∈ [60, 100).
        val mask = FloatMask.fromBooleans(160, 120) { x, _ -> x in 60 until 100 }
        val arm = ArmFrame(Point2(80.0, 0.0), Point2(80.0, 120.0), Point2(80.0, 60.0), Point2(0.0, 1.0), Point2(1.0, 0.0), 120.0)
        val depth = IntArray(40 * 30) { i -> if ((i % 40) in 15 until 25) 610 else 900 }
        val conf = IntArray(40 * 30) { 255 }
        conf[15 * 40 + 20] = 10 // one low-confidence pixel
        depth[14 * 40 + 18] = 0 // one missing pixel
        val s = DepthSampler(cfg.depth, 0.5).sample(DepthMap(40, 30, depth, conf), mask, arm, 20.0)!!
        assertEquals(610.0, s.medianMm)
        // Rows whose centre is within ±20 px of y = 60 → depth rows 10..19 (centres 42..78), 10 columns.
        assertEquals(10 * 10 - 2, s.reliablePixels)
        assertEquals(0.0, s.robustSigmaMm)
        val none = DepthSampler(cfg.depth, 0.5).sample(DepthMap(40, 30, depth, IntArray(1200)), mask, arm, 20.0)
        assertNull(none)
    }

    @Test
    fun `smoothed depth is used only when raw depth is too sparse`() {
        val cfg = MeasurementConfig()
        val mask = FloatMask.fromBooleans(160, 120) { x, _ -> x in 60 until 100 }
        val arm = ArmFrame(Point2(80.0, 0.0), Point2(80.0, 120.0), Point2(80.0, 60.0), Point2(0.0, 1.0), Point2(1.0, 0.0), 120.0)
        val raw = IntArray(40 * 30) { 615 }
        val dense = IntArray(40 * 30) { 600 }
        val sampler = DepthSampler(cfg.depth, 0.5)
        // Phone held still: raw depth not confident anywhere → smoothed depth, flagged.
        val still = sampler.sample(DepthMap(40, 30, raw, IntArray(1200), dense), mask, arm, 20.0)!!
        assertEquals(600.0, still.medianMm)
        assertTrue(still.dense)
        assertEquals(100, still.reliablePixels)
        // Enough confident raw pixels → raw depth, not flagged.
        val moving = sampler.sample(DepthMap(40, 30, raw, IntArray(1200) { 255 }, dense), mask, arm, 20.0)!!
        assertEquals(615.0, moving.medianMm)
        assertFalse(moving.dense)
        // No smoothed depth and no confident raw depth → nothing.
        assertNull(sampler.sample(DepthMap(40, 30, raw, IntArray(1200)), mask, arm, 20.0))
    }
}
