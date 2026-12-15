package mr.supnum.muacscan.vision

import ai.onnxruntime.OrtSession
import android.content.Context
import androidx.core.graphics.scale
import android.util.Log
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.ArmFrame
import mr.supnum.muacscan.core.image.Image
import mr.supnum.muacscan.core.models.ModelCatalog
import mr.supnum.muacscan.core.segmentation.SamTransforms
import mr.supnum.muacscan.segmentation.SamOnnxSegmenter
import mr.supnum.muacscan.segmentation.SamResult

fun interface FrameSegmenter {
    fun segment(image: Image, arm: ArmFrame): SamResult
}

/**
 * MobileSAM on Android (T3.5): resizes with the platform bitmap scaler, then runs the shared
 * [SamOnnxSegmenter] (unit-tested on the JVM against PyTorch). Heavy: create once per capture
 * session on a background thread and [close] it when the capture screen is left.
 */
class MobileSamSegmenter(context: Context, private val config: MeasurementConfig = MeasurementConfig.DEFAULT) : ArmSegmenter {
    override val descriptor = ModelCatalog.byId(ModelCatalog.MOBILE_SAM)!!

    private val sam = SamOnnxSegmenter(
        ModelAssets.readBytes(context, ModelAssets.SAM_ENCODER),
        ModelAssets.readBytes(context, ModelAssets.SAM_DECODER),
        config,
        sessionOptions(config),
    )

    private companion object {
        /**
         * XNNPACK execution provider (ARM-optimised kernels, bundled in onnxruntime-android) with
         * the CPU provider as fallback. ORT recommends 1 intra-op thread when XNNPACK owns the pool.
         */
        fun sessionOptions(config: MeasurementConfig) = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            val xnn = runCatching { addXnnpack(mapOf("intra_op_num_threads" to config.segmentation.onnxThreads.toString())) }.isSuccess
            setIntraOpNumThreads(if (xnn) 1 else config.segmentation.onnxThreads)
            Log.i("MuacScan", "ONNX Runtime: XNNPACK ${if (xnn) "on" else "unavailable, CPU only"}")
        }
    }

    /** @param image full-resolution CPU image (sensor orientation); [arm] in the same pixels. */
    override fun segment(image: Image, arm: ArmFrame): SamResult {
        val (rw, rh) = SamTransforms.resizedSize(image.width, image.height, config.segmentation.samInputSize)
        val src = CameraImages.toBitmap(image)
        val scaled = src.scale(rw, rh, filter = true)
        val px = IntArray(rw * rh)
        scaled.getPixels(px, 0, rw, 0, 0, rw, rh)
        if (scaled !== src) scaled.recycle()
        src.recycle()
        val r = sam.segment(px, image.width, image.height, arm)
        Log.i("MuacScan", "SAM %dx%d: encoder %d ms, decoder %d ms, post %d ms, score %.3f".format(image.width, image.height, r.encoderMs, r.decoderMs, r.postMs, r.score))
        return r
    }

    override fun close() = sam.close()
}
