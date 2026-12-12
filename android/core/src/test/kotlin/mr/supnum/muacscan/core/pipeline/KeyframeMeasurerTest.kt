package mr.supnum.muacscan.core.pipeline

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.ArmFrame
import mr.supnum.muacscan.core.geometry.DepthMap
import mr.supnum.muacscan.core.geometry.FloatMask
import mr.supnum.muacscan.core.geometry.ScaleConverter
import mr.supnum.muacscan.core.model.Intrinsics
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.model.QualityFlags
import mr.supnum.muacscan.core.model.ScaleSource
import mr.supnum.muacscan.core.util.Angles
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KeyframeMeasurerTest {
    private val intr = Intrinsics(1000.0, 1000.0, 320.0, 240.0, 640, 480)
    private val arm = ArmFrame(Point2(320.0, 100.0), Point2(320.0, 380.0), Point2(320.0, 240.0), Point2(0.0, 1.0), Point2(1.0, 0.0), 280.0)
    // 66 px wide vertical arm at 600 mm → 39.6 mm pinhole width.
    private val mask = FloatMask.fromBooleans(640, 480) { x, _ -> x in 287 until 353 }
    private fun depth(v: Int, conf: Int = 255) = DepthMap(160, 120, IntArray(160 * 120) { v }, IntArray(160 * 120) { conf })

    @Test
    fun `depth mode keyframe`() {
        val (kf, diag) = KeyframeMeasurer().measure(mask, arm, intr, 0.3, QualityFlags(), depth(600), 610.0, null)
        kf!!
        assertEquals(66.0, kf.widthPx, 0.01)
        val s = kf.scale as ScaleSource.Depth
        assertEquals(600.0, s.zSurfaceMm)
        assertEquals(1000.0, s.focalPx)
        assertTrue(s.reliablePixels >= 30)
        assertTrue(kf.quality.depthOk)
        assertEquals(0.3, kf.thetaRad)
        assertEquals(600.0, diag.zSurfaceMm)
    }

    @Test
    fun `contaminated mask edges and sparse raw depth use the preferred reliable region`() {
        val surface = IntArray(160 * 120) { if (it % 160 in 77..82) 600 else 900 }
        val conf = IntArray(surface.size) { 255 }
        fun sample(raw: IntArray, dense: IntArray? = null): ScaleSource.Depth {
            val map = DepthMap(160, 120, raw, conf, dense)
            return KeyframeMeasurer().measure(mask, arm, intr, 0.0, QualityFlags(), map, 610.0, null).first!!.scale as ScaleSource.Depth
        }
        assertEquals(600.0, sample(surface).zSurfaceMm)
        val edges = surface.map { if (it == 600) 0 else it }.toIntArray()
        assertEquals(900.0, sample(edges, surface).zSurfaceMm)
        val empty = IntArray(surface.size)
        val denseCore = sample(empty, surface)
        assertTrue(denseCore.dense)
        assertEquals(600.0, denseCore.zSurfaceMm)
        assertEquals(900.0, sample(empty, edges).zSurfaceMm)
    }

    @Test
    fun `width scan lines use the refined masked depth`() {
        val stepped = FloatMask.fromBooleans(640, 480) { x, y ->
            if (y in 234..246) x in 297 until 343 else x in 287 until 353
        }
        val frame = KeyframeMeasurer().measure(stepped, arm, intr, 0.0, QualityFlags(), depth(600), 1200.0, null).first!!
        // At 1200 mm three lines see the 46 px waist. At 600 mm four see 66 px.
        assertEquals(66.0, frame.widthPx, 0.01)
    }

    @Test
    fun `low confidence depth or missing initial z`() {
        val (none, _) = KeyframeMeasurer().measure(mask, arm, intr, 0.0, QualityFlags(), depth(600, conf = 10), 600.0, null)
        assertNull(none)
        assertNull(KeyframeMeasurer().measure(mask, arm, intr, 0.0, QualityFlags(), depth(600), null, null).first)
        val strict = KeyframeMeasurer(MeasurementConfig(depth = MeasurementConfig.Depth(minReliablePixels = 100_000)))
        assertFalse(strict.measure(mask, arm, intr, 0.0, QualityFlags(), depth(600), 600.0, null).first!!.quality.depthOk)
    }

    @Test
    fun `card mode and empty mask`() {
        val (kf, _) = KeyframeMeasurer().measure(mask, arm, intr, 0.0, QualityFlags(), null, null, 0.65)
        // Invert the pinhole silhouette of a cylinder at surface depth 650 mm.
        val k = 66.0 / 2000.0
        val circumference = 2 * kotlin.math.PI * 650 * k * (k + kotlin.math.sqrt(1 + k * k))
        assertEquals(4.5, circumference - kotlin.math.PI * 66 * 0.65, 0.1)
        val width = ScaleConverter(MeasurementConfig.DEFAULT.geometry).widthMm(kf!!.widthPx, kf.scale)
        assertEquals(circumference, kotlin.math.PI * width, 0.01)
        val empty = FloatMask.fromBooleans(640, 480) { _, _ -> false }
        assertNull(KeyframeMeasurer().measure(empty, arm, intr, 0.0, QualityFlags(), null, null, 0.6).first)
    }

    @Test
    fun `subset spreads over the covered angles`() {
        val thetas = List(12) { Angles.toRad(170.0 + 8 * it) } // crosses ±180°
        val idx = KeyframeSubset.select(thetas, 6)
        assertEquals(listOf(0, 2, 4, 7, 9, 11), idx)
        assertEquals(listOf(0, 1, 2), KeyframeSubset.select(thetas.take(3), 6))
    }
}
