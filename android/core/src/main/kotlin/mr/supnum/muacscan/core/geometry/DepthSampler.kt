package mr.supnum.muacscan.core.geometry

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.Point2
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

    fun sample(depth: DepthMap, mask: FloatMask, arm: ArmFrame, halfSpreadPx: Double): DepthSample? =
        sampleRegion(depth, mask.width, mask.height) { ix, iy ->
            val rel = Point2(ix - arm.mid.x, iy - arm.mid.y)
            abs(rel dot arm.axis) <= halfSpreadPx && mask.sample(ix, iy) >= edgeThreshold
        }

    /**
     * Median of confident, valid depth pixels whose centre, mapped to camera-image coordinates
     * (imageWidth × imageHeight), satisfies [inRegion].
     */
    fun sampleRegion(depth: DepthMap, imageWidth: Int, imageHeight: Int, inRegion: (Double, Double) -> Boolean): DepthSample? {
        val sx = imageWidth.toDouble() / depth.width
        val sy = imageHeight.toDouble() / depth.height
        val values = ArrayList<Double>()
        for (dy in 0 until depth.height) {
            val iy = (dy + 0.5) * sy
            for (dx in 0 until depth.width) {
                val idx = dy * depth.width + dx
                if (depth.confidence[idx] < config.minConfidence) continue
                val z = depth.depthMm[idx]
                if (z < config.minValidDepthMm || z > config.maxValidDepthMm) continue
                if (!inRegion((dx + 0.5) * sx, iy)) continue
                values.add(z.toDouble())
            }
        }
        if (values.isEmpty()) return null
        return DepthSample(Stats.median(values), values.size, Stats.robustSigma(values))
    }

    /** Median depth in a square window of ± halfWindowPx (image pixels) around a point (T1.2). */
    fun sampleAround(depth: DepthMap, imageWidth: Int, imageHeight: Int, center: Point2, halfWindowPx: Double): DepthSample? =
        sampleRegion(depth, imageWidth, imageHeight) { x, y -> abs(x - center.x) <= halfWindowPx && abs(y - center.y) <= halfWindowPx }
}
