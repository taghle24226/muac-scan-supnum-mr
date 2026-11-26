package mr.supnum.muacscan.core.geometry

import mr.supnum.muacscan.core.Synthetic
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.Intrinsics
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.model.ScaleSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.sqrt

class ScaleConverterTest {
    private val converter = ScaleConverter(MeasurementConfig.Geometry())

    @ParameterizedTest(name = "diameter {0} mm at {1} mm, f={2}")
    @CsvSource(
        "35.0, 500.0, 1000.0",
        "40.0, 600.0, 1450.0",
        "51.0, 700.0, 1200.0",
        "30.0, 550.0, 500.0",
    )
    fun `perfect cylinder projection recovered within 0_5 mm`(diameter: Double, axisDistance: Double, focal: Double) {
        val view = Synthetic.ellipseView(diameter / 2, diameter / 2, 0.0, 0.0, axisDistance, focal)
        val w = converter.depthWidthMm(view.widthPx, view.zSurfaceMm, focal)
        assertTrue(abs(w - diameter) < 0.5, "got $w for $diameter")
        // The exact iteration is in fact much better than the requirement.
        assertEquals(diameter, w, 0.01)
    }

    @Test
    fun `plain pinhole with surface depth underestimates, axis correction fixes it`() {
        val d = 40.0; val dist = 600.0; val f = 1400.0
        val view = Synthetic.ellipseView(d / 2, d / 2, 0.0, 0.0, dist, f)
        val naive = converter.pinholeMm(view.widthPx, view.zSurfaceMm, f)
        assertTrue(d - naive > 1.0, "naive surface-depth estimate should be ~${d * d / 2 / dist} mm short")
        assertEquals(dist, converter.axisDepthMm(view.zSurfaceMm, d), 1e-9)
    }

    @Test
    fun `card scale`() {
        assertEquals(40.0, converter.cardWidthMm(200.0, 0.2), 1e-12)
        assertEquals(44.0, converter.cardWidthMm(200.0, 0.2, 1.1), 1e-12)
        assertEquals(40.0, converter.widthMm(200.0, ScaleSource.Card(0.2)), 1e-12)
        assertEquals(5.0, converter.pxPerMm(ScaleSource.Card(0.2)), 1e-12)
    }

    @Test
    fun `marker corners give mm per pixel`() {
        val corners = listOf(Point2(0.0, 0.0), Point2(100.0, 0.0), Point2(100.0, 100.0), Point2(0.0, 100.0))
        assertEquals(0.5, ScaleConverter.mmPerPxFromMarker(corners, 50.0), 1e-12)
        assertThrows(IllegalArgumentException::class.java) { ScaleConverter.mmPerPxFromMarker(corners.take(3), 50.0) }
    }

    @Test
    fun `focal along a direction`() {
        val intr = Intrinsics(1000.0, 1000.0, 320.0, 240.0, 640, 480)
        assertEquals(1000.0, ScaleConverter.focalAlong(Point2(0.3, 0.7), intr), 1e-9)
        val aniso = Intrinsics(1000.0, 1200.0, 320.0, 240.0, 640, 480)
        assertEquals(1000.0, ScaleConverter.focalAlong(Point2(1.0, 0.0), aniso), 1e-9)
        assertEquals(1200.0, ScaleConverter.focalAlong(Point2(0.0, 1.0), aniso), 1e-9)
        val diag = ScaleConverter.focalAlong(Point2(1.0, 1.0), aniso)
        assertEquals(1.0 / sqrt(0.5 / 1e6 + 0.5 / 1.44e6), diag, 1e-9)
    }

    @Test
    fun `depth scale source and px per mm`() {
        val s = ScaleSource.Depth(zSurfaceMm = 600.0, focalPx = 1200.0, reliablePixels = 100)
        assertEquals(2.0, converter.pxPerMm(s), 1e-12)
        assertTrue(converter.widthMm(80.0, s) > 40.0)
    }

    @Test
    fun `rejects invalid inputs`() {
        assertThrows(IllegalArgumentException::class.java) { converter.depthWidthMm(0.0, 600.0, 1000.0) }
    }
}
