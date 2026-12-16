package mr.supnum.muacscan.capture

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import mr.supnum.muacscan.core.capture.StandaloneCaptureSession
import mr.supnum.muacscan.core.capture.StandaloneFrame
import mr.supnum.muacscan.core.capture.StandaloneInstruction
import mr.supnum.muacscan.core.capture.StandaloneKeptView
import mr.supnum.muacscan.core.capture.StandaloneLive
import mr.supnum.muacscan.core.card.ArucoDetector
import mr.supnum.muacscan.core.card.StandaloneAruco
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.ArmFrame
import mr.supnum.muacscan.core.geometry.ArmFrameResult
import mr.supnum.muacscan.core.geometry.ArmGeometry
import mr.supnum.muacscan.core.image.ImageQuality
import mr.supnum.muacscan.core.image.Roi
import mr.supnum.muacscan.core.image.YuvConverter
import mr.supnum.muacscan.core.model.Landmark
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.vision.CameraImages
import mr.supnum.muacscan.vision.ClothingDetector
import mr.supnum.muacscan.vision.PoseEstimator
import mr.supnum.muacscan.vision.VisionModels
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Image of a kept view (sensor orientation), for MobileSAM after the capture. */
class StandaloneImage(val y: YuvConverter.Plane, val u: YuvConverter.Plane, val v: YuvConverter.Plane, val width: Int, val height: Int)

/** Everything the measurement needs once the capture is done. */
class StandaloneCapture(val views: List<StandaloneKeptView<StandaloneImage>>, val calibration: StandaloneAruco.Calibration)

data class StandaloneUi(
    val live: StandaloneLive = StandaloneLive(),
    val camera: CameraState = CameraState.Opening,
    /** Overlay in SENSOR pixels of [imageWidth] × [imageHeight]; the screen maps them (PreviewMapping). */
    val marker: List<Point2>? = null,
    val shoulder: Point2? = null,
    val elbow: Point2? = null,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    val rotation: Int = 90,
    val analysisFps: Double = 0.0,
    val visionError: Boolean = false,
    val captured: StandaloneCapture? = null,
)

/**
 * EXPERIMENTAL standalone ArUco capture (no ARCore): one analysis thread, one frame at a time (frames arriving while it
 * is busy are dropped). Per frame: marker (pure-Kotlin ArucoDetector, full resolution for sub-pixel corners) →
 * BlazePose Full on the upright, downsampled image (reference model) → light / sharpness around the arm → sleeve
 * (Selfie Multiclass, every N frames) → core [StandaloneCaptureSession]. MobileSAM is NOT run during the capture: it
 * runs after, view by view (MeasurementOrchestrator.measureStandalone), so two heavy models never run together.
 */
