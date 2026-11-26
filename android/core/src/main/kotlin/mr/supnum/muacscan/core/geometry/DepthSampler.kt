package mr.supnum.muacscan.core.geometry

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.util.Stats
import kotlin.math.abs

/** Raw depth map (millimetres, 0 = missing) with its confidence map (0..255), row-major. */
class DepthMap(val width: Int, val height: Int, val depthMm: IntArray, val confidence: IntArray) {
    init {
        require(depthMm.size == width * height && confidence.size == width * height) { "size mismatch" }
    }
}

data class DepthSample(val medianMm: Double, val reliablePixels: Int, val robustSigmaMm: Double)

/**
 * Median surface depth of the arm around M (§5.4, T3.9 pure part).
 *
 * The depth map has a much lower resolution than the camera image; each depth pixel centre is
 * mapped to camera-image coordinates with the size ratio, then kept if it falls inside the arm
 * mask within ± halfSpreadPx of M along the arm axis and has a high confidence.
 */
class DepthSampler(private val config: MeasurementConfig.Depth, private val edgeThreshold: Double) {

    fun sample(depth: DepthMap, mask: FloatMask, arm: ArmFrame, halfSpreadPx: Double): DepthSample? {
        val sx = mask.width.toDouble() / depth.width
        val sy = mask.height.toDouble() / depth.height
        val values = ArrayList<Double>()
        for (dy in 0 until depth.height) {
            val iy = (dy + 0.5) * sy
            for (dx in 0 until depth.width) {
                val idx = dy * depth.width + dx
                if (depth.confidence[idx] < config.minConfidence) continue
                val z = depth.depthMm[idx]
                if (z < config.minValidDepthMm || z > config.maxValidDepthMm) continue
                val ix = (dx + 0.5) * sx
                val rel = mr.supnum.muacscan.core.model.Point2(ix - arm.mid.x, iy - arm.mid.y)
                if (abs(rel dot arm.axis) > halfSpreadPx) continue
                if (mask.sample(ix, iy) < edgeThreshold) continue
                values.add(z.toDouble())
            }
        }
        if (values.isEmpty()) return null
        return DepthSample(Stats.median(values), values.size, Stats.robustSigma(values))
    }
}
