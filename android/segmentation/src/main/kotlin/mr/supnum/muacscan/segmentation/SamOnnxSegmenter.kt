package mr.supnum.muacscan.segmentation

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.ArmFrame
import mr.supnum.muacscan.core.geometry.FloatMask
import mr.supnum.muacscan.core.segmentation.MaskOps
import mr.supnum.muacscan.core.segmentation.SamTransforms
import java.nio.FloatBuffer
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Arm mask at the original image resolution plus diagnostics. */
class SamResult(
    val width: Int,
    val height: Int,
    /** Cleaned binary mask (opening, closing, component containing M). */
    val mask: BooleanArray,
    /** Raw best SAM mask before clean-up (for comparisons with the notebook). */
    val rawMask: BooleanArray,
    val softMask: FloatMask,
    val score: Float,
    val encoderMs: Long,
    val decoderMs: Long,
    val postMs: Long,
)

/**
 * MobileSAM encoder + decoder (§5.2, T3.5). Works on any ONNX Runtime Java build (Android or desktop).
 * Inference and teardown are serialized. Call [close] to free native memory.
 */
class SamOnnxSegmenter(
    encoderModel: ByteArray,
    decoderModel: ByteArray,
    private val config: MeasurementConfig = MeasurementConfig.DEFAULT,
    options: OrtSession.SessionOptions = OrtSession.SessionOptions(),
) : AutoCloseable {
    private val lock = ReentrantLock()
    @Volatile private var closed = false
    private val env = OrtEnvironment.getEnvironment().also {
        // ONNX Runtime usage telemetry: explicitly off (§0 rule 2). The Android auto-start
        // provider is also removed from the app manifest.
        runCatching { it.setTelemetry(false) }
    }
    private val encoder = env.createSession(encoderModel, options)
    private val decoder = env.createSession(decoderModel, options)
    private val target = config.segmentation.samInputSize

    /**
     * @param resizedArgb the image resized so that its longest side is [MeasurementConfig.Segmentation.samInputSize]
     *   (see [SamTransforms.resizedSize]); [width]/[height] are the ORIGINAL dimensions, in which [arm]
     *   is expressed and the mask is returned.
     */
    fun segment(resizedArgb: IntArray, width: Int, height: Int, arm: ArmFrame, prompts: SamTransforms.Prompts = SamTransforms.armPrompts(arm, config.landmarks)): SamResult = lock.withLock {
        check(!closed) { "SamOnnxSegmenter is closed" }
        val (rw, rh) = SamTransforms.resizedSize(width, height, target)
        require(resizedArgb.size == rw * rh) { "expected a ${rw}x$rh image" }

        val t0 = System.nanoTime()
        val tensor = SamTransforms.toTensor(resizedArgb, rw, rh, target)
        val embeddings: FloatArray = OnnxTensor.createTensor(env, FloatBuffer.wrap(tensor), longArrayOf(1, 3, target.toLong(), target.toLong())).use { input ->
            encoder.run(mapOf("image" to input)).use { out ->
                val t = out[0] as OnnxTensor
                val buf = t.floatBuffer
                FloatArray(buf.remaining()).also { buf.get(it) }
            }
        }
        val t1 = System.nanoTime()

        val (coords, labels) = SamTransforms.decoderPoints(prompts, width, height, target)
        val n = labels.size.toLong()
        val inputs = linkedMapOf(
            "image_embeddings" to OnnxTensor.createTensor(env, FloatBuffer.wrap(embeddings), longArrayOf(1, 256, 64, 64)),
            "point_coords" to OnnxTensor.createTensor(env, FloatBuffer.wrap(coords), longArrayOf(1, n, 2)),
            "point_labels" to OnnxTensor.createTensor(env, FloatBuffer.wrap(labels), longArrayOf(1, n)),
            "mask_input" to OnnxTensor.createTensor(env, FloatBuffer.wrap(FloatArray(256 * 256)), longArrayOf(1, 1, 256, 256)),
            "has_mask_input" to OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(0f)), longArrayOf(1)),
            "orig_im_size" to OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(height.toFloat(), width.toFloat())), longArrayOf(2)),
        )
        val (logits, score) = try {
            decoder.run(inputs).use { out ->
                val masks = (out.get("masks").get() as OnnxTensor).floatBuffer
                val iouBuf = (out.get("iou_predictions").get() as OnnxTensor).floatBuffer
                val iou = FloatArray(iouBuf.remaining()).also { iouBuf.get(it) }
                val best = SamTransforms.bestMaskIndex(iou)
                val plane = width * height
                val logits = FloatArray(plane)
                masks.position(best * plane)
                masks.get(logits)
                logits to iou[best]
            }
        } finally {
            inputs.values.forEach { it.close() }
        }
        val t2 = System.nanoTime()
        val threshold = config.segmentation.maskLogitThreshold
        val raw = SamTransforms.binaryMask(logits, 0, width, height, threshold)
        val clean = MaskOps.clean(raw, width, height, arm.mid, config.segmentation.morphKernelPx)
        val soft = MaskOps.softMaskFromLogits(logits, clean, width, height, threshold, config.geometry.edgeThreshold)
        val t3 = System.nanoTime()
        SamResult(width, height, clean, raw, soft, score, (t1 - t0) / 1_000_000, (t2 - t1) / 1_000_000, (t3 - t2) / 1_000_000)
    }

    override fun close(): Unit = lock.withLock {
        if (closed) return
        closed = true
        try {
            encoder.close()
        } finally {
            decoder.close()
        }
    }
}
