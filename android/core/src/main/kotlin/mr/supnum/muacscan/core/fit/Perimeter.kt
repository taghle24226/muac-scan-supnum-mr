package mr.supnum.muacscan.core.fit

import kotlin.math.PI
import kotlin.math.sqrt

object Perimeter {
    /** Ramanujan's first approximation of the perimeter of an ellipse with semi-axes a, b (§5.5). */
    fun ramanujan(a: Double, b: Double): Double {
        require(a >= 0 && b >= 0) { "semi-axes must be non-negative" }
        return PI * (3 * (a + b) - sqrt((3 * a + b) * (a + 3 * b)))
    }

    /** Circle of the given diameter. */
    fun circle(diameter: Double): Double = PI * diameter
}
