package mr.supnum.muacscan.core.util

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object Stats {
    fun median(values: List<Double>): Double {
        require(values.isNotEmpty()) { "median of empty list" }
        val s = values.sorted()
        val m = s.size / 2
        return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2.0
    }

    fun mean(values: List<Double>): Double {
        require(values.isNotEmpty()) { "mean of empty list" }
        return values.sum() / values.size
    }

    /** Sample standard deviation (n − 1). Returns 0 for fewer than 2 values. */
    fun stdDev(values: List<Double>): Double {
        if (values.size < 2) return 0.0
        val m = mean(values)
        return sqrt(values.sumOf { (it - m) * (it - m) } / (values.size - 1))
    }

    /** Median absolute deviation scaled to be consistent with σ for normal data. */
    fun robustSigma(values: List<Double>): Double {
        if (values.size < 2) return 0.0
        val m = median(values)
        return 1.4826 * median(values.map { abs(it - m) })
    }
}

object Angles {
    const val TWO_PI = 2 * PI

    fun toRad(deg: Double) = deg * PI / 180.0
    fun toDeg(rad: Double) = rad * 180.0 / PI

    /** Wrap to (−π, π]. */
    fun wrap(rad: Double): Double {
        var a = rad % TWO_PI
        if (a <= -PI) a += TWO_PI
        if (a > PI) a -= TWO_PI
        return a
    }

    fun circularMean(angles: List<Double>): Double =
        atan2(angles.sumOf { sin(it) }, angles.sumOf { cos(it) })

    /**
     * Angular span covered by a set of directions (radians), assuming they lie within a half-turn
     * of their circular mean — always the case for a hand-held arc of ≤ 180°.
     */
    fun coverage(angles: List<Double>): Double {
        if (angles.size < 2) return 0.0
        val c = circularMean(angles)
        val rel = angles.map { wrap(it - c) }
        return rel.max() - rel.min()
    }
}
