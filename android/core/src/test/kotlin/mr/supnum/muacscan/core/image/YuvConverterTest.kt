package mr.supnum.muacscan.core.image

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class YuvConverterTest {
    /** Builds planes for a w×h image with per-pixel Y and constant U/V, with padded strides. */
    private fun planes(w: Int, h: Int, y: (Int, Int) -> Int, u: Int, v: Int, semiPlanar: Boolean): Triple<YuvConverter.Plane, YuvConverter.Plane, YuvConverter.Plane> {
        val yStride = w + 3
        val yData = ByteArray(yStride * h) { 0 }
        for (j in 0 until h) for (i in 0 until w) yData[j * yStride + i] = y(i, j).toByte()
        val cw = (w + 1) / 2; val ch = (h + 1) / 2
        return if (semiPlanar) {
            // NV21-like interleaved VU with pixelStride 2 (common on Android).
            val stride = 2 * cw + 2
            val uv = ByteArray(stride * ch + 1)
            for (j in 0 until ch) for (i in 0 until cw) { uv[j * stride + 2 * i] = v.toByte(); uv[j * stride + 2 * i + 1] = u.toByte() }
            val vPlane = YuvConverter.Plane(uv, stride, 2)
            val uPlane = YuvConverter.Plane(uv.copyOfRange(1, uv.size), stride, 2)
            Triple(YuvConverter.Plane(yData, yStride, 1), uPlane, vPlane)
        } else {
            Triple(YuvConverter.Plane(yData, yStride, 1), YuvConverter.Plane(ByteArray(cw * ch) { u.toByte() }, cw, 1), YuvConverter.Plane(ByteArray(cw * ch) { v.toByte() }, cw, 1))
        }
    }

    private fun rgb(p: Int) = Triple((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF)

    @Test
    fun `grey and primary colours`() {
        for (semi in listOf(false, true)) {
            val (y, u, v) = planes(4, 2, { _, _ -> 128 }, 128, 128, semi)
            val img = YuvConverter.toArgb(y, u, v, 4, 2)
            assertEquals(Triple(128, 128, 128), rgb(img.argb[0]))
            // Pure red in full-range BT.601: Y=76, U=85, V=255.
            val (y2, u2, v2) = planes(2, 2, { _, _ -> 76 }, 85, 255, semi)
            val (r, g, b) = rgb(YuvConverter.toArgb(y2, u2, v2, 2, 2).argb[0])
            assertTrue(r >= 252 && g <= 2 && b <= 2, "red = ($r, $g, $b)")
        }
    }

    @Test
    fun `rotations move pixels as expected`() {
        // 3×2 image, Y = 10 * index; U = V = 128 (grey levels).
        val (y, u, v) = planes(3, 2, { i, j -> 10 * (j * 3 + i) + 10 }, 128, 128, false)
        fun lum(img: Image) = img.argb.map { (it shr 16) and 0xFF }
        assertEquals(listOf(10, 20, 30, 40, 50, 60), lum(YuvConverter.toArgb(y, u, v, 3, 2, 0)))
        val r90 = YuvConverter.toArgb(y, u, v, 3, 2, 90)
        assertEquals(2, r90.width); assertEquals(3, r90.height)
        assertEquals(listOf(40, 10, 50, 20, 60, 30), lum(r90))
        assertEquals(listOf(60, 50, 40, 30, 20, 10), lum(YuvConverter.toArgb(y, u, v, 3, 2, 180)))
        assertEquals(listOf(30, 60, 20, 50, 10, 40), lum(YuvConverter.toArgb(y, u, v, 3, 2, 270)))
        assertThrows(IllegalArgumentException::class.java) { YuvConverter.toArgb(y, u, v, 3, 2, 45) }
    }

    @Test
    fun `downsampling and inverse mapping`() {
        val (y, u, v) = planes(8, 6, { i, j -> i + 10 * j }, 128, 128, false)
        val img = YuvConverter.toArgb(y, u, v, 8, 6, 90, step = 2)
        assertEquals(3, img.width); assertEquals(4, img.height)
        // Centre of every output pixel maps back to the source pixel it was sampled from (+ half step).
        for (rot in listOf(0, 90, 180, 270)) {
            val o = YuvConverter.toArgb(y, u, v, 8, 6, rot, step = 2)
            for (oy in 0 until o.height) for (ox in 0 until o.width) {
                val (sx, sy) = YuvConverter.outputToSource(ox + 0.5, oy + 0.5, 8, 6, rot, 2)
                val px = (sx / 2).toInt() * 2; val py = (sy / 2).toInt() * 2
                assertEquals(px + 10 * py, (o.argb[oy * o.width + ox] shr 16) and 0xFF, "rot $rot ($ox,$oy)")
            }
        }
    }

    @Test
    fun `luminance`() {
        val img = Image(2, 1, intArrayOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt()))
        assertArrayEquals(floatArrayOf(255f, 0f), img.luminance(), 0.01f)
    }
}
