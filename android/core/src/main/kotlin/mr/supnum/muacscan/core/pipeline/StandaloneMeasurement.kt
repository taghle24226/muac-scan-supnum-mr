package mr.supnum.muacscan.core.pipeline

import mr.supnum.muacscan.core.card.StandaloneAruco
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.correction.Calibration
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.MeasurementResult
import mr.supnum.muacscan.core.model.PerimeterModel
import mr.supnum.muacscan.core.model.RejectionReason
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * EXPERIMENTAL standalone ArUco views → [MeasurementResult] (same result type as the AR modes, mode
 * [MeasurementMode.STANDALONE_ARUCO]). The perimeter comes only from [StandaloneAruco.measure]; every geometric
 * rejection becomes a [MeasurementResult.Rejected] (no number shown). Correction α·P + β as the other modes.
 * Uncertainty: tangent RMS combined with [MeasurementConfig.Uncertainty.standaloneFloorMm] (simulated, experimental).
 */
object StandaloneMeasurement {
    fun run(views: List<StandaloneAruco.View>, k: StandaloneAruco.Calibration, config: MeasurementConfig = MeasurementConfig.DEFAULT,
            aruco: StandaloneAruco.Config = StandaloneAruco.Config()): MeasurementResult =
        when (val r = StandaloneAruco.measure(views, k, aruco)) {
            is StandaloneAruco.Result.Rejected -> MeasurementResult.Rejected(reason(r.reason), r.detail)
            is StandaloneAruco.Result.Success -> {
                val cal = Calibration(config.calibration)
                val floor = config.uncertainty.standaloneFloorMm
                MeasurementResult.Success(
                    rawPerimeterMm = r.perimeterMm,
                    correctedMuacMm = cal.apply(r.perimeterMm),
                    uncertaintyMm = abs(cal.alpha) * sqrt(floor * floor + r.tangentRmsMm * r.tangentRmsMm),
                    model = PerimeterModel.ELLIPSE,
                    semiAxisAMm = r.aMm,
                    semiAxisBMm = r.bMm,
                    orientationRad = 0.0,
                    coverageDeg = r.coverageDeg,
                    fitResidualMm = r.tangentRmsMm,
                    keyframesUsed = r.viewsUsed,
                    widthsMm = emptyList(),
                    mode = MeasurementMode.STANDALONE_ARUCO,
                )
            }
        }

    fun reason(r: StandaloneAruco.Rejection): RejectionReason = when (r) {
        StandaloneAruco.Rejection.INTRINSICS_UNKNOWN -> RejectionReason.CALIBRATION_UNAVAILABLE
        StandaloneAruco.Rejection.NOT_ENOUGH_VIEWS -> RejectionReason.NOT_ENOUGH_KEYFRAMES
        StandaloneAruco.Rejection.AXIS_INCONSISTENT, StandaloneAruco.Rejection.INCONSISTENT_VIEWS -> RejectionReason.ARM_OR_CARD_MOVED
        StandaloneAruco.Rejection.CARD_TOO_FAR -> RejectionReason.CARD_TOO_FAR
        StandaloneAruco.Rejection.COVERAGE_TOO_SMALL -> RejectionReason.COVERAGE_TOO_SMALL
        StandaloneAruco.Rejection.FIT_FAILED -> RejectionReason.FIT_FAILED
        StandaloneAruco.Rejection.IMPLAUSIBLE_SECTION -> RejectionReason.IMPLAUSIBLE_SECTION
    }
}
