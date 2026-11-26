package mr.supnum.muacscan.vision

import ai.onnxruntime.OrtSession
import android.content.Context
import androidx.core.graphics.scale
import android.util.Log
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.ArmFrame
import mr.supnum.muacscan.core.image.Image
import mr.supnum.muacscan.core.segmentation.SamTransforms
import mr.supnum.muacscan.segmentation.SamOnnxSegmenter
import mr.supnum.muacscan.segmentation.SamResult

/**
 * MobileSAM on Android (T3.5): resizes with the platform bitmap scaler, then runs the shared
 * [SamOnnxSegmenter] (unit-tested on the JVM against PyTorch). Heavy: create once per capture
 * session on a background thread and [close] it when the capture screen is left.
 */
class ArmSegmenter(context: Context, private val config: MeasurementConfig = MeasurementConfig.DEFAULT) : AutoCloseable {
    private val sam = SamOnnxSegmenter(
        ModelAssets.readBytes(context, ModelAssets.SAM_ENCODER),
        ModelAssets.readBytes(context, ModelAssets.SAM_DECODER),
        config,
        OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(config.segmentation.onnxThreads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        },
    )

    /** @param image full-resolution CPU image (sensor orientation); [arm] in the same pixels. */
    fun segment(image: Image, arm: ArmFrame): SamResult {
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
