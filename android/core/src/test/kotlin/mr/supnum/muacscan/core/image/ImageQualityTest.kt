package mr.supnum.muacscan.core.image

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mr.supnum.muacscan.core.TestImages
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ImageQualityTest {
    private val ref = Json.parseToJsonElement(TestImages.resource("/cv_reference/reference.json").readText()).jsonObject
    private val img: Triple<Int, Int, IntArray> = TestImages.gray("/cv_reference/gray.png")
    private val gray: FloatArray = FloatArray(img.third.size) { img.third[it].toFloat() }

    @Test
    fun `laplacian variance matches OpenCV ksize 1`() {
        val (w, h) = img.first to img.second
        val all = ImageQuality.laplacianVariance(gray, w, h, Roi(0, 0, w, h))!!
        assertEquals(ref.getValue("laplacian_var_interior").jsonPrimitive.double, all, 1e-6)
        val roi = ImageQuality.laplacianVariance(gray, w, h, Roi(20, 10, 70, 50))!!
        assertEquals(ref.getValue("laplacian_var_roi_x20_70_y10_50").jsonPrimitive.double, roi, 1e-6)
    }

    @Test
    fun `mean brightness`() {
        val m = ImageQuality.meanBrightness(gray, img.first, img.second, Roi(20, 10, 70, 50))!!
        assertEquals(ref.getValue("mean_roi_x20_70_y10_50").jsonPrimitive.double, m, 1e-9)
    }

    @Test
    fun `flat image has zero variance, empty roi gives null`() {
        val flat = FloatArray(100) { 128f }
        assertEquals(0.0, ImageQuality.laplacianVariance(flat, 10, 10, Roi(0, 0, 10, 10))!!, 1e-12)
        assertNull(ImageQuality.laplacianVariance(flat, 10, 10, Roi(0, 0, 1, 10)))
        assertNull(ImageQuality.meanBrightness(flat, 10, 10, Roi(20, 20, 30, 30)))
        assertEquals(Roi(0, 0, 10, 5), Roi(-5, -1, 50, 5).clip(10, 10))
    }
}
