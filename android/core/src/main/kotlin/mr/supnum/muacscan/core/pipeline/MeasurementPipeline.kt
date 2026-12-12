package mr.supnum.muacscan.core.pipeline

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.correction.Calibration
import mr.supnum.muacscan.core.correction.UncertaintyEstimator
import mr.supnum.muacscan.core.fit.EllipseFitter
import mr.supnum.muacscan.core.fit.WidthObservation
import mr.supnum.muacscan.core.geometry.ScaleConverter
import mr.supnum.muacscan.core.model.KeyFrame
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.MeasurementResult
import mr.supnum.muacscan.core.model.RejectionReason
import mr.supnum.muacscan.core.model.ScaleSource
import mr.supnum.muacscan.core.quality.QualityChecker

/**
 * KeyFrames → MeasurementResult (T2.10). Pure Kotlin, no Android dependency.
 * Steps: drop keyframes that failed quality or have too little depth → px→mm → ellipse/circle
 * fit → consistency check → correction α·P + β → uncertainty.
 */
class MeasurementPipeline(private val config: MeasurementConfig = MeasurementConfig.DEFAULT) {
    private val scale = ScaleConverter(config.geometry)
    private val fitter = EllipseFitter(config.fit, config.capture, config.uncertainty)
    private val checker = QualityChecker(config)
    private val calibration = Calibration(config.calibration)
    private val uncertainty = UncertaintyEstimator(config)

    fun run(keyframes: List<KeyFrame>, mode: MeasurementMode): MeasurementResult {
        val qualityOk = keyframes.filter { it.quality.allOk && it.widthPx > 0 }
        val usable = qualityOk.filter { kf ->
            when (val s = kf.scale) {
                is ScaleSource.Depth -> checker.depthOk(s.reliablePixels) && s.zSurfaceMm > 0 && s.focalPx > 0
                is ScaleSource.Card -> s.mmPerPx > 0
            }
        }
        if (usable.isEmpty() && qualityOk.isNotEmpty()) {
            return MeasurementResult.Rejected(RejectionReason.NOT_ENOUGH_DEPTH, "${qualityOk.size} frames without reliable depth")
        }
        val minimumViews = maxOf(config.capture.reducedKeyframes, config.fit.minFramesForEllipse)
        if (usable.size < minimumViews) {
            return MeasurementResult.Rejected(RejectionReason.NOT_ENOUGH_KEYFRAMES, "${usable.size} usable keyframes")
        }
        val widthsMm = usable.map { scale.widthMm(it.widthPx, it.scale) }
        val obs = usable.zip(widthsMm) { kf, w -> WidthObservation(kf.thetaRad, w) }
        val fit = try {
            fitter.fit(obs)
        } catch (e: IllegalArgumentException) {
            return MeasurementResult.Rejected(RejectionReason.FIT_FAILED, e.message ?: "")
        }
        if (fit.effectiveFrames < minimumViews) {
            return MeasurementResult.Rejected(RejectionReason.NOT_ENOUGH_KEYFRAMES, "${fit.effectiveFrames} supported views")
        }
        if (!fit.perimeterMm.isFinite()) return MeasurementResult.Rejected(RejectionReason.FIT_FAILED, "non-finite perimeter")
        if (!checker.fitConsistent(fit.rmsResidualMm)) {
            return MeasurementResult.Rejected(
                RejectionReason.INCONSISTENT_WIDTHS,
                "rms residual %.2f mm".format(fit.rmsResidualMm),
            )
        }
        val depths = usable.mapNotNull { (it.scale as? ScaleSource.Depth)?.zSurfaceMm }
        val corrected = calibration.apply(fit.perimeterMm)
        val denseDepth = usable.any { (it.scale as? ScaleSource.Depth)?.dense == true }
        val sigma = uncertainty.estimate(fit, depths, mode, calibration.alpha, denseDepth)
        return MeasurementResult.Success(
            rawPerimeterMm = fit.perimeterMm,
            correctedMuacMm = corrected,
            uncertaintyMm = sigma,
            model = fit.model,
            semiAxisAMm = fit.a,
            semiAxisBMm = fit.b,
            orientationRad = fit.phi,
            coverageDeg = fit.coverageDeg,
            fitResidualMm = fit.rmsResidualMm,
            keyframesUsed = usable.size,
            widthsMm = widthsMm,
            mode = mode,
            boundActive = fit.boundActive,
        )
    }
}
