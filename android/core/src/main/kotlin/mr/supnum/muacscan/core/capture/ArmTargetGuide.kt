package mr.supnum.muacscan.core.capture

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.Intrinsics
import mr.supnum.muacscan.core.model.Point2
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot

/**
 * On-screen zone where the child's upper arm should appear (shoulder at the top, elbow at the
 * bottom), sized for a child's upper arm seen at the middle of the allowed distance window.
 * All values in view (screen) pixels.
 */
data class TargetZone(val center: Point2, val lengthPx: Double, val widthPx: Double) {
    val shoulder: Point2 get() = Point2(center.x, center.y - lengthPx / 2)
    val elbow: Point2 get() = Point2(center.x, center.y + lengthPx / 2)
}

/** How the detected arm sits relative to the [TargetZone]. */
enum class ArmPlacement {
    /** No arm detected: show the zone only. */
    NONE,
    /** Mid-arm inside the zone and arm roughly vertical. */
    OK,
    /** Arm detected but away from the zone: bring it into the frame. */
    OFF_CENTER,
    /** Arm not hanging along the body (axis far from vertical). */
    TILTED,
}

/** Pure geometry of the arm placement guide (capture screen indicator). */
object ArmTargetGuide {
    /** Expected upper-arm length (px) in the CPU image at the middle of the distance window. */
    fun armLengthInImagePx(intrinsics: Intrinsics, config: MeasurementConfig): Double {
        val q = config.quality
        val z = 0.5 * (q.minDistanceMm + q.maxDistanceMm)
        val f = 0.5 * (intrinsics.fx + intrinsics.fy)
        return f * config.guidance.guideUpperArmMm / z
    }

    /**
     * Builds the zone from the view position of the image centre and of two points one arm length
     * away along the image x and y axes (whichever maps to the screen vertical is the arm axis).
     */
    fun zone(centerView: Point2, alongImageXView: Point2, alongImageYView: Point2, config: MeasurementConfig): TargetZone {
        val ax = alongImageXView - centerView
        val ay = alongImageYView - centerView
        val vertical = if (abs(ay.y) >= abs(ax.y)) ay else ax
        val length = hypot(vertical.x, vertical.y)
        return TargetZone(centerView, length, length * config.landmarks.initialWidthFractionOfArmLength)
    }

    fun placement(zone: TargetZone, shoulder: Point2?, elbow: Point2?, config: MeasurementConfig): ArmPlacement {
        if (shoulder == null || elbow == null) return ArmPlacement.NONE
        val g = config.guidance
        val d = elbow - shoulder
        val len = hypot(d.x, d.y)
        if (len <= 0.0) return ArmPlacement.NONE
        // Angle between the arm and the screen vertical (either direction).
        val tilt = Math.toDegrees(acos((abs(d.y) / len).coerceIn(0.0, 1.0)))
        if (tilt > g.guideMaxTiltDeg) return ArmPlacement.TILTED
        val mid = Point2((shoulder.x + elbow.x) / 2, (shoulder.y + elbow.y) / 2)
        val off = mid - zone.center
        val tolerance = g.guideCenterToleranceFraction * zone.lengthPx
        return if (abs(off.x) <= tolerance && abs(off.y) <= tolerance) ArmPlacement.OK else ArmPlacement.OFF_CENTER
    }
}
