package mr.supnum.muacscan.vision

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.ArmFrame
import mr.supnum.muacscan.core.image.ImageQuality
import mr.supnum.muacscan.core.image.Roi
import kotlin.math.abs
import kotlin.math.max

/** Blur (variance of the Laplacian) and brightness over the arm region (T3.7, §5.6). */
class FrameQualityAnalyzer(private val config: MeasurementConfig.Quality) {
    data class Result(val blurVariance: Double?, val brightness: Double?)

    /**
     * @param luma CPU-image luminance (sensor orientation); [arm] in the same pixels; null arm →
     *   the whole frame is used for brightness (blur needs the arm).
     */
    fun analyze(luma: FloatArray, width: Int, height: Int, arm: ArmFrame?, pxPerMm: Double?): Result {
        if (arm == null) return Result(null, ImageQuality.meanBrightness(luma, width, height, Roi(0, 0, width, height)))
        val halfAcross = (pxPerMm ?: 1.0) * config.qualityRegionHalfWidthMm
        val roi = armRoi(arm, halfAcross)
        return Result(ImageQuality.laplacianVariance(luma, width, height, roi), ImageQuality.meanBrightness(luma, width, height, roi))
    }

    /** Axis-aligned box around the S–E segment, enlarged by [halfAcross] along the normal. */
    private fun armRoi(arm: ArmFrame, halfAcross: Double): Roi {
        val ex = abs(arm.normal.x) * halfAcross
        val ey = abs(arm.normal.y) * halfAcross
        return Roi(
            (minOf(arm.shoulder.x, arm.elbow.x) - ex).toInt(),
            (minOf(arm.shoulder.y, arm.elbow.y) - ey).toInt(),
            (max(arm.shoulder.x, arm.elbow.x) + ex).toInt() + 1,
            (max(arm.shoulder.y, arm.elbow.y) + ey).toInt() + 1,
        )
    }
}
