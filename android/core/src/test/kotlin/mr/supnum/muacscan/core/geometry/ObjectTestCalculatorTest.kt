package mr.supnum.muacscan.core.geometry

import mr.supnum.muacscan.core.Synthetic
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.Intrinsics
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.objecttest.ObjectTestCalculator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI

class ObjectTestCalculatorTest {
    // CPU image 1280×960, depth 160×120 (ratio 8), principal point at the centre.
    private val intr = Intrinsics(1100.0, 1100.0, 640.0, 480.0, 1280, 960)

    /** Vertical tube (circular section) centred in the image: constant depth inside its silhouette. */
    private fun scene(diameter: Double, axisDistance: Double): Pair<DepthMap, Double> {
        val view = Synthetic.ellipseView(diameter / 2, diameter / 2, 0.0, 0.0, axisDistance, intr.fx)
        val halfPx = view.widthPx / 2
        val depth = IntArray(160 * 120) { i ->
            val x = (i % 160 + 0.5) * 8
            if (kotlin.math.abs(x - 640) <= halfPx) Math.round(view.zSurfaceMm).toInt() else 1500
        }
        return DepthMap(160, 120, depth, IntArray(160 * 120) { 255 }) to view.widthPx
    }

    @Test
    fun `tube perimeter from two taps`() {
        val d = 40.0
        val (depth, w) = scene(d, 600.0)
        val r = ObjectTestCalculator().compute(Point2(640 - w / 2, 480.0), Point2(640 + w / 2, 480.0), depth, intr)
        assertNotNull(r)
        r!!
        assertEquals(w, r.widthPx, 1e-9)
        assertEquals(1100.0, r.focalPx, 1e-9)
        // Depth is rounded to whole millimetres, as in ARCore raw depth.
        assertEquals(PI * d, r.perimeterMm, 0.5)
        assertTrue(r.perimeterPinholeMm < r.perimeterMm)
        assertTrue(r.depthReliable)
    }

    @Test
    fun `no depth gives null, sparse depth is flagged`() {
        val (depth, w) = scene(40.0, 600.0)
        val empty = DepthMap(160, 120, depth.depthMm, IntArray(160 * 120))
        assertNull(ObjectTestCalculator().compute(Point2(600.0, 480.0), Point2(680.0, 480.0), empty, intr))
        val strict = ObjectTestCalculator(MeasurementConfig(depth = MeasurementConfig.Depth(minReliablePixels = 10_000)))
        assertFalse(strict.compute(Point2(640 - w / 2, 480.0), Point2(640 + w / 2, 480.0), depth, intr)!!.depthReliable)
        assertNull(ObjectTestCalculator().compute(Point2(1.0, 1.0), Point2(1.0, 1.0), depth, intr))
    }

    @Test
    fun `centre window distance`() {
        val (depth, _) = scene(40.0, 600.0)
        val s = DepthSampler(MeasurementConfig.Depth(), 0.5).sampleAround(depth, 1280, 960, Point2(640.0, 480.0), 20.0)!!
        assertEquals(580.0, s.medianMm, 1.0)
    }
}
