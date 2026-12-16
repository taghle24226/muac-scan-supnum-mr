package mr.supnum.muacscan.capture

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.Surface
import mr.supnum.muacscan.core.capture.CalibrationStatus
import mr.supnum.muacscan.core.card.CameraCalibration
import mr.supnum.muacscan.core.card.StandaloneAruco
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.image.YuvConverter
import java.util.concurrent.Executor
import kotlin.math.abs

/**
 * What the back camera publishes for the EXPERIMENTAL standalone ArUco mode (read once, no camera opened).
 * [status] says whether the mode can be offered; every value comes from CameraCharacteristics, nothing is assumed.
 */
class StandaloneCameraInfo(
    val cameraId: String?,
    val sensorOrientation: Int,
    val status: CalibrationStatus,
    /** fx, fy, cx, cy, skew for the pre-correction active array (Android 9+). */
    val intrinsics: DoubleArray?,
    /** k1, k2, k3, p1, p2 (LENS_DISTORTION, Android 9+). */
    val distortion: DoubleArray?,
    /** DISTORTION_CORRECTION_MODE_OFF can be requested (or the phone never corrects). */
    val correctionCanBeOff: Boolean,
    val refWidth: Int,
    val refHeight: Int,
    val analysisSize: Size?,
    val previewSize: Size?,
) {
    companion object {
        private const val TAG = "MuacStandalone"

        fun probe(context: Context, cfg: MeasurementConfig.Standalone): StandaloneCameraInfo {
            val none = StandaloneCameraInfo(null, 90, CalibrationStatus.NO_CAMERA, null, null, false, 0, 0, null, null)
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return none
            val id = try {
                manager.cameraIdList.firstOrNull { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
            } catch (e: Exception) {
                Log.w(TAG, "camera list unavailable", e); null
            } ?: return none
            val ch = manager.getCameraCharacteristics(id)
            val orientation = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                // Before Android 9 the calibration keys use another coordinate system and distortion model.
                return StandaloneCameraInfo(id, orientation, CalibrationStatus.NO_INTRINSICS, null, null, false, 0, 0, null, null)
            }
            val ref = ch.get(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE)
            val intr = ch.get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION)?.map { it.toDouble() }?.toDoubleArray()
            val dist = ch.get(CameraCharacteristics.LENS_DISTORTION)?.map { it.toDouble() }?.toDoubleArray()
            val modes = ch.get(CameraCharacteristics.DISTORTION_CORRECTION_AVAILABLE_MODES)
            val canOff = modes == null || modes.isEmpty() || CameraMetadata.DISTORTION_CORRECTION_MODE_OFF in modes
            val refW = ref?.width() ?: 0
            val refH = ref?.height() ?: 0
            val yuv = map?.getOutputSizes(ImageFormat.YUV_420_888)?.toList().orEmpty()
            val analysis = pickSize(yuv, refW, refH, cfg.maxAnalysisWidthPx)
            val preview = analysis?.let { a -> pickSize(map?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty(), a.width, a.height, 1920) }
            if (ref == null || analysis == null) {
                return StandaloneCameraInfo(id, orientation, CalibrationStatus.NO_INTRINSICS, intr, dist, canOff, refW, refH, analysis, preview)
            }
            val read = CameraCalibration.fromPhone(intr, dist, !canOff, refW, refH, analysis.width, analysis.height, cfg)
            return StandaloneCameraInfo(id, orientation, read.status, intr, dist, canOff, refW, refH, analysis, preview)
        }

        /** Largest size not wider than [maxWidth], with the reference aspect ratio when the phone offers one. */
        internal fun pickSize(sizes: List<Size>, refW: Int, refH: Int, maxWidth: Int): Size? {
            val fitting = sizes.filter { it.width <= maxWidth }
            if (fitting.isEmpty()) return null
            val sameAspect = if (refW > 0 && refH > 0) fitting.filter { abs(it.width.toDouble() / it.height - refW.toDouble() / refH) < 0.01 } else emptyList()
            return (sameAspect.ifEmpty { fitting }).maxByOrNull { it.width.toLong() * it.height }
        }
    }
}

/** One analysed camera image (sensor orientation) with the calibration published for THIS frame. */
class CameraFrame(
    val y: YuvConverter.Plane,
    val u: YuvConverter.Plane,
    val v: YuvConverter.Plane,
    val width: Int,
    val height: Int,
    val timestampMs: Long,
    val calibration: StandaloneAruco.Calibration?,
)

sealed interface CameraState {
    data object Opening : CameraState
    data object Running : CameraState
    /** Another app took the camera, the screen turned off… The capture restarts from zero. */
    data object Disconnected : CameraState
    data class Error(val code: Int) : CameraState
}

/**
 * Camera2 back camera without ARCore, for the EXPERIMENTAL standalone ArUco capture: a preview stream and a YUV
 * stream for the analysis, lens distortion correction OFF (the published model applies to raw images), video and
 * optical stabilisation OFF when the phone allows it (they move the image relative to the calibration).
 * The calibration of each frame is read from its capture result when the phone publishes it per frame
 * (focus changes it), otherwise from the static characteristics.
 * [onFrame] is called on the camera thread with copied planes only when [wantFrame] returns true (the analysis is
 * free): frames are dropped, never queued, so memory stays bounded.
 */
