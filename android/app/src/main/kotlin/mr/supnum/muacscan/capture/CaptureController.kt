package mr.supnum.muacscan.capture

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.ar.core.Frame
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import mr.supnum.muacscan.ar.ArFrameData
import mr.supnum.muacscan.core.capture.CaptureFailure
import mr.supnum.muacscan.core.capture.CaptureSession
import mr.supnum.muacscan.core.capture.CaptureState
import mr.supnum.muacscan.core.capture.FrameDiagnostics
import mr.supnum.muacscan.core.capture.FrameEvaluation
import mr.supnum.muacscan.core.capture.FrameObservation
import mr.supnum.muacscan.core.capture.GuidanceAnnouncer
import mr.supnum.muacscan.core.capture.LiveFrameEvaluator
import mr.supnum.muacscan.core.capture.ArmTargetGuide
import mr.supnum.muacscan.core.capture.TargetZone
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.ArmFrameResult
import mr.supnum.muacscan.core.geometry.ArmGeometry
import mr.supnum.muacscan.core.model.Landmark
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.quality.GuidanceMessage
import mr.supnum.muacscan.core.quality.LiveFrameInput
import mr.supnum.muacscan.core.quality.QualityCheck
import mr.supnum.muacscan.core.quality.QualityChecker
import mr.supnum.muacscan.vision.ArmLandmarks
import mr.supnum.muacscan.vision.CameraImages
import mr.supnum.muacscan.vision.CardScaleDetector
import mr.supnum.muacscan.vision.ClothingDetector
import mr.supnum.muacscan.vision.PoseEstimator
import mr.supnum.muacscan.vision.VisionModels
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** One kept keyframe: the raw frame data, its evaluation, landmarks and view angle (input of phase 5). */
class CapturedFrame(
    val snapshot: FrameSnapshot,
    val evaluation: FrameEvaluation,
    val shoulder: Landmark,
    val elbow: Landmark,
    val wrist: Landmark?,
    val thetaRad: Double = Double.NaN,
) {
    fun withTheta(theta: Double) = CapturedFrame(snapshot, evaluation, shoulder, elbow, wrist, theta)
}

/** Overlay points in view (screen) pixels. */
data class ArmOverlay(val shoulder: Point2, val elbow: Point2, val mid: Point2)

data class CaptureUi(
    val mode: MeasurementMode,
    val state: CaptureState = CaptureState.NotTracking,
    val message: GuidanceMessage = GuidanceMessage.NOT_TRACKING,
    val failed: Set<QualityCheck> = emptySet(),
    val overlay: ArmOverlay? = null,
    val distanceMm: Double? = null,
    val analysisFps: Double = 0.0,
    /** Set when the state reaches Processing: the keyframes for the measurement (phase 5). */
    val captured: List<CapturedFrame> = emptyList(),
    /** Raw values of the live checks (field diagnostic panel, test builds). */
    val input: LiveFrameInput? = null,
    val diag: FrameDiagnostics? = null,
    /** MediaPipe models failed to load: the arm can never be detected. */
    val visionError: Boolean = false,
    /** Where the arm should appear on screen (view pixels), computed once from the camera. */
    val target: TargetZone? = null,
)

/**
 * Guided capture (phase 4). Threads:
 * - GL thread ([onGlFrame]): copies the ARCore frame into a [FrameSnapshot] when the analysis
 *   thread is free (frames are dropped otherwise) and maps the arm overlay to screen pixels;
 * - one analysis thread: MediaPipe pose (IMAGE mode, so landmarks, depth and pose come from the
 *   SAME frame — see DECISIONS), sleeve segmenter every N frames, card detection, then the pure
 *   `core` evaluator, quality checker and capture state machine.
 * Audio and haptics are triggered on state changes. [close] releases everything (§3 battery).
 */
