package mr.supnum.muacscan.core.geometry

import mr.supnum.muacscan.core.model.Intrinsics
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.model.Point3
import mr.supnum.muacscan.core.model.Pose
import mr.supnum.muacscan.core.util.Angles
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2

/**
 * View angle θ of each keyframe around the 3D arm axis (§5.5).
 *
 * The arm axis is estimated in world coordinates from S and E (unprojected with their depth).
 * Each camera centre is projected onto the plane perpendicular to the axis through M; θ is the
 * polar angle of that projection in a fixed basis (e1, e2) of the plane. See DECISIONS.md for
 * the convention linking θ to the ellipse orientation φ.
 */
class ViewAngleEstimator(armStart: Point3, armEnd: Point3, referenceDirection: Point3? = null) {
    val axis: Point3 = (armEnd - armStart).normalized()
    val mid: Point3 = (armStart + armEnd) / 2.0
    private val e1: Point3
    private val e2: Point3

    init {
        val ref = referenceDirection?.let { projectOnPlane(it) }?.takeIf { it.norm() > 1e-9 }
            ?: anyPerpendicular(axis)
        e1 = ref.normalized()
        e2 = (axis cross e1).normalized()
    }

    private fun projectOnPlane(v: Point3): Point3 = v - axis * (v dot axis)

    /** θ (radians) of a camera centre around the arm axis. */
    fun thetaRad(cameraPose: Pose): Double {
        val v = projectOnPlane(cameraPose.translation - mid)
        return atan2(v dot e2, v dot e1)
    }

    /**
     * Obliquity (degrees) = angle between the optical axis and the plane perpendicular to the arm.
     * 0° when the camera looks straight at the arm, perpendicular to its axis.
     */
    fun obliquityDeg(cameraPose: Pose): Double {
        val f = cameraPose.forward().normalized()
        val angleToAxis = Angles.toDeg(acos((f dot axis).coerceIn(-1.0, 1.0)))
        return abs(90.0 - angleToAxis)
    }

    companion object {
        /**
         * Builds the estimator with the first keyframe's camera position as θ = 0 reference,
         * so angles are small and readable in logs.
         */
        fun withFirstCamera(armStart: Point3, armEnd: Point3, firstCamera: Pose): ViewAngleEstimator =
            ViewAngleEstimator(armStart, armEnd, firstCamera.translation - (armStart + armEnd) / 2.0)

        /**
         * Unprojects an image point with its depth into world coordinates (ARCore camera frame:
         * +X right, +Y up, camera looks along −Z; image y points down).
         */
        fun unproject(pixel: Point2, depthMm: Double, intrinsics: Intrinsics, cameraPose: Pose): Point3 {
            val xc = (pixel.x - intrinsics.cx) * depthMm / intrinsics.fx
            val yc = -(pixel.y - intrinsics.cy) * depthMm / intrinsics.fy
            return cameraPose.transformPoint(Point3(xc, yc, -depthMm))
        }

        private fun anyPerpendicular(a: Point3): Point3 {
            val trial = if (abs(a.x) < 0.9) Point3(1.0, 0.0, 0.0) else Point3(0.0, 1.0, 0.0)
            return trial - a * (trial dot a)
        }
    }
}
