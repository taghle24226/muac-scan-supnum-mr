package mr.supnum.muacscan.ar

import android.content.Context
import android.util.Log
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import kotlinx.coroutines.delay

/** Result of the first-launch compatibility check (E0). */
enum class Compatibility {
    /** ARCore with the Depth API: measurement without card. */
    DEPTH_OK,
    /** ARCore works but no depth: card mode. */
    NO_DEPTH,
    /** Phone not supported by ARCore: card mode (ARCore is still needed for poses → see DECISIONS). */
    NOT_SUPPORTED,
    /** "Google Play Services for AR" is not installed yet: it will be proposed at the first capture. */
    NOT_INSTALLED,
    UNKNOWN,
}

object ArCompatibility {
    suspend fun check(context: Context): Compatibility {
        val apk = ArCoreApk.getInstance()
        var availability = apk.checkAvailability(context)
        repeat(10) {
            if (!availability.isTransient) return@repeat
            delay(200)
            availability = apk.checkAvailability(context)
        }
        return when (availability) {
            ArCoreApk.Availability.SUPPORTED_INSTALLED -> try {
                val session = Session(context)
                try {
                    if (session.isDepthModeSupported(Config.DepthMode.RAW_DEPTH_ONLY)) Compatibility.DEPTH_OK else Compatibility.NO_DEPTH
                } finally {
                    session.close()
                }
            } catch (e: Exception) {
                Log.w("MuacScan", "compatibility session failed", e)
                Compatibility.UNKNOWN
            }
            ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD, ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED -> Compatibility.NOT_INSTALLED
            ArCoreApk.Availability.UNSUPPORTED_DEVICE_NOT_CAPABLE -> Compatibility.NOT_SUPPORTED
            else -> Compatibility.UNKNOWN
        }
    }
}
