package mr.supnum.muacscan.core.image

import kotlin.math.max
import kotlin.math.min

/** Integer rectangle [left, right) × [top, bottom), clipped to the image by [clip]. */
data class Roi(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val isEmpty: Boolean get() = right <= left || bottom <= top
    fun clip(width: Int, height: Int) = Roi(max(0, left), max(0, top), min(width, right), min(height, bottom))
}

/**
 * Blur and brightness checks of §5.6 (T3.7), in pure Kotlin on the luminance plane.
 * The Laplacian uses the 3×3 kernel [0 1 0; 1 −4 1; 0 1 0], i.e. OpenCV `Laplacian(ksize = 1)`,
 * so the threshold `minBlurVariance` keeps the meaning it has with OpenCV (cross-checked in tests).
 */
object ImageQuality {
    /** Variance of the Laplacian over the ROI (interior pixels only). Null if the ROI is too small. */
    fun laplacianVariance(gray: FloatArray, width: Int, height: Int, roi: Roi): Double? {
        val r = roi.clip(width, height)
        val x0 = max(r.left, 1); val x1 = min(r.right, width - 1)
        val y0 = max(r.top, 1); val y1 = min(r.bottom, height - 1)
        if (x1 <= x0 || y1 <= y0) return null
        var sum = 0.0
        var sum2 = 0.0
        var n = 0
        for (y in y0 until y1) {
            val row = y * width
            for (x in x0 until x1) {
                val i = row + x
                val l = (gray[i - 1] + gray[i + 1] + gray[i - width] + gray[i + width] - 4 * gray[i]).toDouble()
                sum += l
                sum2 += l * l
                n++
            }
        }
        val mean = sum / n
        return sum2 / n - mean * mean
    }

    /** Mean luminance over the ROI, or null if empty. */
    fun meanBrightness(gray: FloatArray, width: Int, height: Int, roi: Roi): Double? {
        val r = roi.clip(width, height)
        if (r.isEmpty) return null
        var sum = 0.0
        for (y in r.top until r.bottom) for (x in r.left until r.right) sum += gray[y * width + x]
        return sum / ((r.right - r.left) * (r.bottom - r.top))
    }
}
