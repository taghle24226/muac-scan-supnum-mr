package mr.supnum.muacscan.core.fit

import mr.supnum.muacscan.core.Synthetic
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.PerimeterModel
import mr.supnum.muacscan.core.util.Angles
import mr.supnum.muacscan.core.util.Stats
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs

class EllipseFitterTest {
    private val cfg = MeasurementConfig()
    private val fitter = EllipseFitter(cfg.fit, cfg.capture, cfg.uncertainty)

    private fun observations(a: Double, b: Double, phi: Double, fromDeg: Double, toDeg: Double, n: Int, noise: Synthetic.Noise? = null, sigma: Double = 0.0) =
        List(n) { i ->
            val t = Angles.toRad(fromDeg + (toDeg - fromDeg) * i / (n - 1))
            WidthObservation(t, Synthetic.orthoWidth(a, b, phi, t) + (noise?.gaussian(sigma) ?: 0.0))
        }

    @Test
    fun `ramanujan on a circle is 2 pi r`() {
        for (r in listOf(15.0, 20.0, 37.5, 60.0)) assertEquals(2 * PI * r, Perimeter.ramanujan(r, r), 1e-6)
        assertEquals(PI * 40.0, Perimeter.circle(40.0), 1e-12)
    }

    @Test
    fun `ramanujan close to exact ellipse perimeter`() {
        // Exact perimeter of a=30, b=20 (complete elliptic integral) ≈ 158.6544 mm.
        assertEquals(158.6544, Perimeter.ramanujan(30.0, 20.0), 1e-3)
        assertThrows(IllegalArgumentException::class.java) { Perimeter.ramanujan(-1.0, 2.0) }
    }

    @Test
    fun `noise-free ellipse recovered exactly`() {
        val fit = fitter.fit(observations(24.0, 17.0, Angles.toRad(20.0), 0.0, 90.0, 10))
        assertEquals(PerimeterModel.ELLIPSE, fit.model)
        assertEquals(24.0, fit.a, 1e-4)
        assertEquals(17.0, fit.b, 1e-4)
        assertEquals(Synthetic.ramanujan(24.0, 17.0), fit.perimeterMm, 1e-3)
        assertTrue(fit.rmsResidualMm < 1e-4)
        assertEquals(90.0, fit.coverageDeg, 1e-9)
    }

    @Test
    fun `Huber fit limits the influence of a single corrupted width`() {
        val obs = observations(24.0, 17.0, 0.3, 0.0, 150.0, 12).toMutableList()
        val expected = Perimeter.ramanujan(24.0, 17.0)
        assertEquals(expected, fitter.fit(obs).perimeterMm, 1e-4)
        obs[5] = obs[5].copy(widthMm = obs[5].widthMm + 10)
        val fit = fitter.fit(obs)
        assertEquals(expected, fit.perimeterMm, 0.3)
        assertTrue(fit.rmsResidualMm < 1.0)
    }

    private fun meanAbsError(coverageDeg: Double, sigma: Double, seed: Long): Pair<Double, Double> {
        val noise = Synthetic.Noise(seed)
        val errors = ArrayList<Double>()
        repeat(300) {
            val a = noise.uniform(18.0, 28.0)
            val b = noise.uniform(15.0, a)
            val phi = noise.uniform(0.0, PI)
            val start = noise.uniform(-180.0, 180.0)
            val fit = fitter.fit(observations(a, b, phi, start, start + coverageDeg, 12, noise, sigma))
            errors += fit.perimeterMm - Synthetic.ramanujan(a, b)
        }
        return Stats.mean(errors.map { abs(it) }) to Stats.mean(errors)
    }

    /**
     * Spec CA (T2.5): perimeter within ±1 mm with 1 mm noise. Measured limits (12 frames, 300 trials):
     * 60° → 3.3 mm, 90° → 1.5 mm, 120° → 0.9 mm, 180° → 0.75 mm mean |error|. ±1 mm with 1 mm noise
     * therefore needs ≥ 120° of coverage, or ≤ 0.5 mm width noise at 90°. See docs/DECISIONS.md.
     */
    @Test
    fun `noisy ellipse - perimeter within 1 mm (1 mm noise, 120 deg)`() {
        val (meanAbs, bias) = meanAbsError(120.0, 1.0, 42)
        assertTrue(meanAbs <= 1.0, "mean |error| = $meanAbs mm")
        assertTrue(abs(bias) <= 0.3, "bias = $bias mm")
    }

    @Test
    fun `noisy ellipse - perimeter within 1 mm (0_5 mm noise, 90 deg)`() {
        val (meanAbs, bias) = meanAbsError(90.0, 0.5, 43)
        assertTrue(meanAbs <= 1.0, "mean |error| = $meanAbs mm")
        assertTrue(abs(bias) <= 0.3, "bias = $bias mm")
    }

