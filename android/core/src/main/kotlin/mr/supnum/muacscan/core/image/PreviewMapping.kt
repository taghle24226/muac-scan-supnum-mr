package mr.supnum.muacscan.core.image

import mr.supnum.muacscan.core.model.Point2
import kotlin.math.max

/**
 * Sensor-image pixels → upright image → screen (camera preview shown "fill", centred crop). Pure arithmetic so the
 * standalone capture overlay (marker, shoulder, elbow) is drawn where the analysis found them. Inverse of
 * [YuvConverter.outputToSource] for step 1.
 */
object PreviewMapping {
    fun uprightSize(width: Int, height: Int, rotationDegrees: Int): Pair<Int, Int> =
        if (rotationDegrees == 90 || rotationDegrees == 270) height to width else width to height

    fun sourceToUpright(p: Point2, width: Int, height: Int, rotationDegrees: Int): Point2 = when (rotationDegrees) {
        0 -> p
        90 -> Point2(height - p.y, p.x)
        180 -> Point2(width - p.x, height - p.y)
        else -> Point2(p.y, width - p.x)
    }

    /** Scale of the upright image on the screen when it fills the view (the overflow is cropped, centred). */
    fun fillScale(uprightW: Int, uprightH: Int, viewW: Int, viewH: Int): Double =
        max(viewW.toDouble() / uprightW, viewH.toDouble() / uprightH)

    fun uprightToView(p: Point2, uprightW: Int, uprightH: Int, viewW: Int, viewH: Int): Point2 {
        val s = fillScale(uprightW, uprightH, viewW, viewH)
        return Point2(p.x * s + (viewW - uprightW * s) / 2, p.y * s + (viewH - uprightH * s) / 2)
    }

    fun sourceToView(p: Point2, width: Int, height: Int, rotationDegrees: Int, viewW: Int, viewH: Int): Point2 {
        val (uw, uh) = uprightSize(width, height, rotationDegrees)
        return uprightToView(sourceToUpright(p, width, height, rotationDegrees), uw, uh, viewW, viewH)
    }
}
