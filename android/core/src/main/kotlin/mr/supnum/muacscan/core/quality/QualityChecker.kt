package mr.supnum.muacscan.core.quality

import mr.supnum.muacscan.core.capture.ArmIssue
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.QualityFlags

/**
 * Live guidance messages, in priority order (§2.2). Only the first failing one is shown.
 * The UI maps each value to a string resource and an audio file (docs/AUDIO_MESSAGES.md).
 */
enum class GuidanceMessage {
    NOT_TRACKING,
    MORE_LIGHT,
    GO_TO_SHADE,
    SHOW_LEFT_ARM,
    /** The right arm is in view, not the left one. */
    WRONG_ARM,
    /** Left elbow hidden or out of frame. */
    SHOW_ELBOW,
    /** Left shoulder hidden or out of frame. */
    SHOW_SHOULDER,
    UNCOVER_ARM,
    NO_DEPTH,
    SHOW_CARD,
    MOVE_CLOSER,
    MOVE_BACK,
    FACE_ARM,
    HOLD_STILL,
    PERFECT,
}

enum class QualityCheck { TRACKING, BRIGHTNESS, ARM_VISIBLE, SLEEVE, DISTANCE, CARD, ANGLE, BLUR }

/**
 * Measurements of one live frame. Null means "not measured on this frame" and is treated as a
 * failed check when the check is required (we never assume a value is fine).
 */
data class LiveFrameInput(
    val tracking: Boolean,
    val brightness: Double?,
    val armDetected: Boolean,
    val sleeveFraction: Double?,
    /** Camera to arm-surface distance (mm); ARCore mode only. */
    val distanceMm: Double?,
    val obliquityDeg: Double?,
    val blurVariance: Double?,
    /** Card mode only: true when the ArUco marker is detected. */
    val markerDetected: Boolean = false,
    /** Why the left arm was not accepted (precise message), null when unknown or accepted. */
    val armProblem: ArmIssue? = null,
)

data class QualityReport(
    val message: GuidanceMessage,
    val failed: Set<QualityCheck>,
) {
    val allGreen: Boolean get() = failed.isEmpty()

    fun toFlags() = QualityFlags(
        blurOk = QualityCheck.BLUR !in failed,
        brightnessOk = QualityCheck.BRIGHTNESS !in failed,
        distanceOk = QualityCheck.DISTANCE !in failed && QualityCheck.CARD !in failed,
        angleOk = QualityCheck.ANGLE !in failed,
        sleeveOk = QualityCheck.SLEEVE !in failed,
    )
}

/** Implements every check of §5.6 and the message priority of §2.2. */
class QualityChecker(private val config: MeasurementConfig) {
    private val q = config.quality

    fun evaluate(input: LiveFrameInput, mode: MeasurementMode): QualityReport {
        val failed = linkedSetOf<QualityCheck>()
        val messages = ArrayList<GuidanceMessage>()

        // 1. Tracking — mandatory in both modes (poses are needed for view angles).
        if (!input.tracking) {
            failed += QualityCheck.TRACKING
            messages += GuidanceMessage.NOT_TRACKING
        }
        // 2. Brightness.
        val y = input.brightness
        if (y == null || y < q.minBrightness) {
            failed += QualityCheck.BRIGHTNESS
            messages += GuidanceMessage.MORE_LIGHT
        } else if (y > q.maxBrightness) {
            failed += QualityCheck.BRIGHTNESS
            messages += GuidanceMessage.GO_TO_SHADE
        }
        // 3. Arm landmarks.
        if (!input.armDetected) {
            failed += QualityCheck.ARM_VISIBLE
            messages += when (input.armProblem) {
                ArmIssue.WRONG_ARM -> GuidanceMessage.WRONG_ARM
                ArmIssue.ELBOW_HIDDEN -> GuidanceMessage.SHOW_ELBOW
                ArmIssue.SHOULDER_HIDDEN -> GuidanceMessage.SHOW_SHOULDER
                // Arm too small in the image = too far.
                ArmIssue.TOO_SHORT -> GuidanceMessage.MOVE_CLOSER
                else -> GuidanceMessage.SHOW_LEFT_ARM
            }
        } else {
            // 4. Sleeve (only meaningful once the arm is located).
            val s = input.sleeveFraction
            if (s == null || s >= q.maxSleeveFraction) {
                failed += QualityCheck.SLEEVE
                messages += GuidanceMessage.UNCOVER_ARM
            }
            // 5. Distance (ARCore) or marker presence (card).
            when (mode) {
                MeasurementMode.ARCORE -> {
                    val d = input.distanceMm
                    when {
                        d == null -> { failed += QualityCheck.DISTANCE; messages += GuidanceMessage.NO_DEPTH }
                        d > q.maxDistanceMm -> { failed += QualityCheck.DISTANCE; messages += GuidanceMessage.MOVE_CLOSER }
                        d < q.minDistanceMm -> { failed += QualityCheck.DISTANCE; messages += GuidanceMessage.MOVE_BACK }
                    }
                }
                // Standalone ArUco is checked by StandaloneCaptureSession; here the marker is required as in card mode.
                MeasurementMode.CARD, MeasurementMode.STANDALONE_ARUCO -> if (!input.markerDetected) {
                    failed += QualityCheck.CARD
                    messages += GuidanceMessage.SHOW_CARD
                }
            }
            // 6. Angle.
            val a = input.obliquityDeg
            if (a == null || a >= q.maxObliquityDeg) {
                failed += QualityCheck.ANGLE
                messages += GuidanceMessage.FACE_ARM
            }
        }
        // 7. Blur.
        val b = input.blurVariance
        if (b == null || b <= q.minBlurVariance) {
            failed += QualityCheck.BLUR
            messages += GuidanceMessage.HOLD_STILL
        }
        val message = messages.minByOrNull { it.ordinal } ?: GuidanceMessage.PERFECT
        return QualityReport(message, failed)
    }

    /** Keyframe-level depth check (§5.4): enough confident depth pixels in the mask. */
    fun depthOk(reliablePixels: Int): Boolean = reliablePixels >= config.depth.minReliablePixels

    /** Result-level consistency check (§5.6). */
    fun fitConsistent(rmsResidualMm: Double): Boolean = rmsResidualMm < q.maxFitResidualMm
}
