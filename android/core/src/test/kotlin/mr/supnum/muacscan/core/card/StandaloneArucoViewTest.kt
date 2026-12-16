package mr.supnum.muacscan.core.card

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.ArmFrame
import mr.supnum.muacscan.core.geometry.FloatMask
import mr.supnum.muacscan.core.geometry.WidthEstimator
import mr.supnum.muacscan.core.model.Point2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Mask + arm frame → standalone view: the silhouette points are the mask borders on the normal through M. */
class StandaloneArucoViewTest {
    private val widths = WidthEstimator(MeasurementConfig.DEFAULT.geometry)
    private val arm = ArmFrame(Point2(130.0, 20.0), Point2(130.0, 180.0), Point2(130.0, 100.0), Point2(0.0, 1.0), Point2(1.0, 0.0), 160.0)
    private val corners = listOf(Point2(10.0, 10.0), Point2(70.0, 10.0), Point2(70.0, 70.0), Point2(10.0, 70.0))

    @Test
    fun `edges of a vertical band`() {
        val mask = FloatMask.supersampled(240, 200) { x, _ -> x in 100.3..160.7 }
        val v = StandaloneAruco.viewFrom(corners, mask, arm, widths)!!
        assertEquals(100.3, v.edgeLeft.x, 0.25) // pixel-sampled mask: same 0.13 px spread as WidthEstimator
        assertEquals(160.7, v.edgeRight.x, 0.25)
        assertEquals(100.0, v.edgeLeft.y, 1e-9)
        assertEquals(arm.shoulder, v.shoulder)
        assertEquals(arm.elbow, v.elbow)
        assertEquals(corners, v.corners)
    }

    @Test
    fun `no view when the mask has no border at M or the marker is incomplete`() {
        val empty = FloatMask.supersampled(240, 200) { _, _ -> false }
        assertNull(StandaloneAruco.viewFrom(corners, empty, arm, widths))
        val full = FloatMask.supersampled(240, 200) { _, _ -> true }  // border = image border, not the arm
        assertNull(StandaloneAruco.viewFrom(corners, full, arm, widths))
        val band = FloatMask.supersampled(240, 200) { x, _ -> x in 100.3..160.7 }
        assertNull(StandaloneAruco.viewFrom(corners.take(3), band, arm, widths))
    }
}
