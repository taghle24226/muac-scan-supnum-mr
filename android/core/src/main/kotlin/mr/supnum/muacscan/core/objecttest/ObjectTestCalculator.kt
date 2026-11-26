package mr.supnum.muacscan.core.objecttest

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.fit.Perimeter
import mr.supnum.muacscan.core.geometry.DepthMap
import mr.supnum.muacscan.core.geometry.DepthSampler
import mr.supnum.muacscan.core.geometry.ScaleConverter
import mr.supnum.muacscan.core.model.Intrinsics
import mr.supnum.muacscan.core.model.Point2
import kotlin.math.abs

data class ObjectTestResult(
    val widthPx: Double,
    val zSurfaceMm: Double,
    val focalPx: Double,
    /** Plain w_px × Z / f with the surface depth (spec formula of T1.3). */
    val diameterPinholeMm: Double,
    /** With the surface → axis correction (ScaleConverter.depthWidthMm). */
    val diameterMm: Double,
    val perimeterPinholeMm: Double,
    val perimeterMm: Double,
    val reliableDepthPixels: Int,
    val depthSigmaMm: Double,
    /** False when fewer than MeasurementConfig.Depth.minReliablePixels depth pixels were found. */
    val depthReliable: Boolean,
)

/**
 * Phase 1 feasibility test (T1.3): the user taps the two edges of a cylinder on screen; the
 * diameter is w_px × Z / f and the perimeter π × d. Pure logic so it is unit-tested.
 * Edge points are in CPU-image pixel coordinates (same frame as [Intrinsics]).
 */
class ObjectTestCalculator(private val config: MeasurementConfig = MeasurementConfig.DEFAULT) {
    private val sampler = DepthSampler(config.depth, config.geometry.edgeThreshold)
    private val scale = ScaleConverter(config.geometry)

    fun compute(edgeA: Point2, edgeB: Point2, depth: DepthMap, intrinsics: Intrinsics): ObjectTestResult? {
        val widthPx = edgeA.distanceTo(edgeB)
        if (widthPx <= 0.0) return null
        val n = (edgeB - edgeA) / widthPx
        val u = n.perpendicular()
        val mid = (edgeA + edgeB) / 2.0
        val across = config.objectTest.depthAcrossFraction * widthPx
        val along = config.objectTest.depthAlongFraction * widthPx
        val sample = sampler.sampleRegion(depth, intrinsics.width, intrinsics.height) { x, y ->
            val rel = Point2(x - mid.x, y - mid.y)
            abs(rel dot n) <= across && abs(rel dot u) <= along
        } ?: return null
        val f = ScaleConverter.focalAlong(n, intrinsics)
        val dPinhole = scale.pinholeMm(widthPx, sample.medianMm, f)
        val d = scale.depthWidthMm(widthPx, sample.medianMm, f)
        return ObjectTestResult(
            widthPx = widthPx,
            zSurfaceMm = sample.medianMm,
            focalPx = f,
            diameterPinholeMm = dPinhole,
            diameterMm = d,
            perimeterPinholeMm = Perimeter.circle(dPinhole),
            perimeterMm = Perimeter.circle(d),
            reliableDepthPixels = sample.reliablePixels,
            depthSigmaMm = sample.robustSigmaMm,
            depthReliable = sample.reliablePixels >= config.depth.minReliablePixels,
        )
    }
}
