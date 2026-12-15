package mr.supnum.muacscan.core.geometry

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.util.Stats
import kotlin.math.abs

/** Raw depth map (millimetres, 0 = missing) with its confidence map (0..255), row-major. */
/**
 * ARCore depth at the depth-image resolution: raw depth + confidence (sparse, precise where
 * confident) and, optionally, ARCore's smoothed full depth [denseMm] (same resolution, every pixel).
 */
class DepthMap(
    val width: Int,
    val height: Int,
    val depthMm: IntArray,
    val confidence: IntArray,
    val denseMm: IntArray? = null,
    // Normalized CPU image -> normalized depth UV.
    val uvOriginX: Double = 0.0,
    val uvOriginY: Double = 0.0,
    val uvScaleX: Double = 1.0,
    val uvScaleY: Double = 1.0,
) {
    init {
        require(depthMm.size == width * height && confidence.size == width * height) { "size mismatch" }
        require(denseMm == null || denseMm.size == width * height) { "dense size mismatch" }
    }
}

/** @param dense true when the value comes from the smoothed full depth (raw depth too sparse there). */
data class DepthSample(val medianMm: Double, val reliablePixels: Int, val robustSigmaMm: Double, val dense: Boolean = false)

/**
 * Median surface depth of the arm around M (§5.4, T3.9 pure part).
 *
 * The depth map has a much lower resolution than the camera image; each depth pixel centre is
 * mapped to camera-image coordinates with the size ratio, then kept if it falls inside the arm
 * mask within ± halfSpreadPx of M along the arm axis and has a high confidence.
 */
class DepthSampler(private val config: MeasurementConfig.Depth, private val edgeThreshold: Double) {

    fun sample(depth: DepthMap, mask: FloatMask, arm: ArmFrame, halfSpreadPx: Double, coreHalfWidthPx: Double? = null): DepthSample? {
        val inCore: ((Double, Double) -> Boolean)? = if (coreHalfWidthPx != null && coreHalfWidthPx > 0) {
            { x, y -> abs((Point2(x, y) - arm.mid) dot arm.normal) <= coreHalfWidthPx }
        } else null
        return sampleRegions(depth, mask.width, mask.height, inCore) { ix, iy ->
            val rel = Point2(ix - arm.mid.x, iy - arm.mid.y)
            abs(rel dot arm.axis) <= halfSpreadPx && mask.sample(ix, iy) >= edgeThreshold
        }
    }

    /**
     * Median of confident, valid depth pixels whose centre, mapped to camera-image coordinates
     * (imageWidth × imageHeight), satisfies [inRegion].
     */
    fun sampleRegion(depth: DepthMap, imageWidth: Int, imageHeight: Int, inRegion: (Double, Double) -> Boolean): DepthSample? =
        sampleRegions(depth, imageWidth, imageHeight, null, inRegion)

    private fun sampleRegions(
        depth: DepthMap, imageWidth: Int, imageHeight: Int,
        inCore: ((Double, Double) -> Boolean)?, inRegion: (Double, Double) -> Boolean,
    ): DepthSample? {
        fun values(dense: Boolean): List<Double> {
            if (inCore != null) {
                val core = collect(depth, imageWidth, imageHeight, { x, y -> inCore(x, y) && inRegion(x, y) }, dense)
                if (core.size >= config.minReliablePixels) return core
            }
            return collect(depth, imageWidth, imageHeight, inRegion, dense)
        }
        val raw = values(dense = false)
        // Raw depth is sparse: it only has confident pixels where the phone has moved. When the
        // agent holds still on a thin child arm, fall back to ARCore's smoothed full depth.
        if (raw.size < config.minReliablePixels && depth.denseMm != null) {
            val dense = values(dense = true)
            if (dense.size > raw.size) return DepthSample(Stats.median(dense), dense.size, Stats.robustSigma(dense), dense = true)
        }
        if (raw.isEmpty()) return null
        return DepthSample(Stats.median(raw), raw.size, Stats.robustSigma(raw))
    }

    private fun collect(depth: DepthMap, imageWidth: Int, imageHeight: Int, inRegion: (Double, Double) -> Boolean, dense: Boolean): List<Double> {
        if (!depth.uvScaleX.isFinite() || !depth.uvScaleY.isFinite() || depth.uvScaleX <= 0 || depth.uvScaleY <= 0) return emptyList()
        val source = if (dense) depth.denseMm!! else depth.depthMm
        val values = ArrayList<Double>()
        for (dy in 0 until depth.height) {
            val iy = ((dy + 0.5) / depth.height - depth.uvOriginY) / depth.uvScaleY * imageHeight
            if (!(iy >= 0 && iy < imageHeight)) continue
            for (dx in 0 until depth.width) {
                val idx = dy * depth.width + dx
                if (!dense && depth.confidence[idx] < config.minConfidence) continue
                val z = source[idx]
                if (z < config.minValidDepthMm || z > config.maxValidDepthMm) continue
                val ix = ((dx + 0.5) / depth.width - depth.uvOriginX) / depth.uvScaleX * imageWidth
                if (!(ix >= 0 && ix < imageWidth) || !inRegion(ix, iy)) continue
                values.add(z.toDouble())
            }
        }
        return values
    }

    /** Median depth in a square window of ± halfWindowPx (image pixels) around a point (T1.2). */
    fun sampleAround(depth: DepthMap, imageWidth: Int, imageHeight: Int, center: Point2, halfWindowPx: Double): DepthSample? =
        sampleRegion(depth, imageWidth, imageHeight) { x, y -> abs(x - center.x) <= halfWindowPx && abs(y - center.y) <= halfWindowPx }
}
