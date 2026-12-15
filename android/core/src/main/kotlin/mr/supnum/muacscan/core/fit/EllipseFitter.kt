package mr.supnum.muacscan.core.fit

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.PerimeterModel
import mr.supnum.muacscan.core.util.Angles
import mr.supnum.muacscan.core.util.Stats
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** One observation: width (mm) measured under view angle θ (rad). */
data class WidthObservation(val thetaRad: Double, val widthMm: Double)

data class EllipseFit(
    val model: PerimeterModel,
    /** Semi-major axis (mm). For the circle model, a = b = r. */
    val a: Double,
    val b: Double,
    /** Orientation φ (rad) in [0, π). */
    val phi: Double,
    val perimeterMm: Double,
    /** RMS of width residuals (mm). */
    val rmsResidualMm: Double,
    /** Standard deviation of the perimeter propagated from the fit covariance (mm). */
    val perimeterSigmaMm: Double,
    val coverageDeg: Double,
    val iterations: Int,
    val boundActive: Boolean = false,
    val effectiveFrames: Int = 0,
)

/**
 * Fits the elliptic cross-section (a, b, φ) to widths seen from several angles (§5.5):
 * width(θ) = 2·sqrt(a²cos²(θ−φ) + b²sin²(θ−φ)), with min ≤ b ≤ a ≤ max.
 * Levenberg–Marquardt with box constraints applied by projection, several starting φ.
 * Falls back to a circle (P = π·median(w)) when coverage or frame count is insufficient.
 */
