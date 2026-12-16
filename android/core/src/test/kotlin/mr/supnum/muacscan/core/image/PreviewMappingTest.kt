package mr.supnum.muacscan.core.image

import mr.supnum.muacscan.core.model.Point2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PreviewMappingTest {
    @Test
    fun uprightIsTheInverseOfOutputToSource() {
        val (w, h) = 1440 to 1080
        for (rot in listOf(0, 90, 180, 270)) for (p in listOf(Point2(10.0, 20.0), Point2(700.5, 333.25), Point2(1439.0, 1079.0))) {
            val up = PreviewMapping.sourceToUpright(p, w, h, rot)
            val (sx, sy) = YuvConverter.outputToSource(up.x, up.y, w, h, rot, 1)
            assertEquals(p.x, sx, 1e-9, "rot $rot")
            assertEquals(p.y, sy, 1e-9, "rot $rot")
        }
    }

    @Test
    fun fillCropsCentred() {
        // 1080×1440 upright image on a 1080×2340 screen: height-limited, width cropped symmetrically.
        val s = PreviewMapping.fillScale(1080, 1440, 1080, 2340)
        assertEquals(2340.0 / 1440, s, 1e-12)
        val centre = PreviewMapping.uprightToView(Point2(540.0, 720.0), 1080, 1440, 1080, 2340)
        assertEquals(540.0, centre.x, 1e-9); assertEquals(1170.0, centre.y, 1e-9)
        val top = PreviewMapping.uprightToView(Point2(540.0, 0.0), 1080, 1440, 1080, 2340)
        assertEquals(0.0, top.y, 1e-9)
    }
}
