package mr.supnum.muacscan.core.card

import mr.supnum.muacscan.core.capture.CalibrationStatus
import mr.supnum.muacscan.core.config.MeasurementConfig
import kotlin.math.abs

/**
 * Factory camera calibration published by the phone → [StandaloneAruco.Calibration] of the analysed image stream.
 * Pure arithmetic, tested on both platforms; nothing is estimated or assumed: a missing value makes the
 * standalone mode unavailable ([CalibrationStatus]).
 *
 * The phone gives the calibration for a reference pixel array (Android: pre-correction active array; iOS:
 * intrinsicMatrixReferenceDimensions). A stream of another size is the centred crop of that array to the stream's
 * aspect ratio, then scaled. Distortion coefficients apply to normalised coordinates, so they do not change.
 */
object CameraCalibration {
    /** (fx, fy, cx, cy) of the stream. */
    fun toStream(fx: Double, fy: Double, cx: Double, cy: Double, refW: Int, refH: Int, streamW: Int, streamH: Int): DoubleArray {
        require(refW > 0 && refH > 0 && streamW > 0 && streamH > 0) { "empty image" }
        val refAspect = refW.toDouble() / refH
        val streamAspect = streamW.toDouble() / streamH
        var cropW = refW.toDouble()
        var cropH = refH.toDouble()
        if (streamAspect > refAspect) cropH = refW / streamAspect else cropW = refH * streamAspect
        val offX = (refW - cropW) / 2
        val offY = (refH - cropH) / 2
        val s = streamW / cropW
        return doubleArrayOf(fx * s, fy * s, (cx - offX) * s, (cy - offY) * s)
    }

    class Read(val status: CalibrationStatus, val calibration: StandaloneAruco.Calibration?)

    /**
     * @param intrinsics (fx, fy, cx, cy, skew) for the reference array, null if the phone does not publish them.
     * @param distortion (k1, k2, k3, p1, p2), null if not published.
     * @param correctionApplied true when the phone corrects the lens distortion in the stream and this cannot be disabled.
     */
    fun fromPhone(
        intrinsics: DoubleArray?, distortion: DoubleArray?, correctionApplied: Boolean,
        refW: Int, refH: Int, streamW: Int, streamH: Int, cfg: MeasurementConfig.Standalone,
    ): Read {
        if (intrinsics == null || intrinsics.size < 4 || intrinsics.take(4).any { !it.isFinite() } ||
            intrinsics[0] <= 0 || intrinsics[1] <= 0) {
            return Read(CalibrationStatus.NO_INTRINSICS, null)
        }
        if (distortion == null || distortion.size != 5 || distortion.any { !it.isFinite() }) return Read(CalibrationStatus.NO_DISTORTION, null)
        if (correctionApplied) return Read(CalibrationStatus.DISTORTION_CORRECTION_FORCED, null)
        if (intrinsics.size >= 5 && abs(intrinsics[4]) > cfg.maxSkewPx) return Read(CalibrationStatus.SKEWED, null)
        val k = toStream(intrinsics[0], intrinsics[1], intrinsics[2], intrinsics[3], refW, refH, streamW, streamH)
        return Read(
            CalibrationStatus.AVAILABLE,
            StandaloneAruco.Calibration(k[0], k[1], k[2], k[3], distortion.copyOf(), StandaloneAruco.CalibrationSource.FACTORY),
        )
    }

    /** Two calibrations can be combined in one capture (focus breathing changes the focal length). */
    fun compatible(a: StandaloneAruco.Calibration, b: StandaloneAruco.Calibration, cfg: MeasurementConfig.Standalone): Boolean =
        abs(a.fx - b.fx) <= cfg.maxFocalChangeFraction * a.fx && abs(a.fy - b.fy) <= cfg.maxFocalChangeFraction * a.fy &&
            abs(a.cx - b.cx) <= cfg.maxPrincipalPointShiftPx && abs(a.cy - b.cy) <= cfg.maxPrincipalPointShiftPx &&
            (a.distortion?.contentEquals(b.distortion) ?: (b.distortion == null))
}
