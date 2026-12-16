package mr.supnum.muacscan.vision

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.models.ModelCatalog
import mr.supnum.muacscan.core.model.Landmark
import mr.supnum.muacscan.core.model.Point2

// Closing a bitmap-backed MPImage recycles its bitmap. Capture retains the original frame.
internal fun Bitmap.toOwnedMPImage() =
    BitmapImageBuilder(checkNotNull(copy(Bitmap.Config.ARGB_8888, false))).build()

/** Left shoulder, elbow and wrist of the child (MediaPipe indices 11, 13, 15), in pixels of the analysed bitmap. */
data class ArmLandmarks(
    val shoulder: Landmark,
    val elbow: Landmark,
    val wrist: Landmark,
    /** Right shoulder and elbow (12, 14): only used to tell the agent that the wrong arm is shown. */
    val rightShoulder: Landmark? = null,
    val rightElbow: Landmark? = null,
)

/**
 * MediaPipe Pose Landmarker (T3.2). LIVE_STREAM for guidance (results arrive on [onResult]),
 * IMAGE for keyframes. Always [close] it: it holds native resources.
 */
class PoseDetector private constructor(
    private val landmarker: PoseLandmarker,
    val mode: RunningMode,
) : PoseEstimator {
    override val descriptor = ModelCatalog.byId(ModelCatalog.BLAZEPOSE_FULL)!!

    /** LIVE_STREAM only: timestamps must increase. */
    fun detectAsync(bitmap: Bitmap, timestampMs: Long) {
        check(mode == RunningMode.LIVE_STREAM)
        bitmap.toOwnedMPImage().use { landmarker.detectAsync(it, timestampMs) }
    }

    /** IMAGE only. */
    override fun detect(bitmap: Bitmap): ArmLandmarks? {
        check(mode == RunningMode.IMAGE)
        return bitmap.toOwnedMPImage().use { mpImage ->
            extract(landmarker.detect(mpImage), bitmap.width, bitmap.height)
        }
    }

    override fun close() = landmarker.close()

    companion object {
        const val LEFT_SHOULDER = 11
        const val LEFT_ELBOW = 13
        const val LEFT_WRIST = 15
        const val RIGHT_SHOULDER = 12
        const val RIGHT_ELBOW = 14

        fun live(context: Context, config: MeasurementConfig.Guidance, onResult: (ArmLandmarks?, Long) -> Unit, onError: (RuntimeException) -> Unit): PoseDetector {
            val opts = baseOptions(config)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setResultListener { result, image -> onResult(extract(result, image.width, image.height), result.timestampMs()) }
                .setErrorListener { e -> Log.e("MuacScan", "pose error", e); onError(e) }
                .build()
            return PoseDetector(PoseLandmarker.createFromOptions(context, opts), RunningMode.LIVE_STREAM)
        }

        /**
         * IMAGE mode, on the phone GPU when available (faster live guidance with the "full" model),
         * otherwise on the CPU. Some phones' GPU drivers refuse the delegate: then CPU is used.
         */
        fun image(context: Context, config: MeasurementConfig.Guidance): PoseDetector {
            for (delegate in listOf(Delegate.GPU, Delegate.CPU)) {
                try {
                    val opts = baseOptions(config, delegate).setRunningMode(RunningMode.IMAGE).build()
                    return PoseDetector(PoseLandmarker.createFromOptions(context, opts), RunningMode.IMAGE).also {
                        Log.i("MuacScan", "pose landmarker on $delegate")
                    }
                } catch (e: Exception) {
                    if (delegate == Delegate.CPU) throw e
                    Log.w("MuacScan", "pose landmarker: GPU delegate unavailable, using CPU", e)
                }
            }
            error("unreachable")
        }

        private fun baseOptions(config: MeasurementConfig.Guidance, delegate: Delegate = Delegate.CPU) = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(ModelAssets.POSE).setDelegate(delegate).build())
            .setNumPoses(1)
            .setMinPoseDetectionConfidence(config.minPoseDetectionConfidence.toFloat())
            .setMinPosePresenceConfidence(config.minPosePresenceConfidence.toFloat())
            .setMinTrackingConfidence(config.minPoseTrackingConfidence.toFloat())

        private fun extract(result: PoseLandmarkerResult, width: Int, height: Int): ArmLandmarks? {
            val pose = result.landmarks().firstOrNull() ?: return null
            fun lm(i: Int) = pose[i].let { Landmark(Point2(it.x() * width.toDouble(), it.y() * height.toDouble()), it.visibility().orElse(0f).toDouble()) }
            return ArmLandmarks(lm(LEFT_SHOULDER), lm(LEFT_ELBOW), lm(LEFT_WRIST), lm(RIGHT_SHOULDER), lm(RIGHT_ELBOW))
        }
    }
}