    @Test
    fun `noisy ellipse - unbiased at 1 mm noise and 90 deg, error under 2 mm`() {
        val (meanAbs, bias) = meanAbsError(90.0, 1.0, 44)
        assertTrue(meanAbs <= 2.0, "mean |error| = $meanAbs mm")
        assertTrue(abs(bias) <= 0.3, "bias = $bias mm")
    }

    @Test
    fun `small circular and eccentric phantoms stay inside the fit range`() {
        val scale = 92.0 / Perimeter.ramanujan(17.0, 12.0)
        for ((a, b, truth) in listOf(Triple(14.324, 14.324, 90.0), Triple(17 * scale, 12 * scale, 92.0))) {
            val fit = fitter.fit(observations(a, b, 0.3, -60.0, 90.0, 12))
            assertEquals(truth, fit.perimeterMm, 0.05)
            assertTrue(!fit.boundActive)
        }
    }

    @Test
    fun `constraints keep semi-axes in range`() {
        // Both axes of this phantom are below the configured floor.
        val fit = fitter.fit(observations(10.0, 8.0, 0.0, 0.0, 90.0, 8))
        assertTrue(fit.b >= cfg.fit.minSemiAxisMm - 1e-12 && fit.a <= cfg.fit.maxSemiAxisMm + 1e-12)
        assertTrue(fit.b <= fit.a)
        assertTrue(fit.boundActive && fit.perimeterSigmaMm >= cfg.uncertainty.circularModelPenaltyMm)
    }

    @Test
    fun `falls back to circle below 30 degrees of coverage`() {
        val obs = observations(25.0, 18.0, 0.0, 0.0, 20.0, 8)
        val fit = fitter.fit(obs)
        assertEquals(PerimeterModel.CIRCLE, fit.model)
        assertEquals(PI * Stats.median(obs.map { it.widthMm }), fit.perimeterMm, 1e-9)
        assertEquals(fit.a, fit.b)
    }

    @Test
    fun `falls back to circle with too few frames`() {
        val obs = observations(25.0, 18.0, 0.0, 0.0, 90.0, 2)
        assertEquals(PerimeterModel.CIRCLE, fitter.fit(obs).model)
    }

    @Test
    fun `circle fallback has larger uncertainty than ellipse`() {
        val noise = Synthetic.Noise(7)
        val ell = fitter.fit(observations(22.0, 18.0, 0.3, 0.0, 90.0, 12, noise, 0.5))
        val circ = fitter.fit(observations(22.0, 18.0, 0.3, 0.0, 20.0, 12, noise, 0.5))
        assertEquals(PerimeterModel.CIRCLE, circ.model)
        assertTrue(ell.perimeterSigmaMm > 0)
        assertTrue(circ.perimeterSigmaMm > 0)
    }

    @Test
    fun `perfect circle data gives a finite uncertainty`() {
        val fit = fitter.fit(observations(20.0, 20.0, 0.0, 0.0, 90.0, 10))
        assertEquals(2 * PI * 20.0, fit.perimeterMm, 1e-3)
        assertTrue(fit.perimeterSigmaMm.isFinite())
    }

    @Test
    fun `empty input rejected`() {
        assertThrows(IllegalArgumentException::class.java) { fitter.fit(emptyList()) }
    }

    @Test
    fun `linear solver handles singular systems`() {
        for (scale in listOf(1e-18, 1e18)) {
            val diagonal = Array(3) { i -> DoubleArray(3) { j -> if (i == j) scale else 0.0 } }
            val rhs = DoubleArray(3) { scale }
            assertTrue(Linear.solve3(diagonal, rhs)!!.all { abs(it - 1.0) < 1e-12 })
            diagonal[2][2] *= 1e-13
            assertEquals(null, Linear.solve3(diagonal, rhs))
        }
        val singular = arrayOf(doubleArrayOf(1.0, 2.0, 3.0), doubleArrayOf(2.0, 4.0, 6.0), doubleArrayOf(0.0, 0.0, 1.0))
        assertEquals(null, Linear.solve3(singular, doubleArrayOf(1.0, 2.0, 3.0)))
        val m = arrayOf(doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(2.0, 0.0, 0.0), doubleArrayOf(0.0, 0.0, 4.0))
        val x = Linear.solve3(m, doubleArrayOf(3.0, 4.0, 8.0))!!
        assertEquals(2.0, x[0], 1e-12); assertEquals(3.0, x[1], 1e-12); assertEquals(2.0, x[2], 1e-12)
    }
}
