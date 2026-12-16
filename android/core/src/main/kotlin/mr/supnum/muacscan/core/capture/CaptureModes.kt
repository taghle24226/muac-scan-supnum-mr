package mr.supnum.muacscan.core.capture

import mr.supnum.muacscan.core.model.MeasurementMode

/** State of the camera's factory calibration, as read from the phone (never estimated or assumed). */
enum class CalibrationStatus {
    /** Focal lengths, principal point and lens distortion are provided by the phone and usable. */
    AVAILABLE,
    /** Not read yet (camera not opened). */
    NOT_CHECKED,
    /** The phone does not publish its focal lengths / principal point. */
    NO_INTRINSICS,
    /** The phone does not publish its lens distortion. */
    NO_DISTORTION,
    /** The phone always corrects the distortion itself and does not say how: the published model no longer applies. */
    DISTORTION_CORRECTION_FORCED,
    /** Calibration with a skew the model cannot represent. */
    SKEWED,
    /** iOS: the lens table cannot be converted to the model precisely enough. */
    CONVERSION_IMPRECISE,
    /** No back camera. */
    NO_CAMERA,
}

/** What the phone can do, as detected (null = not known yet). */
data class DeviceCapabilities(
    /** ARCore (Android) / ARKit world tracking (iOS) supported and installed. */
    val arSupported: Boolean?,
    /** Depth from ARCore / ARKit (LiDAR or ARCore Depth API). */
    val arDepth: Boolean?,
    val calibration: CalibrationStatus,
    /** MobileSAM can run (ONNX Runtime present, models loaded). */
    val segmentation: Boolean,
)

/** Why a capture mode cannot be used on this phone. */
enum class ModeUnavailable {
    AR_NOT_SUPPORTED,
    AR_NOT_CHECKED,
    NO_DEPTH,
    DEPTH_NOT_CHECKED,
    NO_CAMERA,
    CALIBRATION_NOT_CHECKED,
    NO_FACTORY_INTRINSICS,
    NO_FACTORY_DISTORTION,
    DISTORTION_CORRECTION_FORCED,
    CALIBRATION_SKEWED,
    DISTORTION_CONVERSION_IMPRECISE,
    SEGMENTATION_MISSING,
}

data class ModeOption(val mode: MeasurementMode, val reasons: List<ModeUnavailable>) {
    val available: Boolean get() = reasons.isEmpty()
}

/** User preference. AUTO never selects the experimental standalone mode: it must be chosen explicitly. */
enum class ModeChoice { AUTO, CARD, STANDALONE_ARUCO }

/**
 * The three capture modes and why each one is or is not usable (pure logic, tested on both platforms).
 * The choice is made BEFORE the capture; no capture ever switches to another method.
 */
object CaptureModes {
    fun options(c: DeviceCapabilities): List<ModeOption> {
        val seg = if (c.segmentation) emptyList() else listOf(ModeUnavailable.SEGMENTATION_MISSING)
        val ar = when (c.arSupported) {
            true -> emptyList()
            false -> listOf(ModeUnavailable.AR_NOT_SUPPORTED)
            null -> listOf(ModeUnavailable.AR_NOT_CHECKED)
        }
        val depth = when {
            c.arSupported == false -> emptyList()
            c.arDepth == true -> emptyList()
            c.arDepth == false -> listOf(ModeUnavailable.NO_DEPTH)
            else -> listOf(ModeUnavailable.DEPTH_NOT_CHECKED)
        }
        val calibration = when (c.calibration) {
            CalibrationStatus.AVAILABLE -> emptyList()
            CalibrationStatus.NOT_CHECKED -> listOf(ModeUnavailable.CALIBRATION_NOT_CHECKED)
            CalibrationStatus.NO_INTRINSICS -> listOf(ModeUnavailable.NO_FACTORY_INTRINSICS)
            CalibrationStatus.NO_DISTORTION -> listOf(ModeUnavailable.NO_FACTORY_DISTORTION)
            CalibrationStatus.DISTORTION_CORRECTION_FORCED -> listOf(ModeUnavailable.DISTORTION_CORRECTION_FORCED)
            CalibrationStatus.SKEWED -> listOf(ModeUnavailable.CALIBRATION_SKEWED)
            CalibrationStatus.CONVERSION_IMPRECISE -> listOf(ModeUnavailable.DISTORTION_CONVERSION_IMPRECISE)
            CalibrationStatus.NO_CAMERA -> listOf(ModeUnavailable.NO_CAMERA)
        }
        return listOf(
            ModeOption(MeasurementMode.ARCORE, ar + depth + seg),
            ModeOption(MeasurementMode.CARD, ar + seg),
            ModeOption(MeasurementMode.STANDALONE_ARUCO, calibration + seg),
        )
    }

    /**
     * Mode used for the next capture, or null when the chosen mode is unavailable (the screen then explains why;
     * nothing else is tried). AUTO: AR depth when available, otherwise AR + card. Never the standalone mode.
     */
    fun resolve(choice: ModeChoice, options: List<ModeOption>): MeasurementMode? {
        fun ok(m: MeasurementMode) = options.firstOrNull { it.mode == m }?.available == true
        return when (choice) {
            ModeChoice.AUTO -> when {
                ok(MeasurementMode.ARCORE) -> MeasurementMode.ARCORE
                ok(MeasurementMode.CARD) -> MeasurementMode.CARD
                else -> null
            }
            ModeChoice.CARD -> MeasurementMode.CARD.takeIf(::ok)
            ModeChoice.STANDALONE_ARUCO -> MeasurementMode.STANDALONE_ARUCO.takeIf(::ok)
        }
    }
}
