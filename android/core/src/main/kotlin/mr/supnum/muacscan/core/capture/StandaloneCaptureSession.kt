package mr.supnum.muacscan.core.capture

import mr.supnum.muacscan.core.card.CameraCalibration
import mr.supnum.muacscan.core.card.StandaloneAruco
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.ArmFrameResult
import mr.supnum.muacscan.core.geometry.ArmGeometry
import mr.supnum.muacscan.core.model.Landmark
import mr.supnum.muacscan.core.model.Point2
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * One analysed camera frame of the EXPERIMENTAL standalone ArUco capture, in sensor pixels (the pixels of the
 * calibration). Null = not measured on this frame; never treated as "fine".
 */
class StandaloneFrame(
    val timestampMs: Long,
    val imageWidth: Int,
    val imageHeight: Int,
    /** Calibration of this frame (null = the phone gave none for it). */
    val calibration: StandaloneAruco.Calibration?,
    /** Corners of the card's marker (TL, TR, BR, BL), null when the marker was not found. */
    val corners: List<Point2>?,
    val shoulder: Landmark?,
    val elbow: Landmark?,
    val brightness: Double?,
    val blurVariance: Double?,
    val sleeveFraction: Double?,
)

/** What the agent should do now (one instruction at a time, most important first). */
enum class StandaloneInstruction {
    SHOW_CARD, CARD_UNRELIABLE, MOVE_CLOSER, MOVE_BACK, SHOW_ARM, MORE_LIGHT, GO_TO_SHADE, HOLD_STILL, UNCOVER_ARM,
    KEEP_ARM_STILL, TURN_AROUND, DONE, FAILED,
}

/** Live checks of the standalone capture (shown ✓ / ✗ with their measured value). */
enum class StandaloneCheck { MARKER, MARKER_POSE, MARKER_SIZE, ARM, ARM_IN_FRAME, BRIGHTNESS, BLUR, SLEEVE, MOTION, CALIBRATION }

enum class StandaloneFailure {
    /** Too long without enough views. */
    TIMEOUT,
    /** Views refused again and again: the arm or the card keeps moving. */
    ARM_OR_CARD_MOVED,
    /** The camera calibration changed during the capture (focus) and the views cannot be combined. */
    CALIBRATION_CHANGED,
    /** The phone gives no usable calibration. */
    CALIBRATION_UNAVAILABLE,
    /** The camera was interrupted (another app, screen off, call): the capture restarts from zero. */
    INTERRUPTED,
    /** All allowed views were kept but they do not go far enough around the arm. */
    COVERAGE_TOO_SMALL,
}

/**
 * Live state. Every number is computed from the current frame or the kept views; null = cannot be computed yet
 * (for example the coverage needs the arm axis, triangulated from two views): it is shown as "—", never estimated.
 */
data class StandaloneLive(
    val instruction: StandaloneInstruction = StandaloneInstruction.SHOW_CARD,
    val failed: Set<StandaloneCheck> = emptySet(),
    val markerFound: Boolean = false,
    val markerSidePx: Double? = null,
    val reprojectionPx: Double? = null,
    val markerTiltDeg: Double? = null,
    /** Camera to card centre (mm), from the card's pose. */
    val cameraToCardMm: Double? = null,
    val armFound: Boolean = false,
    /** RMS distance (mm) of the shoulder/elbow rays to their triangulated points, kept views + this frame. */
    val motionMm: Double? = null,
    val validViews: Int = 0,
    val targetViews: Int = 0,
    val coverageDeg: Double? = null,
    val targetCoverageDeg: Double = 0.0,
    val brightness: Double? = null,
    val blurVariance: Double? = null,
    val sleeveFraction: Double? = null,
    val done: Boolean = false,
    val failure: StandaloneFailure? = null,
)

/** A kept view: what the final measurement needs, plus the app's payload (image copy). */
class StandaloneKeptView<T>(
    val corners: List<Point2>,
    val shoulder: Landmark,
    val elbow: Landmark,
    val pose: StandaloneAruco.Pose,
    val payload: T,
)

