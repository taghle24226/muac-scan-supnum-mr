package mr.supnum.muacscan.ui.common

import android.content.Context
import com.google.ar.core.ArCoreApk
import mr.supnum.muacscan.R
import mr.supnum.muacscan.capture.StandaloneCameraInfo
import mr.supnum.muacscan.core.capture.CalibrationStatus
import mr.supnum.muacscan.core.capture.CaptureModes
import mr.supnum.muacscan.core.capture.DeviceCapabilities
import mr.supnum.muacscan.core.capture.ModeOption
import mr.supnum.muacscan.core.capture.ModeUnavailable
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.vision.ModelAssets

fun modeNameText(m: MeasurementMode): Int = when (m) {
    MeasurementMode.ARCORE -> R.string.mode_name_arcore
    MeasurementMode.CARD -> R.string.mode_name_card
    MeasurementMode.STANDALONE_ARUCO -> R.string.mode_name_standalone
}

fun modeReasonText(r: ModeUnavailable): Int = when (r) {
    ModeUnavailable.AR_NOT_SUPPORTED -> R.string.mode_reason_ar_not_supported
    ModeUnavailable.AR_NOT_CHECKED -> R.string.mode_reason_ar_not_checked
    ModeUnavailable.NO_DEPTH -> R.string.mode_reason_no_depth
    ModeUnavailable.DEPTH_NOT_CHECKED -> R.string.mode_reason_depth_not_checked
    ModeUnavailable.NO_CAMERA -> R.string.mode_reason_no_camera
    ModeUnavailable.CALIBRATION_NOT_CHECKED -> R.string.mode_reason_calibration_not_checked
    ModeUnavailable.NO_FACTORY_INTRINSICS -> R.string.mode_reason_no_intrinsics
    ModeUnavailable.NO_FACTORY_DISTORTION -> R.string.mode_reason_no_distortion
    ModeUnavailable.DISTORTION_CORRECTION_FORCED -> R.string.mode_reason_correction_forced
    ModeUnavailable.CALIBRATION_SKEWED -> R.string.mode_reason_skewed
    ModeUnavailable.DISTORTION_CONVERSION_IMPRECISE -> R.string.mode_reason_conversion
    ModeUnavailable.SEGMENTATION_MISSING -> R.string.mode_reason_segmentation
}

fun calibrationReasonText(s: CalibrationStatus): Int =
    CaptureModes.options(DeviceCapabilities(true, true, s, true)).first { it.mode == MeasurementMode.STANDALONE_ARUCO }
        .reasons.firstOrNull()?.let(::modeReasonText) ?: R.string.mode_available

/**
 * What this phone can do, read from the phone itself: ARCore availability (no network call, no install), depth as
 * found by the first AR session, the camera's factory calibration, the MobileSAM model files.
 */
fun detectModes(context: Context, depthSupported: Boolean?): List<ModeOption> {
    val ar = try {
        when (val a = ArCoreApk.getInstance().checkAvailability(context)) {
            ArCoreApk.Availability.UNSUPPORTED_DEVICE_NOT_CAPABLE -> false
            else -> if (a.isSupported) true else null
        }
    } catch (e: Exception) { null }
    val calibration = StandaloneCameraInfo.probe(context, MeasurementConfig.DEFAULT.standalone).status
    val sam = runCatching { context.assets.open(ModelAssets.SAM_ENCODER).close(); context.assets.open(ModelAssets.SAM_DECODER).close() }.isSuccess
    return CaptureModes.options(DeviceCapabilities(ar, if (ar == false) null else depthSupported, calibration, sam))
}
