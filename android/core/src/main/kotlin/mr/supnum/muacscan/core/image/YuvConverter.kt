package mr.supnum.muacscan.core.image

/**
 * YUV_420_888 → ARGB_8888 with rotation and optional integer downsampling (T3.3).
 * Pure Kotlin so it is unit-tested; the app copies the three `Image.Plane` buffers into arrays.
 * Full-range BT.601 (JFIF), the colour space of Android camera YUV_420_888 frames.
 */
object YuvConverter {
    class Plane(val data: ByteArray, val rowStride: Int, val pixelStride: Int)

    /**
     * @param rotationDegrees clockwise rotation to apply (0, 90, 180, 270) so the output is upright.
     * @param step keep one pixel out of `step` in each direction (1 = full resolution).
     * @return ARGB pixels and the output width/height (swapped for 90/270).
     */
    fun toArgb(y: Plane, u: Plane, v: Plane, width: Int, height: Int, rotationDegrees: Int = 0, step: Int = 1): Image {
        require(rotationDegrees in setOf(0, 90, 180, 270)) { "rotation must be a multiple of 90" }
        require(step >= 1) { "step >= 1" }
        val sw = (width + step - 1) / step
        val sh = (height + step - 1) / step
        val (ow, oh) = if (rotationDegrees % 180 == 0) sw to sh else sh to sw
        val out = IntArray(ow * oh)
        for (sy in 0 until sh) {
            val py = sy * step
            val yRow = py * y.rowStride
            val uvRowU = (py shr 1) * u.rowStride
            val uvRowV = (py shr 1) * v.rowStride
            for (sx in 0 until sw) {
                val px = sx * step
                val yy = y.data[yRow + px * y.pixelStride].toInt() and 0xFF
                val uu = (u.data[uvRowU + (px shr 1) * u.pixelStride].toInt() and 0xFF) - 128
                val vv = (v.data[uvRowV + (px shr 1) * v.pixelStride].toInt() and 0xFF) - 128
                val r = clamp(yy + 1.402f * vv)
                val g = clamp(yy - 0.344136f * uu - 0.714136f * vv)
                val b = clamp(yy + 1.772f * uu)
                val (ox, oy) = when (rotationDegrees) {
                    0 -> sx to sy
                    90 -> (sh - 1 - sy) to sx
                    180 -> (sw - 1 - sx) to (sh - 1 - sy)
                    else -> sy to (sw - 1 - sx)
                }
                out[oy * ow + ox] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Image(ow, oh, out)
    }

    /**
     * Maps a pixel of the original (unrotated, full-resolution) image to the rotated/downsampled
     * output, so landmarks found on the output can be mapped back with [outputToSource].
     */
    fun outputToSource(x: Double, y: Double, width: Int, height: Int, rotationDegrees: Int, step: Int): Pair<Double, Double> {
        val sw = ((width + step - 1) / step).toDouble()
        val sh = ((height + step - 1) / step).toDouble()
        val (sx, sy) = when (rotationDegrees) {
            0 -> x to y
            90 -> y to (sh - x)
            180 -> (sw - x) to (sh - y)
            else -> (sw - y) to x
        }
        return sx * step to sy * step
    }

    private fun clamp(v: Float): Int = when {
        v < 0f -> 0
        v > 255f -> 255
        else -> (v + 0.5f).toInt()
    }
}

/** ARGB_8888 image, row-major. */
class Image(val width: Int, val height: Int, val argb: IntArray) {
    init {
        require(argb.size == width * height) { "size mismatch" }
    }

    /** Luma (BT.601) of every pixel, 0..255. */
    fun luminance(): FloatArray = FloatArray(argb.size) { i ->
        val p = argb[i]
        0.299f * ((p shr 16) and 0xFF) + 0.587f * ((p shr 8) and 0xFF) + 0.114f * (p and 0xFF)
    }
}
