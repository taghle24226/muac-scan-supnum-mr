package mr.supnum.muacscan.core.segmentation

import mr.supnum.muacscan.core.geometry.FloatMask
import mr.supnum.muacscan.core.model.Point2
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Mask clean-up of §5.2 in pure Kotlin: morphological opening then closing with an elliptic
 * kernel, then the 8-connected component containing M (else the largest one).
 * Matches OpenCV `getStructuringElement(MORPH_ELLIPSE)` + `morphologyEx` with default borders
 * (pixels outside the image are ignored) — cross-checked against OpenCV in MaskOpsTest.
 */
object MaskOps {
    /** OpenCV's elliptic structuring element as (dx, dy) offsets from the anchor. */
    fun ellipseKernel(size: Int): List<Pair<Int, Int>> {
        require(size >= 1) { "kernel size >= 1" }
        val r = size / 2
        val c = size / 2
        val offsets = ArrayList<Pair<Int, Int>>()
        val invR2 = if (r > 0) 1.0 / (r * r) else 0.0
        for (i in 0 until size) {
            val dy = i - r
            val dx = if (r > 0) Math.round(c * sqrt((r * r - dy * dy) * invR2)).toInt() else 0
            val j1 = maxOf(c - dx, 0)
            val j2 = minOf(c + dx + 1, size)
            for (j in j1 until j2) offsets += (j - c) to dy
        }
        return offsets
    }

    fun erode(m: BooleanArray, w: Int, h: Int, k: List<Pair<Int, Int>>): BooleanArray = morph(m, w, h, k, erode = true)
    fun dilate(m: BooleanArray, w: Int, h: Int, k: List<Pair<Int, Int>>): BooleanArray = morph(m, w, h, k, erode = false)

    private fun morph(m: BooleanArray, w: Int, h: Int, k: List<Pair<Int, Int>>, erode: Boolean): BooleanArray {
        val out = BooleanArray(m.size)
        for (y in 0 until h) for (x in 0 until w) {
            var v = erode
            for ((dx, dy) in k) {
                val xx = x + dx; val yy = y + dy
                if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue
                val p = m[yy * w + xx]
                if (erode && !p) { v = false; break }
                if (!erode && p) { v = true; break }
            }
            out[y * w + x] = v
        }
        return out
    }

    fun open(m: BooleanArray, w: Int, h: Int, size: Int): BooleanArray {
        val k = ellipseKernel(size)
        return dilate(erode(m, w, h, k), w, h, k)
    }

    fun close(m: BooleanArray, w: Int, h: Int, size: Int): BooleanArray {
        val k = ellipseKernel(size)
        return erode(dilate(m, w, h, k), w, h, k)
    }

    /** Keeps the 8-connected component containing [point]; if the point is background, the largest. */
    fun componentContaining(m: BooleanArray, w: Int, h: Int, point: Point2): BooleanArray {
        val labels = IntArray(m.size)
        val sizes = ArrayList<Int>()
        sizes += 0
        val stack = IntArray(m.size)
        for (start in m.indices) {
            if (!m[start] || labels[start] != 0) continue
            val label = sizes.size
            var top = 0
            stack[top++] = start
            labels[start] = label
            var count = 0
            while (top > 0) {
                val i = stack[--top]
                count++
                val x = i % w; val y = i / w
                for (dy in -1..1) for (dx in -1..1) {
                    val xx = x + dx; val yy = y + dy
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue
                    val j = yy * w + xx
                    if (m[j] && labels[j] == 0) { labels[j] = label; stack[top++] = j }
                }
            }
            sizes += count
        }
        if (sizes.size == 1) return m.copyOf()
        val px = point.x.toInt(); val py = point.y.toInt()
        var keep = if (px in 0 until w && py in 0 until h) labels[py * w + px] else 0
        if (keep == 0) keep = (1 until sizes.size).maxBy { sizes[it] }
        return BooleanArray(m.size) { labels[it] == keep }
    }

    /** Full §5.2 clean-up. */
    fun clean(m: BooleanArray, w: Int, h: Int, mid: Point2, kernelSize: Int): BooleanArray =
        componentContaining(close(open(m, w, h, kernelSize), w, h, kernelSize), w, h, mid)

    fun toFloatMask(m: BooleanArray, w: Int, h: Int): FloatMask =
        FloatMask(w, h, FloatArray(m.size) { if (m[it]) 1f else 0f })

    /**
     * Preserves sigmoid probabilities along the cleaned contour and its one-pixel outer ring.
     * The interior floor keeps closed pinholes from stopping the width scan.
     */
    fun softMaskFromLogits(
        logits: FloatArray, cleanMask: BooleanArray, width: Int, height: Int,
        logitThreshold: Double = 0.0, edgeThreshold: Double = 0.5,
    ): FloatMask {
        require(logits.size == width * height && cleanMask.size == width * height)
        val support = dilate(cleanMask, width, height, ellipseKernel(3))
        val minInside = (edgeThreshold + 1e-3).toFloat()
        return FloatMask(width, height, FloatArray(logits.size) { i ->
            if (!support[i]) return@FloatArray 0f
            val z = (logits[i].toDouble() - logitThreshold).coerceIn(-30.0, 30.0)
            val p = (1.0 / (1.0 + exp(-z))).toFloat()
            if (cleanMask[i]) maxOf(p, minInside) else p
        })
    }
}
