package mr.supnum.muacscan.core.correction

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.fit.EllipseFit
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.PerimeterModel
import mr.supnum.muacscan.core.util.Stats
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** Linear correction MUAC = α × P + β learnt in 04_calibration.ipynb (§5.7). */
class Calibration(private val config: MeasurementConfig.Calibration) {
    fun apply(perimeterMm: Double): Double = config.alpha * perimeterMm + config.betaMm
    val alpha: Double get() = config.alpha
}

/**
 * Standard deviation of the corrected MUAC (§5.7), combining in quadrature:
 * - the fit term (perimeter σ propagated from the ellipse / circle fit);
 * - the depth dispersion term: relative robust spread of Z across keyframes, scaled to P and
 *   divided by √n (keyframes are averaged by the fit);
 * - the angular coverage term: linear penalty when coverage < target;
 * - a model penalty for the circular fallback, for card mode, and when the scale came from
 *   ARCore's smoothed depth instead of the confident raw depth.
 * The total is multiplied by |α| because the correction scales errors.
 */
class UncertaintyEstimator(private val config: MeasurementConfig) {
    fun estimate(fit: EllipseFit, depthsMm: List<Double>, mode: MeasurementMode, alpha: Double, denseDepth: Boolean = false): Double {
        val u = config.uncertainty
        val fitTerm = fit.perimeterSigmaMm
        val depthTerm = if (depthsMm.size >= 2) {
            val z = Stats.median(depthsMm)
            fit.perimeterMm * Stats.robustSigma(depthsMm) / z / sqrt(depthsMm.size.toDouble())
        } else 0.0
        val target = config.capture.targetCoverageDeg
        val coverageTerm = u.coveragePenaltyMm * max(0.0, (target - fit.coverageDeg) / target)
        val modelTerm = if (fit.model == PerimeterModel.CIRCLE) u.circularModelPenaltyMm else 0.0
        val cardTerm = if (mode == MeasurementMode.CARD) u.cardModePenaltyMm else 0.0
        val denseTerm = if (denseDepth) u.denseDepthPenaltyMm else 0.0
        val total = sqrt(
            fitTerm * fitTerm + depthTerm * depthTerm + coverageTerm * coverageTerm +
                modelTerm * modelTerm + cardTerm * cardTerm + denseTerm * denseTerm,
        )
        return abs(alpha) * total
    }
}