class StandaloneCamera(
    private val context: Context,
    private val info: StandaloneCameraInfo,
    private val cfg: MeasurementConfig.Standalone,
    private val wantFrame: () -> Boolean,
    private val onFrame: (CameraFrame) -> Unit,
    private val onState: (CameraState) -> Unit,
) : AutoCloseable {
    private val thread = HandlerThread("muac-standalone-camera").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var previewRequest: CaptureRequest.Builder? = null
    @Volatile private var closed = false
    private val perFrame = object : LinkedHashMap<Long, Pair<DoubleArray?, DoubleArray?>>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Pair<DoubleArray?, DoubleArray?>>?) = size > 16
    }

    @SuppressLint("MissingPermission") // the route asks for the camera permission before showing the screen
    fun open(preview: Surface) {
        val id = info.cameraId ?: return onState(CameraState.Error(-1))
        val size = info.analysisSize ?: return onState(CameraState.Error(-2))
        onState(CameraState.Opening)
        val r = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 3)
        reader = r
        r.setOnImageAvailableListener({ rd -> onImage(rd) }, handler)
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        try {
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (closed) { camera.close(); return }
                    device = camera
                    startSession(camera, preview, r)
                }
                override fun onDisconnected(camera: CameraDevice) { camera.close(); device = null; onState(CameraState.Disconnected) }
                override fun onError(camera: CameraDevice, error: Int) { camera.close(); device = null; onState(CameraState.Error(error)) }
            }, handler)
        } catch (e: Exception) {
            Log.w(TAG, "camera open failed", e)
            onState(CameraState.Error(-3))
        }
    }

    private fun startSession(camera: CameraDevice, preview: Surface, r: ImageReader) {
        val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(preview)
            addTarget(r.surface)
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
            set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && info.correctionCanBeOff) {
                set(CaptureRequest.DISTORTION_CORRECTION_MODE, CaptureRequest.DISTORTION_CORRECTION_MODE_OFF)
            }
        }
        previewRequest = builder
        val callback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(s: CameraCaptureSession) {
                if (closed) { s.close(); return }
                session = s
                try {
                    s.setRepeatingRequest(builder.build(), results, handler)
                    onState(CameraState.Running)
                } catch (e: Exception) {
                    Log.w(TAG, "repeating request failed", e); onState(CameraState.Error(-4))
                }
            }
            override fun onConfigureFailed(s: CameraCaptureSession) { onState(CameraState.Error(-5)) }
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                camera.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                    listOf(OutputConfiguration(preview), OutputConfiguration(r.surface)), executor, callback))
            } else {
                @Suppress("DEPRECATION")
                camera.createCaptureSession(listOf(preview, r.surface), callback, handler)
            }
        } catch (e: Exception) {
            Log.w(TAG, "session failed", e); onState(CameraState.Error(-6))
        }
    }

    private val results = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(s: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
            val ts = result.get(CaptureResult.SENSOR_TIMESTAMP) ?: return
            val intr = result.get(CaptureResult.LENS_INTRINSIC_CALIBRATION)?.map { it.toDouble() }?.toDoubleArray()
            val dist = result.get(CaptureResult.LENS_DISTORTION)?.map { it.toDouble() }?.toDoubleArray()
            synchronized(perFrame) { perFrame[ts] = intr to dist }
        }
    }

    /** Locks the focus once the first view is kept, so the focal length stops changing between views. */
    fun lockFocus() {
        handler.post {
            val s = session ?: return@post
            val b = previewRequest ?: return@post
            try {
                b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
                b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
                s.capture(b.build(), results, handler)
                b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE)
                s.setRepeatingRequest(b.build(), results, handler)
            } catch (e: Exception) {
                Log.w(TAG, "focus lock failed", e)
            }
        }
    }

    private fun onImage(r: ImageReader) {
        val img = try { r.acquireLatestImage() } catch (e: IllegalStateException) { null } ?: return
        img.use {
            if (closed || !wantFrame()) return
            val (intrFrame, distFrame) = synchronized(perFrame) { perFrame[it.timestamp] } ?: (null to null)
            val read = CameraCalibration.fromPhone(intrFrame ?: info.intrinsics, distFrame ?: info.distortion, !info.correctionCanBeOff,
                info.refWidth, info.refHeight, it.width, it.height, cfg)
            onFrame(CameraFrame(copy(it.planes[0]), copy(it.planes[1]), copy(it.planes[2]), it.width, it.height,
                it.timestamp / 1_000_000, read.calibration))
        }
    }

    private fun copy(p: android.media.Image.Plane): YuvConverter.Plane {
        val buf = p.buffer.duplicate()
        buf.rewind()
        val bytes = ByteArray(buf.remaining())
        buf.get(bytes)
        return YuvConverter.Plane(bytes, p.rowStride, p.pixelStride)
    }

    override fun close() {
        if (closed) return
        closed = true
        handler.post {
            runCatching { session?.close() }
            runCatching { device?.close() }
            runCatching { reader?.close() }
            session = null; device = null; reader = null
            thread.quitSafely()
        }
    }

    private companion object {
        const val TAG = "MuacStandalone"
    }
}
