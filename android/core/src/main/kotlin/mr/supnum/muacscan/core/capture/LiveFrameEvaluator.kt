package mr.supnum.muacscan.core.capture

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.ArmFrame
import mr.supnum.muacscan.core.geometry.ArmFrameResult
import mr.supnum.muacscan.core.geometry.ArmGeometry
import mr.supnum.muacscan.core.geometry.DepthMap
import mr.supnum.muacscan.core.geometry.DepthSampler
import mr.supnum.muacscan.core.geometry.ScaleConverter
import mr.supnum.muacscan.core.geometry.ViewAngleEstimator
import mr.supnum.muacscan.core.image.ImageQuality
import mr.supnum.muacscan.core.image.Roi
import mr.supnum.muacscan.core.model.Intrinsics
import mr.supnum.muacscan.core.model.Landmark
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.model.Point3
import mr.supnum.muacscan.core.model.Pose
import mr.supnum.muacscan.core.quality.LiveFrameInput
import kotlin.math.abs
import kotlin.math.max

/**
 * Everything known about one analysed camera frame, in CPU-image (sensor) pixels and millimetres.
 * Built by the app from ARCore + MediaPipe; evaluated here in pure Kotlin (testable).
 */
class FrameObservation(
    val tracking: Boolean,
    val cameraPose: Pose,
    val intrinsics: Intrinsics,
    /** Left shoulder and elbow of the child, sensor pixels; null if MediaPipe found no person. */
    val shoulder: Landmark?,
    val elbow: Landmark?,
    /** ARCore raw depth (ARCore mode). */
    val depth: DepthMap?,
    /** Card mode: mm per pixel at the card, null if the marker was not found on this frame. */
    val cardMmPerPx: Double?,
    /** Luminance of the CPU image (sensor orientation, intrinsics.width × intrinsics.height). */
    val luma: FloatArray?,
    /** Latest sleeve measurement (may come from a recent frame), null if unknown. */
    val sleeveFraction: Double?,
)

/**
 * Raw values behind the live checks, for the field diagnostic panel and logs (why capture does not start).
 * Null = not measured on this frame.
 */
data class FrameDiagnostics(
    /** MediaPipe found a person (shoulder and elbow landmarks exist). */
    val personFound: Boolean = false,
    val shoulderVisibility: Double? = null,
    val elbowVisibility: Double? = null,
    /** Why the arm was rejected: null when accepted. */
    val armIssue: ArmIssue? = null,
    /** |E − S| in CPU-image pixels, and the minimum required. */
    val armLengthPx: Double? = null,
    val minArmLengthPx: Double? = null,
    /** Confident depth pixels around M (ARCore mode). */
    val depthReliablePixels: Int? = null,
)

enum class ArmIssue { NO_PERSON, LOW_VISIBILITY, TOO_SHORT }

/** Result of [LiveFrameEvaluator.evaluate]: inputs for the quality checker + geometry for capture. */
data class FrameEvaluation(
    val input: LiveFrameInput,
    val arm: ArmFrame?,
    /** Surface depth at M (mm). */
    val zSurfaceMm: Double?,
    val pxPerMm: Double?,
    /** Focal length along the arm normal (px). */
    val focalAlongNormalPx: Double?,
    /** Arm axis end points in world coordinates (mm), for view angles. */
    val armStartWorld: Point3?,
    val armEndWorld: Point3?,
    val diag: FrameDiagnostics = FrameDiagnostics(),
)

/** Turns one [FrameObservation] into the §5.6 live checks and the arm geometry (T4.2–T4.4). */
class LiveFrameEvaluator(private val config: MeasurementConfig, private val mode: MeasurementMode) {
    private val sampler = DepthSampler(config.depth, config.geometry.edgeThreshold)

