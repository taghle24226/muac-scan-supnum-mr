package mr.supnum.muacscan.core.model

import kotlin.math.sqrt

/** 2D point or vector in image pixel coordinates (x right, y down; pixel i covers [i, i+1)). */
data class Point2(val x: Double, val y: Double) {
    operator fun plus(o: Point2) = Point2(x + o.x, y + o.y)
    operator fun minus(o: Point2) = Point2(x - o.x, y - o.y)
    operator fun times(k: Double) = Point2(x * k, y * k)
    operator fun div(k: Double) = Point2(x / k, y / k)
    infix fun dot(o: Point2) = x * o.x + y * o.y
    fun norm() = sqrt(x * x + y * y)
    fun normalized(): Point2 = this / norm()

    /** Rotation by +90° (counter-clockwise in a y-up frame). */
    fun perpendicular() = Point2(-y, x)

    fun distanceTo(o: Point2) = (this - o).norm()
}

/** 3D point or vector, millimetres unless stated otherwise. */
data class Point3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: Point3) = Point3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Point3) = Point3(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Double) = Point3(x * k, y * k, z * k)
    operator fun div(k: Double) = Point3(x / k, y / k, z / k)
    operator fun unaryMinus() = Point3(-x, -y, -z)
    infix fun dot(o: Point3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: Point3) = Point3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    fun norm() = sqrt(this dot this)
    fun normalized(): Point3 = this / norm()

    companion object {
        val ZERO = Point3(0.0, 0.0, 0.0)
    }
}

/**
 * Pinhole intrinsics of the CPU image, in pixels.
 * On Android these come from ARCore `Camera.getImageIntrinsics()`.
 */
data class Intrinsics(
    val fx: Double,
    val fy: Double,
    val cx: Double,
    val cy: Double,
    val width: Int,
    val height: Int,
)

/** Unit quaternion (x, y, z, w), same convention as ARCore `Pose`. */
data class Quaternion(val x: Double, val y: Double, val z: Double, val w: Double) {
    fun rotate(v: Point3): Point3 {
        // v' = v + 2w(q×v) + 2 q×(q×v)
        val q = Point3(x, y, z)
        val t = (q cross v) * 2.0
        return v + t * w + (q cross t)
    }

    companion object {
        val IDENTITY = Quaternion(0.0, 0.0, 0.0, 1.0)

        fun fromAxisAngle(axis: Point3, angleRad: Double): Quaternion {
            val a = axis.normalized()
            val s = kotlin.math.sin(angleRad / 2)
            return Quaternion(a.x * s, a.y * s, a.z * s, kotlin.math.cos(angleRad / 2))
        }
    }
}

/**
 * Rigid transform camera → world (ARCore convention: camera looks along its local −Z,
 * +X right, +Y up, aligned with the CPU image in sensor orientation).
 */
data class Pose(val translation: Point3, val rotation: Quaternion) {
    fun transformPoint(p: Point3): Point3 = rotation.rotate(p) + translation
    fun transformVector(v: Point3): Point3 = rotation.rotate(v)

    /** Optical axis direction in world coordinates. */
    fun forward(): Point3 = transformVector(Point3(0.0, 0.0, -1.0))
}

/** A 2D landmark from MediaPipe with its visibility score. */
data class Landmark(val point: Point2, val visibility: Double)

/** How millimetres are recovered for one keyframe. */
sealed interface ScaleSource {
    /** ARCore depth: Z of the arm surface near M and focal length along n. */
    data class Depth(
        val zSurfaceMm: Double,
        val focalPx: Double,
        val reliablePixels: Int,
        /** True when Z comes from ARCore's smoothed full depth (raw depth too sparse). */
        val dense: Boolean = false,
    ) : ScaleSource

    /** ArUco card: millimetres per pixel at the marker plane, with optional depth ratio arm/marker. */
    data class Card(val mmPerPx: Double, val armToMarkerDepthRatio: Double = 1.0) : ScaleSource
}

/** Result of the live / per-frame quality checks for one keyframe. */
data class QualityFlags(
    val blurOk: Boolean = true,
    val brightnessOk: Boolean = true,
    val distanceOk: Boolean = true,
    val angleOk: Boolean = true,
    val sleeveOk: Boolean = true,
    val depthOk: Boolean = true,
) {
    val allOk: Boolean get() = blurOk && brightnessOk && distanceOk && angleOk && sleeveOk && depthOk
}

/**
 * One selected keyframe, reduced to what the geometry needs.
 * @param widthPx arm width in pixels at M, perpendicular to the arm axis (§5.3).
 * @param thetaRad view angle around the arm axis (§5.5).
 */
data class KeyFrame(
    val widthPx: Double,
    val scale: ScaleSource,
    val thetaRad: Double,
    val quality: QualityFlags = QualityFlags(),
    val timestampMs: Long = 0,
)

/**
 * ARCORE: ARCore depth (iOS: ARKit, same stored name). CARD: ARCore/ARKit tracking + ArUco card.
 * STANDALONE_ARUCO: EXPERIMENTAL, camera only (no ARCore/ARKit): the card gives the camera pose, the arm is
 * reconstructed from several views (StandaloneAruco).
 */
enum class MeasurementMode { ARCORE, CARD, STANDALONE_ARUCO }

enum class PerimeterModel { ELLIPSE, CIRCLE }

/** Why a measurement could not be produced. Never show a number in these cases (§0 rule 7). */
enum class RejectionReason {
    NOT_ENOUGH_KEYFRAMES,
    NOT_ENOUGH_DEPTH,
    INCONSISTENT_WIDTHS,
    FIT_FAILED,
    INFERENCE_FAILED,
    /** Standalone ArUco: no usable factory camera calibration (no value is ever assumed). */
    CALIBRATION_UNAVAILABLE,
    /** Standalone ArUco: the views do not agree (the arm or the card moved during the capture). */
    ARM_OR_CARD_MOVED,
    /** Standalone ArUco: the card is too far from the arm. */
    CARD_TOO_FAR,
    /** Standalone ArUco: the phone did not turn enough around the arm. */
    COVERAGE_TOO_SMALL,
    /** Standalone ArUco: the reconstructed section is not a plausible child arm. */
    IMPLAUSIBLE_SECTION,
}

sealed interface MeasurementResult {
    data class Success(
        /** Perimeter from the geometric model, before correction. */
        val rawPerimeterMm: Double,
        /** α × P + β. */
        val correctedMuacMm: Double,
        /** Estimated standard deviation of correctedMuacMm. */
        val uncertaintyMm: Double,
        val model: PerimeterModel,
        val semiAxisAMm: Double,
        val semiAxisBMm: Double,
        val orientationRad: Double,
        val coverageDeg: Double,
        val fitResidualMm: Double,
        val keyframesUsed: Int,
        val widthsMm: List<Double>,
        val mode: MeasurementMode,
        val boundActive: Boolean = false,
    ) : MeasurementResult

    data class Rejected(val reason: RejectionReason, val detail: String = "") : MeasurementResult
}