class StandaloneCaptureController(
    private val context: Context,
    private val config: MeasurementConfig,
    private val rotation: Int,
    private val speak: (StandaloneInstruction) -> Unit,
    private val haptics: Haptics,
    private val onFirstView: () -> Unit,
) : AutoCloseable {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "muac-standalone-analysis") }
    private val busy = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val aruco = ArucoDetector(config.card)
    private val session = StandaloneCaptureSession<StandaloneImage>(config)
    private val images = CameraImages(rotation, config.guidance.liveDownsample)
    private var pose: PoseEstimator? = null
    private var sleeve: ClothingDetector? = null
    private var lastSleeve: Double? = null
    private var analysed = 0L
    private var lastMs = 0L
    private var fps = 0.0
    private var lastInstruction: StandaloneInstruction? = null
    private var lastSpokenMs = Long.MIN_VALUE / 2
    @Volatile private var resetRequested = false

    private val _ui = MutableStateFlow(StandaloneUi(rotation = rotation, live = StandaloneLive(targetViews = config.standalone.targetViews,
        targetCoverageDeg = config.standalone.targetCoverageDeg)))
    val ui: StateFlow<StandaloneUi> = _ui

    init {
        executor.execute {
            try {
                pose = VisionModels.pose(context, VisionModels.reference.pose, config.guidance)
                sleeve = VisionModels.clothing(context, VisionModels.reference.clothing, config.quality)
            } catch (e: Exception) {
                Log.e(TAG, "vision models could not be loaded", e)
                _ui.update { it.copy(visionError = true) }
            }
        }
    }

    /** Camera thread: should the next frame be copied? */
    fun wantsFrame(): Boolean = !closed.get() && !busy.get() && _ui.value.captured == null

    fun onFrame(f: CameraFrame) {
        if (!busy.compareAndSet(false, true)) return
        try {
            executor.execute {
                try { analyse(f) } catch (e: Exception) { Log.e(TAG, "analysis failed", e) } finally { busy.set(false) }
            }
        } catch (_: RejectedExecutionException) {
            busy.set(false)
        }
    }

    fun onCameraState(s: CameraState) {
        _ui.update { it.copy(camera = s) }
        if (s is CameraState.Disconnected || s is CameraState.Error) {
            runCatching { executor.execute { _ui.update { it.copy(live = session.interrupt(), marker = null, shoulder = null, elbow = null) } } }
        }
    }

    /** "Recommencer": every kept view is dropped. */
    fun restart() { resetRequested = true; _ui.update { it.copy(captured = null) } }

    private fun analyse(f: CameraFrame) {
        if (closed.get()) return
        if (resetRequested) {
            resetRequested = false
            session.reset(); lastSleeve = null; lastInstruction = null
        }
        val w = f.width; val h = f.height
        val luma = FloatArray(w * h)
        for (r in 0 until h) for (c in 0 until w) luma[r * w + c] = (f.y.data[r * f.y.rowStride + c * f.y.pixelStride].toInt() and 0xFF).toFloat()
        val marker = aruco.detect(luma, w, h).firstOrNull { it.id == config.card.markerId }?.corners

        var shoulder: Landmark? = null
        var elbow: Landmark? = null
        var bitmap: Bitmap? = null
        val detector = pose
        var upArm: Pair<Landmark, Landmark>? = null
        if (detector != null) {
            bitmap = CameraImages.toBitmap(images.upright(f.y, f.u, f.v, w, h))
            detector.detect(bitmap)?.let { a ->
                upArm = a.shoulder to a.elbow
                shoulder = images.toSource(a.shoulder, w, h)
                elbow = images.toSource(a.elbow, w, h)
            }
        }
        val s = shoulder; val e = elbow
        val arm = if (s != null && e != null) (ArmGeometry.frame(s, e, h, config.landmarks) as? ArmFrameResult.Ok)?.frame else null
        var brightness: Double? = null
        var blur: Double? = null
        if (arm != null) {
            val roi = armRoi(arm, 0.5 * config.landmarks.initialWidthFractionOfArmLength * arm.lengthPx)
            brightness = ImageQuality.meanBrightness(luma, w, h, roi)
            blur = ImageQuality.laplacianVariance(luma, w, h, roi)
        }
        val ua = upArm
        if (bitmap != null && ua != null && analysed % config.guidance.sleeveEveryNFrames == 0L) {
            lastSleeve = measureSleeve(bitmap, ua.first, ua.second)
        }
        bitmap?.recycle()
        analysed++
        val before = session.views.size
        val live = session.onFrame(StandaloneFrame(f.timestampMs, w, h, f.calibration, marker, s, e, brightness, blur, lastSleeve)) {
            StandaloneImage(f.y, f.u, f.v, w, h)
        }
        if (before == 0 && session.views.size == 1) onFirstView()
        if (session.views.size > before) haptics.pulse()
        val now = f.timestampMs
        if (lastMs > 0 && now > lastMs) fps = 0.8 * fps + 0.2 * (1000.0 / (now - lastMs))
        lastMs = now
        announce(live.instruction, now)
        val captured = if (live.done) session.sessionCalibration?.let { StandaloneCapture(session.views.toList(), it) } else null
        if (live.done || live.failure != null) haptics.pulse(if (live.done) 2 else 3)
        _ui.update { it.copy(live = live, marker = marker, shoulder = s?.point, elbow = e?.point, imageWidth = w, imageHeight = h,
            analysisFps = fps, captured = captured ?: it.captured) }
    }

    private fun announce(i: StandaloneInstruction, nowMs: Long) {
        val g = config.guidance
        if (nowMs - lastSpokenMs < g.minAudioIntervalMs) return
        if (i == lastInstruction && nowMs - lastSpokenMs < g.repeatSameMessageMs) return
        lastInstruction = i; lastSpokenMs = nowMs
        speak(i)
    }

    private fun measureSleeve(bitmap: Bitmap, s: Landmark, e: Landmark): Double? {
        val detector = sleeve ?: return null
        val arm = (ArmGeometry.frame(s, e, bitmap.height, config.landmarks) as? ArmFrameResult.Ok)?.frame ?: return null
        val pxPerMm = arm.lengthPx / config.guidance.assumedUpperArmMm // band size only; no scale is assumed for the measurement
        return try {
            detector.clothesFraction(bitmap, arm, pxPerMm, 0.5 * config.landmarks.initialWidthFractionOfArmLength * arm.lengthPx)
        } catch (ex: Exception) {
            Log.w(TAG, "sleeve detection failed", ex); null
        }
    }

    private fun armRoi(arm: ArmFrame, halfAcross: Double): Roi {
        val ex = abs(arm.normal.x) * halfAcross
        val ey = abs(arm.normal.y) * halfAcross
        return Roi((min(arm.shoulder.x, arm.elbow.x) - ex).toInt(), (min(arm.shoulder.y, arm.elbow.y) - ey).toInt(),
            (max(arm.shoulder.x, arm.elbow.x) + ex).toInt() + 1, (max(arm.shoulder.y, arm.elbow.y) + ey).toInt() + 1)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching {
            executor.execute {
                runCatching { pose?.close() }; pose = null
                runCatching { sleeve?.close() }; sleeve = null
            }
        }
        executor.shutdown()
        try { executor.awaitTermination(500, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
    }

    private companion object { const val TAG = "MuacStandalone" }
}
