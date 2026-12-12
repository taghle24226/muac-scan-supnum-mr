package mr.supnum.muacscan.core.segmentation

import mr.supnum.muacscan.core.geometry.ArmFrame
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.Point2
import kotlin.math.floor
import kotlin.math.max

/**
 * MobileSAM pre/post-processing (§5.2, T3.5), identical to SamPredictor / ResizeLongestSide.
 * The image resize itself is done by the caller (Android: Bitmap scaling) to [resizedSize].
 */
object SamTransforms {
    val PIXEL_MEAN = floatArrayOf(123.675f, 116.28f, 103.53f)
    val PIXEL_STD = floatArrayOf(58.395f, 57.12f, 57.375f)
    const val LABEL_NEGATIVE = 0f
    const val LABEL_POSITIVE = 1f
    const val LABEL_BOX_TOP_LEFT = 2f
    const val LABEL_BOX_BOTTOM_RIGHT = 3f
    const val LABEL_PADDING = -1f

    /** Size after resizing so that the longest side equals [target] (ResizeLongestSide). */
    fun resizedSize(width: Int, height: Int, target: Int): Pair<Int, Int> {
        val scale = target.toDouble() / max(width, height)
        return floor(width * scale + 0.5).toInt() to floor(height * scale + 0.5).toInt()
    }

    /**
     * Normalised, zero-padded CHW tensor [1, 3, target, target] from an already resized ARGB image.
     */
    fun toTensor(argb: IntArray, width: Int, height: Int, target: Int): FloatArray {
        require(width <= target && height <= target) { "resize first" }
        val plane = target * target
        val t = FloatArray(3 * plane)
        for (y in 0 until height) for (x in 0 until width) {
            val p = argb[y * width + x]
            val o = y * target + x
            t[o] = (((p shr 16) and 0xFF) - PIXEL_MEAN[0]) / PIXEL_STD[0]
            t[plane + o] = (((p shr 8) and 0xFF) - PIXEL_MEAN[1]) / PIXEL_STD[1]
            t[2 * plane + o] = ((p and 0xFF) - PIXEL_MEAN[2]) / PIXEL_STD[2]
        }
        return t
    }

    class Prompts(val points: List<Point2>, val labels: List<Float>, val box: DoubleArray)

    /** Prompts of §5.2 from the arm frame, in original image coordinates. */
    fun armPrompts(arm: ArmFrame, config: MeasurementConfig.Landmarks, estimatedWidthPx: Double? = null): Prompts {
        val w = estimatedWidthPx ?: (config.initialWidthFractionOfArmLength * arm.lengthPx)
        val pos = arm.pointsAlong(config.positivePromptFractions)
        val neg = if (config.useNegativePrompts) arm.negativePrompts(w, config.negativePromptWidthFactor) else emptyList()
        return Prompts(pos + neg, List(pos.size) { LABEL_POSITIVE } + List(neg.size) { LABEL_NEGATIVE }, arm.boundingBox(config.boxMarginFraction))
    }

    /**
     * Decoder inputs point_coords [1, N, 2] and point_labels [1, N] in the resized frame:
     * points, then the box as two corners labelled 2 and 3 (SAM ONNX convention).
     */
    fun decoderPoints(prompts: Prompts, width: Int, height: Int, target: Int): Pair<FloatArray, FloatArray> {
        val (nw, nh) = resizedSize(width, height, target)
        val sx = nw.toDouble() / width
        val sy = nh.toDouble() / height
        val coords = ArrayList<Float>()
        val labels = ArrayList<Float>()
        prompts.points.forEachIndexed { i, p ->
            coords += (p.x * sx).toFloat(); coords += (p.y * sy).toFloat(); labels += prompts.labels[i]
        }
        val b = prompts.box
        coords += (b[0] * sx).toFloat(); coords += (b[1] * sy).toFloat(); labels += LABEL_BOX_TOP_LEFT
        coords += (b[2] * sx).toFloat(); coords += (b[3] * sy).toFloat(); labels += LABEL_BOX_BOTTOM_RIGHT
        return coords.toFloatArray() to labels.toFloatArray()
    }

    /** Best of the multimask outputs 1..3 by predicted IoU (SamPredictor multimask_output=True). */
    fun bestMaskIndex(iouPredictions: FloatArray): Int {
        require(iouPredictions.size == 4) { "expected 4 mask tokens" }
        return (1..3).maxBy { iouPredictions[it] }
    }

    /** Binary mask (true = arm) from one [h, w] logit plane of the decoder output. */
    fun binaryMask(logits: FloatArray, index: Int, width: Int, height: Int, threshold: Double): BooleanArray {
        val plane = width * height
        val off = index * plane
        return BooleanArray(plane) { logits[off + it] > threshold }
    }
}
