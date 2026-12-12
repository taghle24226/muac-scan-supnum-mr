package mr.supnum.muacscan.ar

import android.app.Activity
import android.util.Log
import com.google.ar.core.ArCoreApk
import com.google.ar.core.CameraConfig
import com.google.ar.core.CameraConfigFilter
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

sealed interface ArStatus {
    data object Idle : ArStatus
    /** ARCore (Google Play Services for AR) is being installed or updated. */
    data object Installing : ArStatus
    /** ARCore cannot run on this phone at all → card mode (§2.5). */
    data object Unsupported : ArStatus
    data class Running(val depthSupported: Boolean, val cpuImageWidth: Int, val cpuImageHeight: Int) : ArStatus
    data class Error(val detail: String) : ArStatus
}

/**
 * Owns the ARCore [Session] for one screen (T1.2, T4.1). Created when the AR screen appears and
 * closed when it leaves, so the camera and ARCore are stopped as soon as possible (§3 battery).
 * Call [resume]/[pause] from the host lifecycle, on the main thread.
 */
class ArSessionController(private val minCpuImageWidth: Int) {
    private val _status = MutableStateFlow<ArStatus>(ArStatus.Idle)
    val status: StateFlow<ArStatus> = _status

    private val sessionLock = Any()
    private var session: Session? = null
    private var resumed = false

    fun <T> withSession(block: (Session) -> T): T? = synchronized(sessionLock) {
        if (resumed) session?.let(block) else null
    }

    private var installRequested = false

    fun resume(activity: Activity): Unit = synchronized(sessionLock) {
        if (session == null) {
            try {
                when (ArCoreApk.getInstance().requestInstall(activity, !installRequested)) {
                    ArCoreApk.InstallStatus.INSTALL_REQUESTED -> {
                        installRequested = true
                        _status.value = ArStatus.Installing
                        return
                    }
                    ArCoreApk.InstallStatus.INSTALLED -> Unit
                }
                session = createSession(activity)
            } catch (e: UnavailableException) {
                Log.w(TAG, "ARCore unavailable", e)
                _status.value = ArStatus.Unsupported
                return
            } catch (e: Exception) {
                Log.e(TAG, "ARCore session creation failed", e)
                _status.value = ArStatus.Error(e.javaClass.simpleName)
                return
            }
        }
        try {
            session?.resume()
            resumed = true
        } catch (e: CameraNotAvailableException) {
            Log.e(TAG, "camera not available", e)
            _status.value = ArStatus.Error("CameraNotAvailable")
            close()
        } catch (e: Exception) {
            Log.w(TAG, "session resume failed", e)
            _status.value = ArStatus.Error(e.javaClass.simpleName)
            close()
        }
    }

    fun pause(): Unit = synchronized(sessionLock) {
        resumed = false
        try {
            session?.pause()
        } catch (e: Exception) {
            Log.w(TAG, "session pause failed", e)
        }
    }

    fun close(): Unit = synchronized(sessionLock) {
        resumed = false
        try {
            session?.close()
        } catch (e: Exception) {
            Log.w(TAG, "session close failed", e)
        } finally {
            session = null
        }
    }

    private fun createSession(activity: Activity): Session {
        val s = Session(activity)
        val filter = CameraConfigFilter(s).setFacingDirection(CameraConfig.FacingDirection.BACK)
        val configs = s.getSupportedCameraConfigs(filter)
        val index = chooseCameraConfigIndex(configs.map { it.imageSize.width to it.imageSize.height }, minCpuImageWidth)
        if (index >= 0) s.cameraConfig = configs[index]

        val depthSupported = s.isDepthModeSupported(Config.DepthMode.RAW_DEPTH_ONLY)
        // AUTOMATIC gives both the raw depth (+ confidence) and the smoothed full depth: the raw depth
        // alone is too sparse when the phone is held still on a thin child arm (see DECISIONS).
        val automatic = s.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
        val config = Config(s).apply {
            depthMode = when {
                automatic -> Config.DepthMode.AUTOMATIC
                depthSupported -> Config.DepthMode.RAW_DEPTH_ONLY
                else -> Config.DepthMode.DISABLED
            }
            focusMode = Config.FocusMode.AUTO
            updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
        }
        s.configure(config)
        val size = s.cameraConfig.imageSize
        Log.i(TAG, "ARCore session: cpu image ${size.width}x${size.height}, raw depth=$depthSupported, depth mode=${config.depthMode}")
        _status.value = ArStatus.Running(depthSupported, size.width, size.height)
        return s
    }

    companion object {
        private const val TAG = "MuacScan"

        /** Prefer a depth-compatible 4:3 size meeting [minWidth], then any eligible size, then the widest. */
        internal fun chooseCameraConfigIndex(sizes: List<Pair<Int, Int>>, minWidth: Int): Int {
            val eligible = sizes.withIndex().filter { it.value.first >= minWidth }
            val fourThree = eligible.filter { (_, size) -> kotlin.math.abs(size.first * 3 - size.second * 4) <= 16 }
            return fourThree.minByOrNull { it.value.first }?.index
                ?: eligible.minByOrNull { it.value.first }?.index
                ?: sizes.indices.maxByOrNull { sizes[it].first } ?: -1
        }
    }
}
