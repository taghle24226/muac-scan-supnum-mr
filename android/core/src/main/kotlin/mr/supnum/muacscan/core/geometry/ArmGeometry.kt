package mr.supnum.muacscan.core.geometry

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.Landmark
import mr.supnum.muacscan.core.model.Point2

/**
 * Anatomical frame of the upper arm in one image (§5.1).
 * @property mid mid-arm point M = S + midArmFraction × (E − S).
 * @property axis unit vector u from shoulder to elbow.
 * @property normal unit vector n perpendicular to u.
 */
data class ArmFrame(
    val shoulder: Point2,
    val elbow: Point2,
    val mid: Point2,
    val axis: Point2,
    val normal: Point2,
    val lengthPx: Double,
) {
    /** Points along S→E at the given fractions (used for MobileSAM positive prompts). */
    fun pointsAlong(fractions: List<Double>): List<Point2> =
        fractions.map { shoulder + (elbow - shoulder) * it }

    /** Negative prompts on both sides of M along n (§5.2). */
    fun negativePrompts(estimatedWidthPx: Double, factor: Double): List<Point2> {
        val d = normal * (factor * estimatedWidthPx)
        return listOf(mid + d, mid - d)
    }

    /** Axis-aligned box around S–E enlarged by a margin, as (left, top, right, bottom). */
    fun boundingBox(marginFraction: Double): DoubleArray {
        val m = lengthPx * marginFraction
        return doubleArrayOf(
            minOf(shoulder.x, elbow.x) - m,
            minOf(shoulder.y, elbow.y) - m,
            maxOf(shoulder.x, elbow.x) + m,
            maxOf(shoulder.y, elbow.y) + m,
        )
    }
}

sealed interface ArmFrameResult {
    data class Ok(val frame: ArmFrame) : ArmFrameResult
    data object LowVisibility : ArmFrameResult
    data object ArmTooShort : ArmFrameResult
}

object ArmGeometry {
    fun frame(
        shoulder: Landmark,
        elbow: Landmark,
        imageHeight: Int,
        config: MeasurementConfig.Landmarks,
    ): ArmFrameResult {
        if (shoulder.visibility < config.minVisibility || elbow.visibility < config.minVisibility) {
            return ArmFrameResult.LowVisibility
        }
        val s = shoulder.point
        val e = elbow.point
        val len = s.distanceTo(e)
        if (len < config.minArmLengthFractionOfHeight * imageHeight) return ArmFrameResult.ArmTooShort
        val u = (e - s) / len
        return ArmFrameResult.Ok(
            ArmFrame(
                shoulder = s,
                elbow = e,
                mid = s + (e - s) * config.midArmFraction,
                axis = u,
                normal = u.perpendicular(),
                lengthPx = len,
            ),
        )
    }
}
