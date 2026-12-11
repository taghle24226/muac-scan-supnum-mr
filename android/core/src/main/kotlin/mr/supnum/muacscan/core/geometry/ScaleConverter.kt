package mr.supnum.muacscan.core.geometry

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.Intrinsics
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.model.ScaleSource
import kotlin.math.sqrt

/**
 * Pixel → millimetre conversion (§5.4).
 *
 * Depth mode: the measured surface depth Z_s is the closest point of the arm, not its axis.
 * For a locally cylindrical arm of radius r whose axis lies at D = Z_s + r, the silhouette
 * seen by a pinhole camera has half-width f·r / sqrt(D² − r²) = f·r / sqrt(Z_s² + 2·Z_s·r).
 * We solve this for r by fixed-point iteration (a few iterations, see DECISIONS.md), which is
 * the exact form of the spec's "Z_axis ≈ Z_surface + thickness / 2" iteration.
 */
class ScaleConverter(private val config: MeasurementConfig.Geometry) {

    /** Plain pinhole conversion w_mm = w_px × Z / f. */
    fun pinholeMm(widthPx: Double, zMm: Double, focalPx: Double): Double = widthPx * zMm / focalPx

    /** Width in mm from the pixel width, the surface depth and the focal length along n. */
    fun depthWidthMm(widthPx: Double, zSurfaceMm: Double, focalPx: Double): Double {
        require(widthPx > 0 && zSurfaceMm > 0 && focalPx > 0) { "invalid inputs" }
        val k = widthPx / (2 * focalPx)
        var r = k * zSurfaceMm
        repeat(config.axisDepthIterations) {
            r = k * sqrt(zSurfaceMm * zSurfaceMm + 2 * zSurfaceMm * r)
        }
        return 2 * r
    }

    fun cardDepthRatio(widthPx: Double, mmPerPx: Double, focalPx: Double): Double {
        if (widthPx <= 0 || mmPerPx <= 0 || focalPx <= 0) return 1.0
        return depthWidthMm(widthPx, focalPx * mmPerPx, focalPx) / (widthPx * mmPerPx)
    }

    /** Distance from the camera to the arm axis for a given surface depth and width. */
    fun axisDepthMm(zSurfaceMm: Double, widthMm: Double): Double = zSurfaceMm + widthMm / 2

    /** Card mode: w_mm = w_px × (marker side mm / marker side px) × depth ratio arm/marker. */
    fun cardWidthMm(widthPx: Double, mmPerPx: Double, armToMarkerDepthRatio: Double = 1.0): Double =
        widthPx * mmPerPx * armToMarkerDepthRatio

    fun widthMm(widthPx: Double, scale: ScaleSource): Double = when (scale) {
        is ScaleSource.Depth -> depthWidthMm(widthPx, scale.zSurfaceMm, scale.focalPx)
        is ScaleSource.Card -> cardWidthMm(widthPx, scale.mmPerPx, scale.armToMarkerDepthRatio)
    }

    /** Approximate pixels per millimetre at the arm, used to place scan lines and bands. */
    fun pxPerMm(scale: ScaleSource): Double = when (scale) {
        is ScaleSource.Depth -> scale.focalPx / scale.zSurfaceMm
        is ScaleSource.Card -> 1.0 / (scale.mmPerPx * scale.armToMarkerDepthRatio)
    }

    companion object {
        /**
         * Effective focal length for a length measured along the pixel direction n.
         * A pixel step along n corresponds to a 3D step along (n.x / fx, n.y / fy) × Z.
         */
        fun focalAlong(n: Point2, intrinsics: Intrinsics): Double {
            val u = n.normalized()
            val gx = u.x / intrinsics.fx
            val gy = u.y / intrinsics.fy
            return 1.0 / sqrt(gx * gx + gy * gy)
        }

        /** mm per pixel from the four marker corners (ordered around the square). */
        fun mmPerPxFromMarker(corners: List<Point2>, markerSideMm: Double): Double {
            require(corners.size == 4) { "a marker has 4 corners" }
            val sidePx = (0 until 4).sumOf { corners[it].distanceTo(corners[(it + 1) % 4]) } / 4
            require(sidePx > 0) { "degenerate marker" }
            return markerSideMm / sidePx
        }
    }
}
