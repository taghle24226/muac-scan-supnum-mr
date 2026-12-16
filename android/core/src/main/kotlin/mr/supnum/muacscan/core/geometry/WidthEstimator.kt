package mr.supnum.muacscan.core.geometry

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.util.Stats
import kotlin.math.hypot

data class WidthMeasurement(
    /** Median width over valid scan lines, in pixels. */
    val widthPx: Double,
    /** Width of every scan line (null when the line did not cross the mask properly). */
    val lineWidthsPx: List<Double?>,
) {
    val validLines: Int get() = lineWidthsPx.count { it != null }
}

/**
 * Measures the arm width in the mask along the normal n at M (§5.3):
 * [MeasurementConfig.Geometry.scanLineCount] parallel lines spread along u, sub-pixel edges
 * found by bisection on the bilinearly interpolated mask, median of the valid lines.
 */
class WidthEstimator(private val config: MeasurementConfig.Geometry) {

    /**
     * @param halfSpreadPx scan lines are placed at offsets in [−halfSpreadPx, +halfSpreadPx] along u.
     *   The caller converts [MeasurementConfig.Geometry.scanHalfSpreadMm] to pixels with the current scale.
     * @return null if fewer than [MeasurementConfig.Geometry.minValidScanLines] lines are valid.
     */
    fun measure(mask: FloatMask, mid: Point2, axis: Point2, normal: Point2, halfSpreadPx: Double): WidthMeasurement? {
        val u = axis.normalized()
        val n = normal.normalized()
        val count = config.scanLineCount
        val offsets = if (count == 1) listOf(0.0) else List(count) { i -> -halfSpreadPx + 2 * halfSpreadPx * i / (count - 1) }
        val maxDist = hypot(mask.width.toDouble(), mask.height.toDouble())
        val widths = offsets.map { t -> lineWidth(mask, mid + u * t, n, maxDist) }
        val valid = widths.filterNotNull()
        if (valid.size < config.minValidScanLines) return null
        return WidthMeasurement(Stats.median(valid), widths)
    }

    /** Width of the mask along the line c + s·n, or null if c is outside or an edge is not found. */
    internal fun lineWidth(mask: FloatMask, c: Point2, n: Point2, maxDist: Double): Double? {
        val thr = config.edgeThreshold
        if (mask.sample(c.x, c.y) < thr) return null
        val plus = findEdge(mask, c, n, maxDist, thr) ?: return null
        val minus = findEdge(mask, c, n * -1.0, maxDist, thr) ?: return null
        fun inside(p: Point2) = p.x in 2.0..(mask.width - 2.0) && p.y in 2.0..(mask.height - 2.0)
        if (!inside(c + n * plus) || !inside(c - n * minus)) return null
        return plus + minus
    }

    /**
     * The two silhouette points of the mask on the line through [c] along [normal] (c − n·s₋, c + n·s₊), with the same
     * edge search as [measure]; null if c is outside the mask or an edge is not found. Used by the experimental
     * standalone ArUco mode (tangent points of the arm at M).
     */
    fun edgesAlongNormal(mask: FloatMask, c: Point2, normal: Point2): Pair<Point2, Point2>? {
        val n = normal.normalized()
        val thr = config.edgeThreshold
        val maxDist = hypot(mask.width.toDouble(), mask.height.toDouble())
        if (mask.sample(c.x, c.y) < thr) return null
        val plus = findEdge(mask, c, n, maxDist, thr) ?: return null
        val minus = findEdge(mask, c, n * -1.0, maxDist, thr) ?: return null
        val a = c - n * minus
        val b = c + n * plus
        fun inside(p: Point2) = p.x in 2.0..(mask.width - 2.0) && p.y in 2.0..(mask.height - 2.0)
        if (!inside(a) || !inside(b)) return null
        return a to b
    }

    private fun findEdge(mask: FloatMask, c: Point2, dir: Point2, maxDist: Double, thr: Double): Double? {
        val step = config.marchStepPx
        var sIn = 0.0
        var s = step
        while (s <= maxDist) {
            val p = c + dir * s
            if (mask.sample(p.x, p.y) < thr) {
                return bisect(mask, c, dir, sIn, s, thr)
            }
            sIn = s
            s += step
        }
        return null
    }

    private fun bisect(mask: FloatMask, c: Point2, dir: Point2, inside: Double, outside: Double, thr: Double): Double {
        var lo = inside
        var hi = outside
        while (hi - lo > config.edgeTolerancePx) {
            val mid = (lo + hi) / 2
            val p = c + dir * mid
            if (mask.sample(p.x, p.y) >= thr) lo = mid else hi = mid
        }
        return (lo + hi) / 2
    }
}