class CaptureController(
    private val context: Context,
    val mode: MeasurementMode,
    private val config: MeasurementConfig,
    private val displayRotation: () -> Int,
    private val cameraId: () -> String?,
    private val speak: (GuidanceMessage) -> Unit,
    private val haptics: Haptics,
) : AutoCloseable {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "muac-analysis") }
    private val busy = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)

    // Analysis-thread state.
    private var pose: PoseEstimator? = null
    private var sleeve: ClothingDetector? = null
    private val card = CardScaleDetector(config.card)
    private val evaluator = LiveFrameEvaluator(config, mode)
    private val checker = QualityChecker(config)
    private val session = CaptureSession<CapturedFrame>(config.capture)
    private val announcer = GuidanceAnnouncer(config.guidance)
    private var images: CameraImages? = null
    private var imagesKey: Pair<String, Int>? = null
    private var analysed = 0L
    private var lastSleeve: Double? = null
    private var lastAnalysisMs = 0L
    private var lastDiagLogMs = 0L
    private var fps = 0.0

    @Volatile
    private var resetRequested = false

    /** Latest arm landmarks in CPU-image pixels, drawn by the GL thread. */
    @Volatile
    private var latestArm: Triple<Point2, Point2, Point2>? = null

    private val _ui = MutableStateFlow(CaptureUi(mode))
    val ui: StateFlow<CaptureUi> = _ui

    init {
        executor.execute {
            try {
                // Normal flow: always the stable reference models (VisionModels.reference).
                pose = VisionModels.pose(context, VisionModels.reference.pose, config.guidance)
                sleeve = VisionModels.clothing(context, VisionModels.reference.clothing, config.quality)
            } catch (e: Exception) {
                Log.e(TAG, "vision models could not be loaded", e)
                _ui.update { it.copy(visionError = true) }
            }
        }
    }

    /** GL thread. */
    fun onGlFrame(frame: Frame, viewWidth: Int, viewHeight: Int) {
        if (closed.get()) return
        if (_ui.value.target == null && viewWidth > 0) computeTarget(frame)
        latestArm?.let { (s, e, m) ->
            val v = ArFrameData.imageToView(frame, listOf(s, e, m))
            _ui.update { it.copy(overlay = ArmOverlay(v[0], v[1], v[2])) }
        } ?: run { if (_ui.value.overlay != null) _ui.update { it.copy(overlay = null) } }
        if (!busy.compareAndSet(false, true)) return
        val snapshot = try {
            FrameSnapshot.take(frame, withImage = true, withDepth = mode == MeasurementMode.ARCORE)
        } catch (e: Exception) {
            busy.set(false)
            Log.w(TAG, "snapshot failed", e)
            return
        }
        try {
            executor.execute {
                try {
                    analyse(snapshot)
                } catch (e: Exception) {
                    Log.e(TAG, "analysis failed", e)
                } finally {
                    busy.set(false)
                }
            }
        } catch (_: RejectedExecutionException) {
            busy.set(false)
        }
    }

    /** Target zone: image centre and one expected arm length along each image axis, mapped to the screen. */
    private fun computeTarget(frame: Frame) {
        try {
            val intr = ArFrameData.intrinsics(frame.camera)
            val len = ArmTargetGuide.armLengthInImagePx(intr, config)
            val c = Point2(intr.width / 2.0, intr.height / 2.0)
            val v = ArFrameData.imageToView(frame, listOf(c, Point2(c.x + len, c.y), Point2(c.x, c.y + len)))
            val zone = ArmTargetGuide.zone(v[0], v[1], v[2], config)
            if (zone.lengthPx > 0) _ui.update { it.copy(target = zone) }
        } catch (e: Exception) {
            Log.w(TAG, "arm target zone not available yet", e)
        }
    }

    /** "Recommencer" (T4.7). */
    fun restart() {
        resetRequested = true
    }

    private fun analyse(snap: FrameSnapshot) {
        if (closed.get()) return
        if (resetRequested) {
            resetRequested = false
            session.reset()
            announcer.reset()
            lastSleeve = null
            latestArm = null
            _ui.value = CaptureUi(mode, target = _ui.value.target)
        }
        val before = session.state
        if (before is CaptureState.Processing || before is CaptureState.Done || before is CaptureState.Failed) return

        var shoulder: Landmark? = null
        var elbow: Landmark? = null
        var wrist: Landmark? = null
        var rightShoulder: Landmark? = null
        var rightElbow: Landmark? = null
        var uprightArm: ArmLandmarks? = null
        var bitmap: Bitmap? = null
        var cardMmPerPx: Double? = null
        val luma = if (snap.tracking) snap.luma() else null
        val detector = pose
        if (snap.tracking && snap.hasImage && detector != null) {
            val id = cameraId()
            val rot = displayRotation()
            val ci = if (id != null) {
                val key = id to rot
                if (images == null || imagesKey != key) {
                    images = CameraImages(CameraImages.uprightRotation(context, id, rot), config.guidance.liveDownsample)
                    imagesKey = key
                }
                images
            } else {
                images = null
                imagesKey = null
                null
            }
            if (ci != null) {
                bitmap = CameraImages.toBitmap(ci.upright(snap.y!!, snap.u!!, snap.v!!, snap.imageWidth, snap.imageHeight))
                uprightArm = detector.detect(bitmap)
                uprightArm?.let {
                    shoulder = ci.toSource(it.shoulder, snap.imageWidth, snap.imageHeight)
                    elbow = ci.toSource(it.elbow, snap.imageWidth, snap.imageHeight)
                    wrist = ci.toSource(it.wrist, snap.imageWidth, snap.imageHeight)
                    rightShoulder = it.rightShoulder?.let { l -> ci.toSource(l, snap.imageWidth, snap.imageHeight) }
                    rightElbow = it.rightElbow?.let { l -> ci.toSource(l, snap.imageWidth, snap.imageHeight) }
                }
            }
        }
        if (mode == MeasurementMode.CARD && luma != null) {
            cardMmPerPx = detectCard(luma, snap.imageWidth, snap.imageHeight)
        }
        var evaluation = evaluator.evaluate(
            FrameObservation(snap.tracking, snap.pose, snap.intrinsics, shoulder, elbow, snap.depth, cardMmPerPx, luma, lastSleeve, rightShoulder, rightElbow),
        )
        // Sleeve segmenter (slower) on one frame out of N, with this frame's scale.
        val ua = uprightArm
        if (bitmap != null && ua != null && evaluation.arm != null && analysed % config.guidance.sleeveEveryNFrames == 0L) {
            lastSleeve = measureSleeve(bitmap, ua.shoulder, ua.elbow, evaluation.pxPerMm)
            evaluation = evaluation.copy(input = evaluation.input.copy(sleeveFraction = lastSleeve))
        }
        bitmap?.recycle()
        latestArm = evaluation.arm?.let { Triple(it.shoulder, it.elbow, it.mid) }
        val report = checker.evaluate(evaluation.input, mode)
        val state = session.onFrame(evaluation, report, snap.pose, snap.timestampMs) {
            CapturedFrame(snap, evaluation, shoulder!!, elbow!!, wrist)
        }
        analysed++
        val now = snap.timestampMs
        if (lastAnalysisMs > 0 && now > lastAnalysisMs) fps = 0.8 * fps + 0.2 * (1000.0 / (now - lastAnalysisMs))
        lastAnalysisMs = now
        onStateChange(before, state, report.message, now)
        if (now - lastDiagLogMs >= DIAG_LOG_INTERVAL_MS) {
            lastDiagLogMs = now
            val i = evaluation.input; val d = evaluation.diag
            // One line per second: `adb logcat -s MuacDiag` while testing on a phone.
            Log.i(DIAG_TAG, "state=${state::class.simpleName} msg=${report.message} failed=${report.failed} " +
                "tracking=${i.tracking} Y=${i.brightness?.toInt()} person=${d.personFound} visS=${d.shoulderVisibility?.fmt()} " +
                "visE=${d.elbowVisibility?.fmt()} arm=${d.armIssue ?: "OK"} lenPx=${d.armLengthPx?.toInt()}/${d.minArmLengthPx?.toInt()} " +
                "sleeve=${i.sleeveFraction?.fmt()} distMm=${i.distanceMm?.toInt()} depthPx=${d.depthReliablePixels} " +
                "card=${i.markerDetected} angle=${i.obliquityDeg?.toInt()} blur=${i.blurVariance?.toInt()} fps=${"%.1f".format(java.util.Locale.ROOT, fps)} " +
                "depthMap=${depthStats(snap.depth)} sleeveClasses=${sleeve?.lastHistogram?.joinToString(",")} mask=${sleeve?.lastMaskSize} " +
                "img=${snap.imageWidth}x${snap.imageHeight}")
        }
        _ui.update { it.copy(
            state = state,
            message = if (state is CaptureState.Capturing) GuidanceMessage.PERFECT else report.message,
            failed = report.failed,
            distanceMm = evaluation.zSurfaceMm,
            analysisFps = fps,
            captured = if (state is CaptureState.Processing) session.machine.keyframes.map { k -> k.payload.withTheta(k.thetaRad) } else emptyList(),
            input = evaluation.input,
            diag = evaluation.diag,
        ) }
    }

    private fun onStateChange(before: CaptureState, after: CaptureState, message: GuidanceMessage, nowMs: Long) {
        when {
            after is CaptureState.Capturing && before !is CaptureState.Capturing -> {
                haptics.pulse()
                announcer.reset()
                announcer.offer(GuidanceMessage.PERFECT, nowMs)?.let(speak)
            }
            after is CaptureState.Processing -> {
                haptics.pulse(2)
                Log.i(TAG, "capture done: ${session.machine.keyframes.size} keyframes")
            }
            after is CaptureState.Failed -> {
                haptics.pulse(3)
                Log.i(TAG, "capture failed: ${after.reason}")
            }
            after !is CaptureState.Capturing -> announcer.offer(message, nowMs)?.let(speak)
        }
    }

    /**
     * Sleeve fraction on the upright bitmap; the arm frame is rebuilt in upright pixels.
     * @param sensorPxPerMm scale at the arm in CPU-image pixels, null if unknown on this frame.
     */
    private fun measureSleeve(bitmap: Bitmap, s: Landmark, e: Landmark, sensorPxPerMm: Double?): Double? {
        val detector = sleeve ?: return null
        val arm = (ArmGeometry.frame(s, e, bitmap.height, config.landmarks) as? ArmFrameResult.Ok)?.frame ?: return null
        val pxPerMm = sensorPxPerMm?.let { it / config.guidance.liveDownsample }
            ?: (arm.lengthPx / config.guidance.assumedUpperArmMm)
        val halfWidth = 0.5 * config.landmarks.initialWidthFractionOfArmLength * arm.lengthPx
        return try {
            detector.clothesFraction(bitmap, arm, pxPerMm, halfWidth)
        } catch (ex: Exception) {
            Log.w(TAG, "sleeve detection failed", ex)
            null
        }
    }

    private fun detectCard(luma: FloatArray, w: Int, h: Int): Double? {
        val step = config.guidance.cardDownsample
        val sw = w / step; val sh = h / step
        val small = FloatArray(sw * sh) { i -> luma[(i / sw) * step * w + (i % sw) * step] }
        return card.detect(small, sw, sh)?.mmPerPx?.div(step)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching {
            executor.execute {
                try {
                    pose?.close()
                } catch (e: Exception) {
                    Log.w(TAG, "pose close failed", e)
                } finally {
                    pose = null
                }
                try {
                    sleeve?.close()
                } catch (e: Exception) {
                    Log.w(TAG, "sleeve close failed", e)
                } finally {
                    sleeve = null
                }
            }
        }.onFailure { Log.w(TAG, "could not enqueue detector cleanup", it) }
        executor.shutdown()
        try {
            executor.awaitTermination(500, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    /** Failure reason for the UI. */
    val failure: CaptureFailure? get() = (session.state as? CaptureState.Failed)?.reason

    /** Size, raw pixels > 0, raw pixels with confidence ≥ min, dense pixels > 0. */
    private fun depthStats(d: mr.supnum.muacscan.core.geometry.DepthMap?): String {
        if (d == null) return "none"
        val raw = d.depthMm.count { it > 0 }
        val conf = d.confidence.count { it >= config.depth.minConfidence }
        val dense = d.denseMm?.count { it > 0 }
        return "${d.width}x${d.height},raw=$raw,conf=$conf,dense=${dense ?: "none"}"
    }

    private fun Double.fmt() = "%.2f".format(java.util.Locale.ROOT, this)

    private companion object {
        const val TAG = "MuacScan"
        const val DIAG_TAG = "MuacDiag"
        const val DIAG_LOG_INTERVAL_MS = 1000L
    }
}