class EllipseFitter(
    private val fit: MeasurementConfig.Fit,
    private val capture: MeasurementConfig.Capture,
    private val uncertainty: MeasurementConfig.Uncertainty,
) {

    fun fit(observations: List<WidthObservation>): EllipseFit {
        require(observations.isNotEmpty()) { "no observations" }
        val coverageDeg = Angles.toDeg(Angles.coverage(observations.map { it.thetaRad }))
        if (observations.size < fit.minFramesForEllipse || coverageDeg < capture.minCoverageDeg) {
            return circle(observations, coverageDeg)
        }
        val maxW = observations.maxBy { it.widthMm }
        val minW = observations.minBy { it.widthMm }
        val a0 = clamp(maxW.widthMm / 2)
        val b0 = clamp(minOf(minW.widthMm / 2, a0))
        val starts = listOf(maxW.thetaRad, minW.thetaRad + PI / 2) + List(4) { it * PI / 4 }
        var best: Solution? = null
        for (phi0 in starts) {
            val s = levenbergMarquardt(observations, doubleArrayOf(a0, b0, phi0))
            if (best == null || s.sse < best.sse) best = s
        }
        var s = best!!
        var weights = huberWeights(observations, s.params)
        var iterations = s.iterations
        for (step in 0 until 8) {
            if (weights.all { it == 1.0 }) break
            val previous = s.params
            s = levenbergMarquardt(observations, previous, weights)
            iterations += s.iterations
            weights = huberWeights(observations, s.params)
            val stepSquared = previous.indices.sumOf { i ->
                val d = s.params[i] - previous[i]
                d * d
            }
            if (stepSquared < 1e-18) break
        }
        val (a, b, phi) = s.params
        val weightedSse = sse(observations, s.params, weights)
        val rms = sqrt(weightedSse / weights.sum())
        val perimeter = Perimeter.ramanujan(a, b)
        val boundActive = listOf(a, b).any { axis ->
            abs(axis - fit.minSemiAxisMm) <= 1e-3 || abs(axis - fit.maxSemiAxisMm) <= 1e-3
        }
        // A view with less than half weight cannot establish the endpoints of a sweep.
        val supportedAngles = observations.indices.filter { weights[it] >= 0.5 }.map { observations[it].thetaRad }
        val effectiveCoverage = Angles.toDeg(Angles.coverage(supportedAngles))
        val sigma = perimeterSigma(observations, s.params, weightedSse, weights) * coverageInflation(effectiveCoverage) +
            if (boundActive) uncertainty.circularModelPenaltyMm else 0.0
        return EllipseFit(PerimeterModel.ELLIPSE, a, b, normalizePhi(phi), perimeter, rms, sigma, effectiveCoverage,
            iterations, boundActive, supportedAngles.size)
    }

    private fun coverageInflation(coverage: Double): Double =
        max(1.0, capture.targetCoverageDeg / max(capture.minCoverageDeg, coverage).coerceAtLeast(1e-9))

    private fun circle(observations: List<WidthObservation>, coverageDeg: Double): EllipseFit {
        val widths = observations.map { it.widthMm }
        val d = Stats.median(widths)
        val rms = sqrt(widths.sumOf { (it - d) * (it - d) } / widths.size)
        // Median of n samples has σ ≈ 1.2533·σ/√n; floor σ with the configured noise floor.
        val wSigma = max(Stats.stdDev(widths), uncertainty.minWidthNoiseMm)
        val pSigma = PI * 1.2533 * wSigma / sqrt(widths.size.toDouble())
        return EllipseFit(PerimeterModel.CIRCLE, d / 2, d / 2, 0.0, Perimeter.circle(d), rms,
            pSigma * coverageInflation(coverageDeg), coverageDeg, 0, effectiveFrames = widths.size)
    }

    private class Solution(val params: DoubleArray, val sse: Double, val iterations: Int)

    private fun model(theta: Double, p: DoubleArray): Double {
        val c = cos(theta - p[2])
        val s = sin(theta - p[2])
        return 2 * sqrt(p[0] * p[0] * c * c + p[1] * p[1] * s * s)
    }

    private fun huberWeights(obs: List<WidthObservation>, p: DoubleArray): DoubleArray {
        val errors = obs.map { abs(it.widthMm - model(it.thetaRad, p)) }
        val delta = 1.345 * max(1.4826 * Stats.median(errors), uncertainty.minWidthNoiseMm)
        return DoubleArray(obs.size) { i -> if (errors[i] <= delta) 1.0 else delta / errors[i] }
    }

    private fun sse(obs: List<WidthObservation>, p: DoubleArray, weights: DoubleArray): Double =
        obs.indices.sumOf { i ->
            val r = model(obs[i].thetaRad, p) - obs[i].widthMm
            weights[i] * r * r
        }

    /** Row of the Jacobian d width / d(a, b, φ). */
    private fun jacobianRow(theta: Double, p: DoubleArray): DoubleArray {
        val (a, b, phi) = p
        val c = cos(theta - phi)
        val s = sin(theta - phi)
        val q = sqrt(a * a * c * c + b * b * s * s).coerceAtLeast(1e-12)
        return doubleArrayOf(2 * a * c * c / q, 2 * b * s * s / q, 2 * c * s * (a * a - b * b) / q)
    }

    private fun levenbergMarquardt(
        obs: List<WidthObservation>, start: DoubleArray, weights: DoubleArray = DoubleArray(obs.size) { 1.0 },
    ): Solution {
        var p = project(start)
        var cost = sse(obs, p, weights)
        var lambda = fit.initialLambda
        var iter = 0
        while (iter < fit.maxIterations) {
            iter++
            val jtj = Array(3) { DoubleArray(3) }
            val jtr = DoubleArray(3)
            for ((i, o) in obs.withIndex()) {
                val j = jacobianRow(o.thetaRad, p)
                val r = o.widthMm - model(o.thetaRad, p)
                for (k in 0 until 3) {
                    jtr[k] += weights[i] * j[k] * r
                    for (l in 0 until 3) jtj[k][l] += weights[i] * j[k] * j[l]
                }
            }
            var improved = false
            while (lambda < 1e12) {
                val m = Array(3) { k -> DoubleArray(3) { l -> jtj[k][l] + if (k == l) lambda * (jtj[k][k] + 1e-9) else 0.0 } }
                val delta = Linear.solve3(m, jtr)
                if (delta == null) { lambda *= 10; continue }
                val cand = project(doubleArrayOf(p[0] + delta[0], p[1] + delta[1], p[2] + delta[2]))
                val c = sse(obs, cand, weights)
                if (c < cost) {
                    val rel = (cost - c) / max(cost, 1e-300)
                    p = cand
                    cost = c
                    lambda = max(lambda / 10, 1e-12)
                    improved = true
                    if (rel < fit.convergenceTolerance) return Solution(p, cost, iter)
                    break
                }
                lambda *= 10
            }
            if (!improved) break
        }
        return Solution(p, cost, iter)
    }

    /** Enforces min ≤ b ≤ a ≤ max; swapping a and b is the same ellipse rotated by 90°. */
    private fun project(p: DoubleArray): DoubleArray {
        var a = abs(p[0])
        var b = abs(p[1])
        var phi = p[2]
        if (b > a) {
            val t = a; a = b; b = t
            phi += PI / 2
        }
        return doubleArrayOf(clamp(a), clamp(b), phi)
    }

    private fun clamp(v: Double) = v.coerceIn(fit.minSemiAxisMm, fit.maxSemiAxisMm)

    private fun normalizePhi(phi: Double): Double {
        var x = phi % PI
        if (x < 0) x += PI
        return x
    }

    /** σ_P from the weighted covariance σ²(JᵀWJ)⁻¹ and the gradient of Ramanujan's formula. */
    private fun perimeterSigma(obs: List<WidthObservation>, p: DoubleArray, sse: Double, weights: DoubleArray): Double {
        val n = obs.size
        val dof = max(n - 3, 1)
        val s2 = max(sse / dof, uncertainty.minWidthNoiseMm * uncertainty.minWidthNoiseMm)
        val jtj = Array(3) { DoubleArray(3) }
        for ((i, o) in obs.withIndex()) {
            val j = jacobianRow(o.thetaRad, p)
            for (k in 0 until 3) for (l in 0 until 3) jtj[k][l] += weights[i] * j[k] * j[l]
        }
        val h = 1e-6
        val g = doubleArrayOf(
            (Perimeter.ramanujan(p[0] + h, p[1]) - Perimeter.ramanujan(p[0] - h, p[1])) / (2 * h),
            (Perimeter.ramanujan(p[0], p[1] + h) - Perimeter.ramanujan(p[0], p[1] - h)) / (2 * h),
            0.0,
        )
        val x = Linear.solve3(jtj, g)
            // Singular (e.g. φ unidentifiable): fall back to the circle-like bound.
            ?: return PI * sqrt(s2) * 1.2533 / sqrt(n.toDouble()) * 2
        val variance = s2 * (g[0] * x[0] + g[1] * x[1] + g[2] * x[2])
        return sqrt(max(variance, 0.0))
    }
}

internal object Linear {
    /** Solves a 3×3 system by Gaussian elimination with partial pivoting; null if singular. */
    fun solve3(m: Array<DoubleArray>, rhs: DoubleArray): DoubleArray? {
        val a = Array(3) { i -> doubleArrayOf(m[i][0], m[i][1], m[i][2], rhs[i]) }
        val tolerance = 1e-12 * m.indices.maxOf { abs(m[it][it]) }
        for (col in 0 until 3) {
            var piv = col
            for (r in col + 1 until 3) if (abs(a[r][col]) > abs(a[piv][col])) piv = r
            if (abs(a[piv][col]) <= tolerance) return null
            val t = a[col]; a[col] = a[piv]; a[piv] = t
            for (r in 0 until 3) if (r != col) {
                val f = a[r][col] / a[col][col]
                for (c in col until 4) a[r][c] -= f * a[col][c]
            }
        }
        return DoubleArray(3) { a[it][3] / a[it][it] }
    }
}