/**
 * Live part of the EXPERIMENTAL standalone ArUco capture (no ARCore / ARKit). Pure Kotlin, ported to Swift.
 *
 * Per frame: marker found → its pose (same checks as [StandaloneAruco.measure]: size, reprojection, ambiguity, tilt)
 * → arm landmarks fully in the image → light, sharpness, sleeve → the shoulder and elbow rays of the kept views and
 * this frame must meet (else the arm or the card moved) → the view must add a new angle around the arm axis.
 * The capture ends when [MeasurementConfig.Standalone.targetViews] views cover
 * [MeasurementConfig.Standalone.targetCoverageDeg]. The card is never assumed to be in the arm's plane.
 */
class StandaloneCaptureSession<T>(
    private val config: MeasurementConfig = MeasurementConfig.DEFAULT,
    private val aruco: StandaloneAruco.Config = StandaloneAruco.Config(),
) {
    private val s = config.standalone
    private val q = config.quality
    private val kept = ArrayList<StandaloneKeptView<T>>()
    private var calibration: StandaloneAruco.Calibration? = null
    private var startMs: Long? = null
    private var motionRejections = 0
    private var finished: StandaloneLive? = null

    val views: List<StandaloneKeptView<T>> get() = kept
    /** Calibration shared by all kept views (null before the first one). */
    val sessionCalibration: StandaloneAruco.Calibration? get() = calibration

    fun reset() {
        kept.clear(); calibration = null; startMs = null; motionRejections = 0; finished = null
    }

    /** The camera stopped (interruption): the kept views are dropped, the agent starts again. */
    fun interrupt(): StandaloneLive {
        reset()
        return fail(StandaloneFailure.INTERRUPTED)
    }

    private fun base() = StandaloneLive(validViews = kept.size, targetViews = s.targetViews, targetCoverageDeg = s.targetCoverageDeg,
        coverageDeg = coverage(null))

    private fun fail(f: StandaloneFailure) = base().copy(instruction = StandaloneInstruction.FAILED, failure = f).also { finished = it }

    fun onFrame(f: StandaloneFrame, payload: () -> T): StandaloneLive {
        finished?.let { return it }
        val start = startMs ?: f.timestampMs.also { startMs = it }
        if (f.timestampMs - start > s.timeoutMs) return fail(StandaloneFailure.TIMEOUT)
        var live = base().copy(brightness = f.brightness, blurVariance = f.blurVariance, sleeveFraction = f.sleeveFraction)
        fun stop(i: StandaloneInstruction, vararg c: StandaloneCheck) = live.copy(instruction = i, failed = live.failed + c)

        val k = f.calibration ?: return fail(StandaloneFailure.CALIBRATION_UNAVAILABLE)
        if (k.source != StandaloneAruco.CalibrationSource.FACTORY || k.distortion == null) return fail(StandaloneFailure.CALIBRATION_UNAVAILABLE)
        calibration?.let { if (!CameraCalibration.compatible(it, k, s)) return fail(StandaloneFailure.CALIBRATION_CHANGED) }

        // 1. Card.
        val corners = f.corners ?: return stop(StandaloneInstruction.SHOW_CARD, StandaloneCheck.MARKER)
        val side = (0 until 4).map { corners[it].distanceTo(corners[(it + 1) % 4]) }.average()
        live = live.copy(markerFound = true, markerSidePx = side)
        if (side < aruco.minMarkerSidePx * s.closerMarginFactor) return stop(StandaloneInstruction.MOVE_CLOSER, StandaloneCheck.MARKER_SIZE)
        val pose = try { StandaloneAruco.markerPose(corners, k, aruco.markerSideMm) } catch (e: ArithmeticException) {
            return stop(StandaloneInstruction.CARD_UNRELIABLE, StandaloneCheck.MARKER_POSE)
        }
        live = live.copy(reprojectionPx = pose.reprojectionPx, markerTiltDeg = pose.tiltDeg,
            cameraToCardMm = sqrt(pose.t.sumOf { it * it }))
        val poseOk = pose.reprojectionPx <= aruco.maxReprojectionPx &&
            !(pose.ambiguityRatio < aruco.minAmbiguityRatio && pose.alternativeCentreMm > aruco.maxAmbiguousCentreMm) &&
            pose.tiltDeg <= aruco.maxMarkerTiltDeg
        if (!poseOk) return stop(StandaloneInstruction.CARD_UNRELIABLE, StandaloneCheck.MARKER_POSE)

        // 2. Arm, entirely in the image.
        val sh = f.shoulder
        val el = f.elbow
        val arm = if (sh != null && el != null) ArmGeometry.frame(sh, el, f.imageHeight, config.landmarks) else null
        if (arm !is ArmFrameResult.Ok || sh == null || el == null) {
            return stop(if (arm == ArmFrameResult.ArmTooShort) StandaloneInstruction.MOVE_CLOSER else StandaloneInstruction.SHOW_ARM, StandaloneCheck.ARM)
        }
        live = live.copy(armFound = true)
        val mx = s.borderMarginFraction * f.imageWidth
        val my = s.borderMarginFraction * f.imageHeight
        fun inside(p: Point2) = p.x >= mx && p.y >= my && p.x <= f.imageWidth - mx && p.y <= f.imageHeight - my
        if (!inside(sh.point) || !inside(el.point)) return stop(StandaloneInstruction.MOVE_BACK, StandaloneCheck.ARM_IN_FRAME)

        // 3. Image quality around the arm (thresholds of the AR modes).
        val b = f.brightness
        if (b == null || b < q.minBrightness) return stop(StandaloneInstruction.MORE_LIGHT, StandaloneCheck.BRIGHTNESS)
        if (b > q.maxBrightness) return stop(StandaloneInstruction.GO_TO_SHADE, StandaloneCheck.BRIGHTNESS)
        val blur = f.blurVariance
        if (blur == null || blur < q.minBlurVariance) return stop(StandaloneInstruction.HOLD_STILL, StandaloneCheck.BLUR)
        val sleeve = f.sleeveFraction
        if (sleeve == null || sleeve >= q.maxSleeveFraction) return stop(StandaloneInstruction.UNCOVER_ARM, StandaloneCheck.SLEEVE)

        // 4. Do the shoulder and elbow rays of this frame meet those of the kept views? (else: something moved)
        if (kept.isNotEmpty()) {
            val motion = axisResidual(kept.map { Triple(it.pose, it.shoulder.point, it.elbow.point) } + Triple(pose, sh.point, el.point), k)
            live = live.copy(motionMm = motion)
            if (motion == null || motion > s.maxLiveAxisResidualMm) {
                motionRejections++
                if (motionRejections >= s.maxConsecutiveMotionRejections) return fail(StandaloneFailure.ARM_OR_CARD_MOVED)
                return stop(StandaloneInstruction.KEEP_ARM_STILL, StandaloneCheck.MOTION)
            }
        }
        motionRejections = 0

        // 5. A new angle around the arm?
        if (kept.size >= s.maxViews) {
            val cov = coverage(null)
            return if (cov != null && cov >= aruco.minCoverageDeg) done(live) else fail(StandaloneFailure.COVERAGE_TOO_SMALL)
        }
        if (!isNewAngle(pose, sh.point, el.point, k)) {
            return if (kept.size >= s.targetViews && (coverage(null) ?: 0.0) >= s.targetCoverageDeg) done(live)
            else live.copy(instruction = StandaloneInstruction.TURN_AROUND)
        }
        kept += StandaloneKeptView(corners, sh, el, pose, payload())
        if (calibration == null) calibration = k
        live = live.copy(validViews = kept.size, coverageDeg = coverage(null))
        return if (kept.size >= s.targetViews && (live.coverageDeg ?: 0.0) >= s.targetCoverageDeg) done(live)
        else live.copy(instruction = StandaloneInstruction.TURN_AROUND)
    }

    private fun done(live: StandaloneLive) = live.copy(instruction = StandaloneInstruction.DONE, done = true).also { finished = it }

    /** Triangulated shoulder and elbow (card frame, mm) from the kept views, null with fewer than 2 views. */
    private fun axis(extra: Triple<StandaloneAruco.Pose, Point2, Point2>?): Pair<DoubleArray, DoubleArray>? {
        val k = calibration ?: return null
        val obs = kept.map { Triple(it.pose, it.shoulder.point, it.elbow.point) } + listOfNotNull(extra)
        if (obs.size < 2) return null
        return try {
            StandaloneAruco.triangulate(obs.map { StandaloneAruco.rayInCard(it.first, it.second, k) }).first to
                StandaloneAruco.triangulate(obs.map { StandaloneAruco.rayInCard(it.first, it.third, k) }).first
        } catch (e: ArithmeticException) { null }
    }

    private fun axisResidual(obs: List<Triple<StandaloneAruco.Pose, Point2, Point2>>, k: StandaloneAruco.Calibration): Double? = try {
        val rs = StandaloneAruco.triangulate(obs.map { StandaloneAruco.rayInCard(it.first, it.second, k) }).second
        val re = StandaloneAruco.triangulate(obs.map { StandaloneAruco.rayInCard(it.first, it.third, k) }).second
        max(rs, re)
    } catch (e: ArithmeticException) { null }

    /** Angle of each camera around the arm axis (same construction as [StandaloneAruco.measure]). */
    private fun anglesAroundAxis(poses: List<StandaloneAruco.Pose>, se: Pair<DoubleArray, DoubleArray>): List<Double>? {
        val (sp, ep) = se
        val d = DoubleArray(3) { ep[it] - sp[it] }
        val n = sqrt(d.sumOf { it * it })
        if (n < 1e-6) return null
        val axis = DoubleArray(3) { d[it] / n }
        val mid = DoubleArray(3) { (sp[it] + ep[it]) / 2 }
        var e1 = cross(axis, doubleArrayOf(0.0, 0.0, 1.0))
        if (norm(e1) < 1e-6) e1 = cross(axis, doubleArrayOf(1.0, 0.0, 0.0))
        e1 = DoubleArray(3) { e1[it] / norm(e1) }
        val e2 = cross(axis, e1)
        return poses.map { p ->
            val c = p.cameraCentre
            val r = DoubleArray(3) { c[it] - mid[it] }
            atan2(dot(r, e2), dot(r, e1))
        }
    }

    /** Coverage of the kept views around the triangulated arm axis (degrees), null before 2 views. */
    private fun coverage(extra: StandaloneAruco.Pose?): Double? {
        val se = axis(null) ?: return null
        val angles = anglesAroundAxis(kept.map { it.pose } + listOfNotNull(extra), se) ?: return null
        return StandaloneAruco.coverageDeg(angles)
    }

    private fun isNewAngle(pose: StandaloneAruco.Pose, sh: Point2, el: Point2, k: StandaloneAruco.Calibration): Boolean {
        if (kept.isEmpty()) return true
        val minSep = Math.toRadians(s.minViewSeparationDeg)
        val se = axis(Triple(pose, sh, el))
        if (kept.size >= 2 && se != null) {
            val a = anglesAroundAxis(kept.map { it.pose } + pose, se) ?: return false
            val mine = a.last()
            return a.dropLast(1).all { angularDistance(it, mine) >= minSep }
        }
        // One kept view: the arm axis is not known yet; compare the directions from the card centre.
        val c1 = kept[0].pose.cameraCentre
        val c2 = pose.cameraCentre
        val cos = dot(c1, c2) / (norm(c1) * norm(c2))
        return acos(min(1.0, max(-1.0, cos))) >= minSep
    }

    private fun angularDistance(a: Double, b: Double): Double {
        val d = abs(a - b) % (2 * Math.PI)
        return min(d, 2 * Math.PI - d)
    }

    private fun dot(a: DoubleArray, b: DoubleArray) = a.indices.sumOf { a[it] * b[it] }
    private fun norm(a: DoubleArray) = sqrt(dot(a, a))
    private fun cross(a: DoubleArray, b: DoubleArray) =
        doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
}
