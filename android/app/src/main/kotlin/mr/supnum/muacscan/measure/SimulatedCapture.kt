package mr.supnum.muacscan.measure

import mr.supnum.muacscan.capture.CapturedFrame
import mr.supnum.muacscan.capture.FrameSnapshot
import mr.supnum.muacscan.core.capture.FrameObservation
import mr.supnum.muacscan.core.capture.LiveFrameEvaluator
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.DepthMap
import mr.supnum.muacscan.core.image.YuvConverter
import mr.supnum.muacscan.core.model.Intrinsics
import mr.supnum.muacscan.core.model.Landmark
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.model.Point3
import mr.supnum.muacscan.core.model.Pose
import mr.supnum.muacscan.core.model.Quaternion
import mr.supnum.muacscan.core.util.Angles
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * DEBUG BUILDS ONLY (gated by BuildConfig.DEBUG in the UI): a synthetic "capture" of a cylindrical
 * arm, so the whole computation (MobileSAM on Android, depth in the mask, widths, ellipse,
 * oedema, result, encrypted storage, history, CSV, research session) can be exercised on the
 * emulator, which has no ARCore depth. The images are exact pinhole renderings: the expected
 * perimeter is 2πr.
 */
object SimulatedCapture {
    enum class Case(val perimeterMm: Double) { SAM(110.0), MAM(120.0), NORMAL(138.0) }

    private const val W = 640
    private const val H = 480
    private const val F = 1000.0
    private const val AXIS_DISTANCE_MM = 620.0
    private const val FRAMES = 10
    private const val STEP_DEG = 8.0

    fun frames(case: Case, config: MeasurementConfig = MeasurementConfig.DEFAULT): List<CapturedFrame> =
        frames(case.perimeterMm, config)

    /** Synthetic arm of any perimeter (mm), e.g. adult arms for the adult test mode checks. */
    fun frames(perimeterMm: Double, config: MeasurementConfig = MeasurementConfig.DEFAULT): List<CapturedFrame> {
        val r = perimeterMm / (2 * PI)
        val zSurface = AXIS_DISTANCE_MM - r
        val halfWidthPx = F * r / sqrt(AXIS_DISTANCE_MM * AXIS_DISTANCE_MM - r * r)
        val intr = Intrinsics(F, F, W / 2.0, H / 2.0, W, H)
        val argb = render(halfWidthPx)
        val (y, u, v) = toYuv(argb)
        val depth = DepthMap(160, 120, IntArray(160 * 120) { Math.round(zSurface).toInt() }, IntArray(160 * 120) { 255 })
        val shoulder = Landmark(Point2(W / 2.0, 50.0), 0.99)
        val elbow = Landmark(Point2(W / 2.0, 430.0), 0.99)
        val evaluator = LiveFrameEvaluator(config, MeasurementMode.ARCORE)
        val luma = FloatArray(W * H) { (y.data[it].toInt() and 0xFF).toFloat() }
        return List(FRAMES) { i ->
            val pose = Pose(Point3.ZERO, Quaternion.IDENTITY)
            val snap = FrameSnapshot(1000L + 250L * i, true, pose, intr, y, u, v, W, H, depth)
            val e = evaluator.evaluate(FrameObservation(true, pose, intr, shoulder, elbow, depth, null, luma, 0.0))
            CapturedFrame(snap, e, shoulder, elbow, null, Angles.toRad(STEP_DEG * i))
        }
    }

    /** Skin-coloured vertical cylinder with shading and anti-aliased edges on a textured background. */
    private fun render(halfWidthPx: Double): IntArray {
        val out = IntArray(W * H)
        val cx = W / 2.0
        for (yy in 0 until H) for (xx in 0 until W) {
            val bg = intArrayOf(40 + (xx / 40 + yy / 40) % 2 * 18, 60 + (yy * 40 / H), 90)
            var r = bg[0].toDouble(); var g = bg[1].toDouble(); var b = bg[2].toDouble()
            if (yy in 30 until 450) {
                // Coverage of the pixel [xx, xx+1) by the band [cx - hw, cx + hw].
                val cover = (minOf(xx + 1.0, cx + halfWidthPx) - maxOf(xx.toDouble(), cx - halfWidthPx)).coerceIn(0.0, 1.0)
                if (cover > 0) {
                    val t = ((xx + 0.5 - cx) / halfWidthPx).coerceIn(-1.0, 1.0)
                    val shade = 0.75 + 0.25 * sqrt(1 - t * t) // rounded cylinder look
                    r = r * (1 - cover) + 190 * shade * cover
                    g = g * (1 - cover) + 140 * shade * cover
                    b = b * (1 - cover) + 110 * shade * cover
                }
            }
            out[yy * W + xx] = (0xFF shl 24) or (r.toInt() shl 16) or (g.toInt() shl 8) or b.toInt()
        }
        return out
    }

    /** ARGB → planar YUV 4:2:0 (full-range BT.601, inverse of YuvConverter). */
    private fun toYuv(argb: IntArray): Triple<YuvConverter.Plane, YuvConverter.Plane, YuvConverter.Plane> {
        val yb = ByteArray(W * H)
        val ub = ByteArray(W * H / 4)
        val vb = ByteArray(W * H / 4)
        for (i in argb.indices) {
            val p = argb[i]
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            yb[i] = clamp(0.299 * r + 0.587 * g + 0.114 * b).toByte()
        }
        for (cy in 0 until H / 2) for (cx in 0 until W / 2) {
            var us = 0.0; var vs = 0.0
            for (dy in 0..1) for (dx in 0..1) {
                val p = argb[(2 * cy + dy) * W + 2 * cx + dx]
                val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
                us += -0.168736 * r - 0.331264 * g + 0.5 * b + 128
                vs += 0.5 * r - 0.418688 * g - 0.081312 * b + 128
            }
            ub[cy * (W / 2) + cx] = clamp(us / 4).toByte()
            vb[cy * (W / 2) + cx] = clamp(vs / 4).toByte()
        }
        return Triple(YuvConverter.Plane(yb, W, 1), YuvConverter.Plane(ub, W / 2, 1), YuvConverter.Plane(vb, W / 2, 1))
    }

    private fun clamp(v: Double) = v.coerceIn(0.0, 255.0).toInt().let { if (abs(it) > 255) 255 else it }
}
