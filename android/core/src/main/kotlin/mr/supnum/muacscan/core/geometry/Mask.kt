package mr.supnum.muacscan.core.geometry

import kotlin.math.floor

/**
 * Soft or binary mask, row-major, values in [0, 1]. Pixel (i, j) covers [i, i+1) × [j, j+1)
 * and its value is located at its centre (i + 0.5, j + 0.5). Outside the image the mask is 0.
 */
class FloatMask(val width: Int, val height: Int, val data: FloatArray) {
    init {
        require(width > 0 && height > 0) { "empty mask" }
        require(data.size == width * height) { "data size ${data.size} != $width×$height" }
    }

    operator fun get(x: Int, y: Int): Float =
        if (x !in 0 until width || y !in 0 until height) 0f else data[y * width + x]

    /** Bilinear interpolation between pixel centres. */
    fun sample(x: Double, y: Double): Double {
        val gx = x - 0.5
        val gy = y - 0.5
        val x0 = floor(gx).toInt()
        val y0 = floor(gy).toInt()
        val tx = gx - x0
        val ty = gy - y0
        val v00 = get(x0, y0)
        val v10 = get(x0 + 1, y0)
        val v01 = get(x0, y0 + 1)
        val v11 = get(x0 + 1, y0 + 1)
        return (v00 * (1 - tx) + v10 * tx) * (1 - ty) + (v01 * (1 - tx) + v11 * tx) * ty
    }

    companion object {
        fun fromBooleans(width: Int, height: Int, inside: (Int, Int) -> Boolean): FloatMask {
            val d = FloatArray(width * height)
            for (y in 0 until height) for (x in 0 until width) if (inside(x, y)) d[y * width + x] = 1f
            return FloatMask(width, height, d)
        }

        /** Anti-aliased mask: each pixel holds the fraction of `ss × ss` sub-samples inside. */
        fun supersampled(width: Int, height: Int, ss: Int = 8, inside: (Double, Double) -> Boolean): FloatMask {
            val d = FloatArray(width * height)
            val inv = 1.0 / ss
            for (y in 0 until height) for (x in 0 until width) {
                var c = 0
                for (j in 0 until ss) for (i in 0 until ss) {
                    if (inside(x + (i + 0.5) * inv, y + (j + 0.5) * inv)) c++
                }
                d[y * width + x] = c.toFloat() / (ss * ss)
            }
            return FloatMask(width, height, d)
        }
    }
}
