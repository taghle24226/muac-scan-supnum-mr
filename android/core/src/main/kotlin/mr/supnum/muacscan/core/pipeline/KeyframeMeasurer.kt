package mr.supnum.muacscan.core.pipeline

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.ArmFrame
import mr.supnum.muacscan.core.geometry.DepthMap
import mr.supnum.muacscan.core.geometry.DepthSampler
import mr.supnum.muacscan.core.geometry.FloatMask
import mr.supnum.muacscan.core.geometry.ScaleConverter
import mr.supnum.muacscan.core.geometry.WidthEstimator
import mr.supnum.muacscan.core.model.Intrinsics
import mr.supnum.muacscan.core.model.KeyFrame
import mr.supnum.muacscan.core.model.QualityFlags
import mr.supnum.muacscan.core.model.ScaleSource
import mr.supnum.muacscan.core.util.Angles
import kotlin.math.roundToInt

/** Diagnostics of one keyframe, kept for logs and the research mode. */
data class KeyframeDiagnostics(
    val widthPx: Double?,
    val validScanLines: Int,
    val zSurfaceMm: Double?,
    val reliableDepthPixels: Int,
    val mmPerPx: Double?,
)

/**
 * Arm mask of one keyframe → [KeyFrame] for the pipeline (T5.1, §5.3–5.4).
 * Depth is re-sampled INSIDE the MobileSAM mask (± sampleHalfSpreadMm along the axis around M);
 * the live, unmasked estimate [initialZMm] is only used to convert mm spreads into pixels.
 */
class KeyframeMeasurer(private val config: MeasurementConfig = MeasurementConfig.DEFAULT) {
    private val scaleConverter = ScaleConverter(config.geometry)
    private val widths = WidthEstimator(config.geometry)
    private val sampler = DepthSampler(config.depth, config.geometry.edgeThreshold)

    fun measure(
        mask: FloatMask,
        arm: ArmFrame,
        intrinsics: Intrinsics,
        thetaRad: Double,
        quality: QualityFlags,
        depth: DepthMap?,
        initialZMm: Double?,
        cardMmPerPx: Double?,
    ): Pair<KeyFrame?, KeyframeDiagnostics> {
        val f = ScaleConverter.focalAlong(arm.normal, intrinsics)
        fun width(pxPerMm: Double) =
            widths.measure(mask, arm.mid, arm.axis, arm.normal, config.geometry.scanHalfSpreadMm * pxPerMm)

        val missing = KeyframeDiagnostics(null, 0, null, 0, cardMmPerPx)
        val initialScale = cardMmPerPx?.let { 1.0 / it } ?: initialZMm?.let { f / it } ?: return null to missing
        val initialWidth = width(initialScale) ?: return null to missing
        if (cardMmPerPx != null) {
            val ratio = scaleConverter.cardDepthRatio(initialWidth.widthPx, cardMmPerPx, f)
            val frame = KeyFrame(initialWidth.widthPx, ScaleSource.Card(cardMmPerPx, ratio), thetaRad, quality.copy(depthOk = true))
            return frame to missing.copy(widthPx = initialWidth.widthPx, validScanLines = initialWidth.validLines)
        }

        val sample = depth?.let {
            sampler.sample(it, mask, arm, config.depth.sampleHalfSpreadMm * initialScale,
                0.5 * initialWidth.widthPx * config.depth.coreWidthFraction)
        } ?: return null to missing
        val z = sample.medianMm
        val reliable = sample.reliablePixels
        val scale = ScaleSource.Depth(z, f, reliable, sample.dense)
        val w = width(f / z)
        val diag = KeyframeDiagnostics(w?.widthPx, w?.validLines ?: 0, z, reliable, cardMmPerPx)
        if (w == null) return null to diag
        val depthOk = reliable >= config.depth.minReliablePixels
        return KeyFrame(w.widthPx, scale, thetaRad, quality.copy(depthOk = depthOk)) to diag
    }
}

/** Picks [n] keyframes spread as evenly as possible over the covered angles (T5.1 fallback to 6). */
object KeyframeSubset {
    fun select(thetasRad: List<Double>, n: Int): List<Int> {
        if (thetasRad.size <= n) return thetasRad.indices.toList()
        val c = Angles.circularMean(thetasRad)
        val order = thetasRad.indices.sortedBy { Angles.wrap(thetasRad[it] - c) }
        return List(n) { i -> order[(i * (order.size - 1).toDouble() / (n - 1)).roundToInt()] }.distinct()
    }

}
