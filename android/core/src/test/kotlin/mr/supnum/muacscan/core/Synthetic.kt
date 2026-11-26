package mr.supnum.muacscan.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Synthetic arm cross-sections seen by a pinhole camera, used across tests.
 * The arm axis is the world Z axis; the camera sits at distance D from the axis in the XY plane,
 * looking at the axis. The view direction angle is β (camera position = D·(cos β, sin β)).
 */
object Synthetic {
    /** Exact silhouette width (px) and front-surface depth (mm) of an ellipse section. */
    data class View(val widthPx: Double, val zSurfaceMm: Double)

    fun ellipseView(a: Double, b: Double, phi: Double, beta: Double, axisDistanceMm: Double, focalPx: Double, samples: Int = 20000): View {
        // Camera frame: forward f = −(cos β, sin β), lateral l = (−sin β, cos β).
        val fx = -cos(beta); val fy = -sin(beta)
        val lx = -sin(beta); val ly = cos(beta)
        val cx = axisDistanceMm * cos(beta); val cy = axisDistanceMm * sin(beta)
        var minT = Double.MAX_VALUE; var maxT = -Double.MAX_VALUE
        for (i in 0 until samples) {
            val t = 2 * PI * i / samples
            val ex = a * cos(t); val ey = b * sin(t)
            val px = ex * cos(phi) - ey * sin(phi) - cx
            val py = ex * sin(phi) + ey * cos(phi) - cy
            val depth = px * fx + py * fy
            val lat = px * lx + py * ly
            val tan = lat / depth
            if (tan < minT) minT = tan
            if (tan > maxT) maxT = tan
        }
        // Front surface along the optical axis: ellipse radius in direction β.
        val d = beta - phi
        val rAlong = 1.0 / sqrt(cos(d) * cos(d) / (a * a) + sin(d) * sin(d) / (b * b))
        return View(focalPx * (maxT - minT), axisDistanceMm - rAlong)
    }

    /** Orthographic width of the ellipse measured along direction θ (the spec model). */
    fun orthoWidth(a: Double, b: Double, phi: Double, theta: Double): Double {
        val c = cos(theta - phi); val s = sin(theta - phi)
        return 2 * sqrt(a * a * c * c + b * b * s * s)
    }

    /** Ramanujan's perimeter — duplicated here so tests do not depend on the code under test. */
    fun ramanujan(a: Double, b: Double) = PI * (3 * (a + b) - sqrt((3 * a + b) * (a + 3 * b)))

    /** Deterministic Gaussian noise (Box–Muller on a seeded LCG) to keep tests reproducible. */
    class Noise(seed: Long) {
        private val rnd = java.util.Random(seed)
        fun gaussian(sigma: Double) = rnd.nextGaussian() * sigma
        fun uniform(lo: Double, hi: Double) = lo + rnd.nextDouble() * (hi - lo)
    }
}
