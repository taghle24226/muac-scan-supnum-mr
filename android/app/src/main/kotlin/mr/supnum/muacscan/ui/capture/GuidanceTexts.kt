package mr.supnum.muacscan.ui.capture

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import mr.supnum.muacscan.R
import mr.supnum.muacscan.core.capture.CaptureFailure
import mr.supnum.muacscan.core.quality.GuidanceMessage

/** Text and pictogram of each guidance message (§2.2). Vector pictograms replace the emoji in T6.4. */
object GuidanceTexts {
    @StringRes
    fun text(m: GuidanceMessage): Int = when (m) {
        GuidanceMessage.NOT_TRACKING -> R.string.guidance_not_tracking
        GuidanceMessage.MORE_LIGHT -> R.string.guidance_more_light
        GuidanceMessage.GO_TO_SHADE -> R.string.guidance_go_to_shade
        GuidanceMessage.SHOW_LEFT_ARM -> R.string.guidance_show_left_arm
        GuidanceMessage.WRONG_ARM -> R.string.guidance_wrong_arm
        GuidanceMessage.SHOW_ELBOW -> R.string.guidance_show_elbow
        GuidanceMessage.SHOW_SHOULDER -> R.string.guidance_show_shoulder
        GuidanceMessage.UNCOVER_ARM -> R.string.guidance_uncover_arm
        GuidanceMessage.NO_DEPTH -> R.string.guidance_no_depth
        GuidanceMessage.SHOW_CARD -> R.string.guidance_show_card
        GuidanceMessage.MOVE_CLOSER -> R.string.guidance_move_closer
        GuidanceMessage.MOVE_BACK -> R.string.guidance_move_back
        GuidanceMessage.FACE_ARM -> R.string.guidance_face_arm
        GuidanceMessage.HOLD_STILL -> R.string.guidance_hold_still
        GuidanceMessage.PERFECT -> R.string.guidance_perfect
    }

    /** Vector pictogram (T6.4) shown with each message. */
    @DrawableRes
    fun pictogram(m: GuidanceMessage): Int = when (m) {
        GuidanceMessage.NOT_TRACKING, GuidanceMessage.NO_DEPTH -> R.drawable.pict_tracking
        GuidanceMessage.MORE_LIGHT -> R.drawable.pict_light
        GuidanceMessage.GO_TO_SHADE -> R.drawable.pict_shade
        GuidanceMessage.SHOW_LEFT_ARM, GuidanceMessage.WRONG_ARM, GuidanceMessage.SHOW_ELBOW, GuidanceMessage.SHOW_SHOULDER -> R.drawable.pict_show_arm
        GuidanceMessage.UNCOVER_ARM -> R.drawable.pict_arm_uncovered
        GuidanceMessage.SHOW_CARD -> R.drawable.pict_card
        GuidanceMessage.MOVE_CLOSER, GuidanceMessage.MOVE_BACK -> R.drawable.pict_distance
        GuidanceMessage.FACE_ARM -> R.drawable.pict_face_arm
        GuidanceMessage.HOLD_STILL -> R.drawable.pict_hold_still
        GuidanceMessage.PERFECT -> R.drawable.pict_rotate
    }

    @StringRes
    fun failure(f: CaptureFailure): Int = when (f) {
        CaptureFailure.TRACKING_LOST -> R.string.failure_tracking_lost
        CaptureFailure.CAPTURE_INCOMPLETE -> R.string.failure_capture_incomplete
        CaptureFailure.SEARCH_TIMEOUT -> R.string.failure_search_timeout
        CaptureFailure.PROCESSING_FAILED -> R.string.failure_processing
    }
}