    fun evaluate(o: FrameObservation): FrameEvaluation {
        val w = o.intrinsics.width
        val h = o.intrinsics.height
        val armResult = if (o.shoulder != null && o.elbow != null) ArmGeometry.frame(o.shoulder, o.elbow, h, config.landmarks) else null
        val arm = (armResult as? ArmFrameResult.Ok)?.frame
        val minLen = config.landmarks.minArmLengthFractionOfHeight * h
        var diag = FrameDiagnostics(
            personFound = o.shoulder != null && o.elbow != null,
            shoulderVisibility = o.shoulder?.visibility,
            elbowVisibility = o.elbow?.visibility,
            armIssue = when (armResult) {
                null -> ArmIssue.NO_PERSON
                ArmFrameResult.LowVisibility -> ArmIssue.LOW_VISIBILITY
                ArmFrameResult.ArmTooShort -> ArmIssue.TOO_SHORT
                is ArmFrameResult.Ok -> null
            },
            armLengthPx = if (o.shoulder != null && o.elbow != null) o.shoulder.point.distanceTo(o.elbow.point) else null,
            minArmLengthPx = minLen,
        )
        if (arm == null) {
            val brightness = o.luma?.let { ImageQuality.meanBrightness(it, w, h, Roi(0, 0, w, h)) }
            return FrameEvaluation(
                LiveFrameInput(o.tracking, brightness, armDetected = false, sleeveFraction = null, distanceMm = null, obliquityDeg = null, blurVariance = null, markerDetected = o.cardMmPerPx != null),
                null, null, null, null, null, null, diag,
            )
        }
        val f = ScaleConverter.focalAlong(arm.normal, o.intrinsics)
        val zM: Double?
        val zS: Double?
        val zE: Double?
        when (mode) {
            MeasurementMode.ARCORE -> {
                val win = config.capture.depthWindowFractionOfArmLength * arm.lengthPx
                val sample = o.depth?.let { d ->
                    sampler.sampleRegion(d, w, h) { x, y ->
                        val rel = Point2(x - arm.mid.x, y - arm.mid.y)
                        abs(rel dot arm.axis) <= win && abs(rel dot arm.normal) <= win
                    }
                }
                diag = diag.copy(depthReliablePixels = sample?.reliablePixels ?: 0)
                zM = sample?.takeIf { it.reliablePixels >= config.depth.minReliablePixels }?.medianMm
                zS = o.depth?.let { sampler.sampleAround(it, w, h, arm.shoulder, win)?.medianMm }
                zE = o.depth?.let { sampler.sampleAround(it, w, h, arm.elbow, win)?.medianMm }
            }
            MeasurementMode.CARD -> {
                // Arm assumed in the card plane: Z = f × (mm per px).
                zM = o.cardMmPerPx?.let { f * it }
                zS = zM
                zE = zM
            }
        }
        val pxPerMm = zM?.let { f / it }
        var start: Point3? = null
        var end: Point3? = null
        var obliquity: Double? = null
        if (zM != null) {
            start = ViewAngleEstimator.unproject(arm.shoulder, zS ?: zM, o.intrinsics, o.cameraPose)
            end = ViewAngleEstimator.unproject(arm.elbow, zE ?: zM, o.intrinsics, o.cameraPose)
            if (start.distanceTo(end) > 0) obliquity = ViewAngleEstimator(start, end).obliquityDeg(o.cameraPose)
        }
        var blur: Double? = null
        var brightness: Double? = null
        if (o.luma != null) {
            val roi = armRoi(arm, (pxPerMm ?: 1.0) * config.quality.qualityRegionHalfWidthMm)
            blur = ImageQuality.laplacianVariance(o.luma, w, h, roi)
            brightness = ImageQuality.meanBrightness(o.luma, w, h, roi)
        }
        return FrameEvaluation(
            LiveFrameInput(
                tracking = o.tracking,
                brightness = brightness,
                armDetected = true,
                sleeveFraction = o.sleeveFraction,
                distanceMm = if (mode == MeasurementMode.ARCORE) zM else null,
                obliquityDeg = obliquity,
                blurVariance = blur,
                markerDetected = o.cardMmPerPx != null,
            ),
            arm, zM, pxPerMm, f, start, end, diag,
        )
    }

    /** Axis-aligned box around S–E enlarged by [halfAcross] along the normal. */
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

    private fun Point3.distanceTo(o: Point3) = (this - o).norm()
}
