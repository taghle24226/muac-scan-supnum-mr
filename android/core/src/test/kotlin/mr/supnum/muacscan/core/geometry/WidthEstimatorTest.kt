package mr.supnum.muacscan.core.geometry

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.Landmark
import mr.supnum.muacscan.core.model.Point2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class WidthEstimatorTest {
    private val estimator = WidthEstimator(MeasurementConfig.Geometry())
    private val vertical = Point2(0.0, 1.0)
    private val horizontal = Point2(1.0, 0.0)

    @Test
    fun `binary vertical rectangle gives exact width`() {
        // Columns 40..79 inclusive → 40 px wide.
        val mask = FloatMask.fromBooleans(120, 200) { x, _ -> x in 40..79 }
        val w = estimator.measure(mask, Point2(60.0, 100.0), vertical, horizontal, 10.0)
        assertNotNull(w)
        assertEquals(40.0, w!!.widthPx, 0.01)
        assertEquals(5, w.validLines)
    }

    @Test
    fun `anti-aliased rectangle with fractional edges is sub-pixel accurate`() {
        val left = 30.3
        val right = 71.65
        val mask = FloatMask.supersampled(110, 160, ss = 16) { x, _ -> x in left..right }
        val w = estimator.measure(mask, Point2(50.0, 80.0), vertical, horizontal, 10.0)!!
        assertEquals(right - left, w.widthPx, 0.5)
        assertTrue(abs(w.widthPx - (right - left)) < 0.25, "error ${w.widthPx - (right - left)}")
    }

    @Test
    fun `rotated rectangle measured along its normal`() {
        val angle = Math.toRadians(35.0)
        val u = Point2(cos(angle), sin(angle))
        val n = u.perpendicular()
        val c = Point2(100.0, 100.0)
        val halfWidth = 22.4
        val mask = FloatMask.supersampled(200, 200, ss = 8) { x, y ->
            val p = Point2(x, y) - c
            abs(p dot n) <= halfWidth && abs(p dot u) <= 80
        }
        val w = estimator.measure(mask, c, u, n, 12.0)!!
        assertEquals(2 * halfWidth, w.widthPx, 0.5)
    }

    @Test
    fun `ellipse width at centre along minor axis`() {
        val c = Point2(90.0, 120.0)
        val ra = 30.7 // along x
        val rb = 80.0 // along y (arm axis)
        val mask = FloatMask.supersampled(180, 240, ss = 8) { x, y ->
            val dx = (x - c.x) / ra; val dy = (y - c.y) / rb
            dx * dx + dy * dy <= 1
        }
        // A single line exactly at the centre.
        val single = WidthEstimator(MeasurementConfig.Geometry(scanLineCount = 1, minValidScanLines = 1))
        val w = single.measure(mask, c, vertical, horizontal, 0.0)!!
        assertEquals(2 * ra, w.widthPx, 0.5)
    }

    @Test
    fun `median rejects one bad scan line`() {
        // A notch on one of the five lines must not change the median.
        val mask = FloatMask.fromBooleans(120, 200) { x, y -> x in 40..79 && !(y == 90 && x > 70) }
        val w = estimator.measure(mask, Point2(60.0, 100.0), vertical, horizontal, 10.0)!!
        assertEquals(40.0, w.widthPx, 0.01)
    }

    @Test
    fun `returns null when M is outside the mask`() {
        val mask = FloatMask.fromBooleans(100, 100) { x, _ -> x < 10 }
        assertNull(estimator.measure(mask, Point2(60.0, 50.0), vertical, horizontal, 5.0))
    }

    @Test
    fun `returns null when the mask touches no edge (fills the image)`() {
        val mask = FloatMask.fromBooleans(50, 50) { _, _ -> true }
        assertNull(estimator.measure(mask, Point2(25.0, 25.0), vertical, horizontal, 5.0))
        val clipped = FloatMask.fromBooleans(50, 50) { x, _ -> x in 1..35 }
        assertNull(estimator.measure(clipped, Point2(20.0, 25.0), vertical, horizontal, 5.0))
    }

    @Test
    fun `mask validates its size`() {
        val ex = runCatching { FloatMask(10, 10, FloatArray(5)) }.exceptionOrNull()
        assertTrue(ex is IllegalArgumentException)
    }

    @Test
    fun `arm frame from landmarks`() {
        val cfg = MeasurementConfig.Landmarks()
        val r = ArmGeometry.frame(Landmark(Point2(100.0, 100.0), 0.9), Landmark(Point2(100.0, 300.0), 0.95), 1000, cfg)
        val f = (r as ArmFrameResult.Ok).frame
        assertEquals(Point2(100.0, 200.0), f.mid)
        assertEquals(0.0, f.axis.x, 1e-12); assertEquals(1.0, f.axis.y, 1e-12)
        assertEquals(1.0, abs(f.normal.x), 1e-12)
        assertEquals(3, f.pointsAlong(cfg.positivePromptFractions).size)
        assertEquals(Point2(100.0, 160.0), f.pointsAlong(listOf(0.3))[0])
        val neg = f.negativePrompts(40.0, 1.5)
        assertEquals(60.0, abs(neg[0].x - 100.0), 1e-9)
        val box = f.boundingBox(0.25)
        assertEquals(50.0, box[0], 1e-9); assertEquals(350.0, box[3], 1e-9)
    }

    @Test
    fun `arm frame rejects low visibility and short arms`() {
        val cfg = MeasurementConfig.Landmarks()
        assertEquals(
            ArmFrameResult.LowVisibility,
            ArmGeometry.frame(Landmark(Point2(0.0, 0.0), 0.45), Landmark(Point2(0.0, 500.0), 0.9), 1000, cfg),
        )
        assertEquals(
            ArmFrameResult.ArmTooShort,
            ArmGeometry.frame(Landmark(Point2(0.0, 0.0), 0.9), Landmark(Point2(0.0, 149.0), 0.9), 1000, cfg),
        )
    }
}
