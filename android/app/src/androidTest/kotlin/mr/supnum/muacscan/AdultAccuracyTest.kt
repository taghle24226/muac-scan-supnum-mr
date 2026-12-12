package mr.supnum.muacscan

import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.MeasurementResult
import mr.supnum.muacscan.measure.MeasurementOrchestrator
import mr.supnum.muacscan.measure.SimulatedCapture
import mr.supnum.muacscan.vision.ArmSegmenter
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * Adult test mode, whole computation on the phone (MobileSAM, depth in the mask, widths, ellipse):
 * synthetic arms of known circumference, rendered as exact pinhole images at 62 cm. Checks the
 * models, not the camera: real arms are checked against the tape (docs/TEST_PROCEDURES.md TP-Adulte).
 */
@RunWith(AndroidJUnit4::class)
class AdultAccuracyTest {
    @Test
    fun adultArmsOfKnownCircumferenceAreMeasured(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val config = MeasurementConfig.ADULT_TEST
        val sam = ArmSegmenter(context, config)
        val orchestrator = MeasurementOrchestrator({ sam }, config)
        val child = MeasurementOrchestrator({ sam }, MeasurementConfig.DEFAULT)
        val report = StringBuilder()
        val errors = ArrayList<Double>()
        for (truth in listOf(110.0, 120.0, 138.0)) { // reference: the child cases, child configuration
            val ok = child.measure(SimulatedCapture.frames(truth), MeasurementMode.ARCORE).result as? MeasurementResult.Success
            report.append(String.format(java.util.Locale.ROOT, "child truth %.0f mm -> %s\n", truth, ok?.let { String.format(java.util.Locale.ROOT, "%.1f mm (error %+.1f)", it.correctedMuacMm, it.correctedMuacMm - truth) } ?: "rejected"))
        }
        for (truth in listOf(220.0, 260.0, 300.0, 340.0, 380.0)) {
            val out = orchestrator.measure(SimulatedCapture.frames(truth, config), MeasurementMode.ARCORE)
            val ok = out.result as? MeasurementResult.Success
            assertTrue("$truth mm rejected: ${out.result}", ok != null)
            val err = ok!!.correctedMuacMm - truth
            report.append(String.format(java.util.Locale.ROOT, "truth %.0f mm -> %.1f mm (error %+.1f mm, ± %.1f, %d ms)\n", truth, ok.correctedMuacMm, err, ok.uncertaintyMm, out.timings.totalMs))
            errors += err
            report.append("   widths mm ${ok.widthsMm.map { Math.round(it) }} px ${out.diagnostics.map { d -> d?.widthPx?.let { Math.round(it) } }} z ${out.diagnostics.map { d -> d?.zSurfaceMm?.let { Math.round(it) } }} lines ${out.diagnostics.map { it?.validScanLines }}\n")
        }
        Log.i("AdultAccuracy", "\n$report")
        assertTrue(report.toString(), errors.all { abs(it) <= 5.0 })
    }
}
