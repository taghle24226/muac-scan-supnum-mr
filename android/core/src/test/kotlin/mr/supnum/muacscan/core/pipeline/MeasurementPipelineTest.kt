package mr.supnum.muacscan.core.pipeline

import mr.supnum.muacscan.core.Synthetic
import mr.supnum.muacscan.core.classification.Classifier
import mr.supnum.muacscan.core.classification.NutritionClass
import mr.supnum.muacscan.core.classification.Oedema
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.KeyFrame
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.MeasurementResult
import mr.supnum.muacscan.core.model.PerimeterModel
import mr.supnum.muacscan.core.model.QualityFlags
import mr.supnum.muacscan.core.model.RejectionReason
import mr.supnum.muacscan.core.model.ScaleSource
import mr.supnum.muacscan.core.util.Angles
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MeasurementPipelineTest {
    private val focal = 1450.0
    private val pipeline = MeasurementPipeline()

    /**
     * Simulates a hand-held arc around an elliptic arm with exact perspective silhouettes.
     * θ passed to the pipeline is the camera direction β (see DECISIONS.md: φ absorbs the 90° shift).
     */
    private fun sweep(a: Double, b: Double, phi: Double, fromDeg: Double, toDeg: Double, n: Int, distance: Double = 620.0): List<KeyFrame> =
        List(n) { i ->
            val beta = Angles.toRad(fromDeg + (toDeg - fromDeg) * i / (n - 1))
            val v = Synthetic.ellipseView(a, b, phi, beta, distance, focal, samples = 4000)
            KeyFrame(v.widthPx, ScaleSource.Depth(v.zSurfaceMm, focal, 120), beta, timestampMs = i * 250L)
        }

    @Test
    fun `end-to-end cylinder - perimeter within 0_5 mm`() {
        val r = 125.0 / (2 * Math.PI)
        val res = pipeline.run(sweep(r, r, 0.0, 0.0, 80.0, 10), MeasurementMode.ARCORE)
        val ok = res as MeasurementResult.Success
        assertEquals(125.0, ok.rawPerimeterMm, 0.5)
        assertEquals(ok.rawPerimeterMm, ok.correctedMuacMm, 1e-12)
        assertEquals(10, ok.keyframesUsed)
        assertTrue(ok.uncertaintyMm < 5.0, "uncertainty ${ok.uncertaintyMm}")
    }

    @Test
    fun `end-to-end ellipse with 90 deg sweep - within 1_5 mm`() {
        val a = 23.0; val b = 17.5
        val truth = Synthetic.ramanujan(a, b)
        val ok = pipeline.run(sweep(a, b, 0.4, -20.0, 70.0, 12), MeasurementMode.ARCORE) as MeasurementResult.Success
        assertEquals(PerimeterModel.ELLIPSE, ok.model)
        assertEquals(truth, ok.rawPerimeterMm, 1.5)
        // Classification after the oedema question.
        val cls = Classifier.classify(ok.correctedMuacMm, Oedema.NO, ok.uncertaintyMm, MeasurementConfig.DEFAULT)
        assertEquals(if (ok.correctedMuacMm < 125) NutritionClass.MAM else NutritionClass.NORMAL, cls.nutritionClass)
    }

    @Test
    fun `calibration is applied`() {
        val cfg = MeasurementConfig(calibration = MeasurementConfig.Calibration(alpha = 1.02, betaMm = -3.0))
        val r = 20.0
        val ok = MeasurementPipeline(cfg).run(sweep(r, r, 0.0, 0.0, 80.0, 10), MeasurementMode.ARCORE) as MeasurementResult.Success
        assertEquals(1.02 * ok.rawPerimeterMm - 3.0, ok.correctedMuacMm, 1e-9)
    }

    @Test
    fun `narrow sweep falls back to circle with larger uncertainty`() {
        val r = 20.0
        val wide = pipeline.run(sweep(r, r, 0.0, 0.0, 80.0, 10), MeasurementMode.ARCORE) as MeasurementResult.Success
        val narrow = pipeline.run(sweep(r, r, 0.0, 0.0, 20.0, 10), MeasurementMode.ARCORE) as MeasurementResult.Success
        assertEquals(PerimeterModel.CIRCLE, narrow.model)
        assertTrue(narrow.uncertaintyMm > wide.uncertaintyMm)
        assertTrue(narrow.uncertaintyMm > 3.0)
    }

    @Test
    fun `card mode`() {
        // Width 40 mm seen at 0.1 mm/px → 400 px, constant (circle of radius 20 mm).
        val kfs = List(10) { i -> KeyFrame(400.0, ScaleSource.Card(0.1), Angles.toRad(8.0 * i)) }
        val ok = pipeline.run(kfs, MeasurementMode.CARD) as MeasurementResult.Success
        assertEquals(2 * Math.PI * 20.0, ok.rawPerimeterMm, 0.01)
        assertEquals(MeasurementMode.CARD, ok.mode)
        assertTrue(ok.uncertaintyMm >= MeasurementConfig.DEFAULT.uncertainty.cardModePenaltyMm)
    }

    @Test
    fun `frames that failed quality or lack depth are dropped`() {
        val good = sweep(20.0, 20.0, 0.0, 0.0, 80.0, 10)
        val bad = good.mapIndexed { i, k ->
            when (i) {
                0 -> k.copy(quality = QualityFlags(blurOk = false))
                1 -> k.copy(scale = ScaleSource.Depth(600.0, focal, 10))
                else -> k
            }
        }
        val ok = pipeline.run(bad, MeasurementMode.ARCORE) as MeasurementResult.Success
        assertEquals(8, ok.keyframesUsed)
    }

    @Test
    fun `rejections`() {
        assertEquals(RejectionReason.NOT_ENOUGH_KEYFRAMES, (pipeline.run(emptyList(), MeasurementMode.ARCORE) as MeasurementResult.Rejected).reason)
        val noDepth = sweep(20.0, 20.0, 0.0, 0.0, 80.0, 10).map { it.copy(scale = ScaleSource.Depth(600.0, focal, 5)) }
        assertEquals(RejectionReason.NOT_ENOUGH_DEPTH, (pipeline.run(noDepth, MeasurementMode.ARCORE) as MeasurementResult.Rejected).reason)
        val filtered = sweep(20.0, 20.0, 0.0, 0.0, 80.0, 10).mapIndexed { i, k ->
            k.copy(quality = QualityFlags(blurOk = i < 5))
        }
        assertEquals(RejectionReason.NOT_ENOUGH_KEYFRAMES, (pipeline.run(filtered, MeasurementMode.ARCORE) as MeasurementResult.Rejected).reason)
        val two = sweep(20.0, 20.0, 0.0, 0.0, 80.0, 2)
        assertEquals(RejectionReason.NOT_ENOUGH_KEYFRAMES, (pipeline.run(two, MeasurementMode.ARCORE) as MeasurementResult.Rejected).reason)
    }

    @Test
    fun `inconsistent widths are rejected, never displayed`() {
        // Alternating widths that no ellipse can explain (child moving between frames).
        val kfs = List(10) { i -> KeyFrame(if (i % 2 == 0) 300.0 else 420.0, ScaleSource.Card(0.1), Angles.toRad(8.0 * i)) }
        val res = pipeline.run(kfs, MeasurementMode.CARD)
        assertInstanceOf(MeasurementResult.Rejected::class.java, res)
        assertEquals(RejectionReason.INCONSISTENT_WIDTHS, (res as MeasurementResult.Rejected).reason)
    }
}
