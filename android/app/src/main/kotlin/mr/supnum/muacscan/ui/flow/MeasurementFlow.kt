package mr.supnum.muacscan.ui.flow

import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mr.supnum.muacscan.BuildConfig
import mr.supnum.muacscan.R
import mr.supnum.muacscan.capture.CapturedFrame
import mr.supnum.muacscan.core.classification.Classification
import mr.supnum.muacscan.core.classification.Classifier
import mr.supnum.muacscan.core.classification.Oedema
import mr.supnum.muacscan.core.data.MeasurementRecord
import mr.supnum.muacscan.core.data.Sex
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.MeasurementResult
import mr.supnum.muacscan.measure.MeasurementOutcome
import mr.supnum.muacscan.measure.SimulatedCapture
import mr.supnum.muacscan.ui.capture.CaptureScreen
import mr.supnum.muacscan.sync.SyncScheduler
import mr.supnum.muacscan.ui.common.container
import java.util.UUID

/** Child information entered on E2. */
data class ChildInfo(val ageMonths: Int, val sex: Sex, val householdCode: String?, val researchConsent: Boolean)

private sealed interface Step {
    data object Form : Step
    data object Instructions : Step
    data object Capture : Step
    data object Computing : Step
    data object Oedema : Step
    data object Result : Step
    data object Rejected : Step
}

/**
 * Measurement flow E2 → E3 → E4 → E5 → E6 → E7 (§2.1).
 * Holds the keyframes in memory only for the duration of the flow; no image is kept outside the
 * research mode (§2.4).
 */
@Composable
fun MeasurementFlow(
    onExit: () -> Unit,
    forceCardMode: Boolean = false,
    /** Debug builds only: replace the camera capture by a synthetic one (SimulatedCapture). */
    simulate: SimulatedCapture.Case? = null,
) {
    val c = container()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<Step>(Step.Form) }
    var child by remember { mutableStateOf<ChildInfo?>(null) }
    var frames by remember { mutableStateOf<List<CapturedFrame>>(emptyList()) }
    var mode by remember { mutableStateOf(MeasurementMode.ARCORE) }
    var outcome by remember { mutableStateOf<MeasurementOutcome?>(null) }
    var record by remember { mutableStateOf<MeasurementRecord?>(null) }
    var classification by remember { mutableStateOf<Classification?>(null) }
    val sessionId = remember { mutableStateOf(UUID.randomUUID().toString()) }
    var archived by remember { mutableStateOf(false) }

    fun researchMeta(tape: Double? = null, oedema: Oedema? = null): Map<String, Any?> {
        val ch = child!!
        val r = outcome?.result
        return linkedMapOf(
            "child" to linkedMapOf("age_months" to ch.ageMonths, "sex" to ch.sex.name),
            "result" to (r as? MeasurementResult.Success)?.let {
                linkedMapOf("raw_perimeter_mm" to it.rawPerimeterMm, "corrected_muac_mm" to it.correctedMuacMm, "uncertainty_mm" to it.uncertaintyMm,
                    "model" to it.model.name, "a_mm" to it.semiAxisAMm, "b_mm" to it.semiAxisBMm, "coverage_deg" to it.coverageDeg,
                    "fit_residual_mm" to it.fitResidualMm, "widths_mm" to it.widthsMm, "bound_active" to it.boundActive)
            },
            "rejection" to (r as? MeasurementResult.Rejected)?.let { "${it.reason}: ${it.detail}" },
            "oedema" to oedema?.name,
            "tape_muac_mm" to tape,
            "timings_ms" to outcome?.timings?.let { linkedMapOf("conversion" to it.conversionMs, "segmentation" to it.segmentationMs, "width" to it.widthMs, "fit" to it.fitMs, "total" to it.totalMs) },
            "keyframe_diagnostics" to outcome?.diagnostics?.map { d -> d?.let { linkedMapOf("width_px" to it.widthPx, "z_surface_mm" to it.zSurfaceMm, "depth_pixels" to it.reliableDepthPixels, "scan_lines" to it.validScanLines, "mm_per_px" to it.mmPerPx) } },
        )
    }

    fun researchOn() = c.research.enabled && child?.researchConsent == true

    suspend fun saveResearch(metadata: Map<String, Any?>): Boolean = try {
        withContext(Dispatchers.IO) { c.research.save(sessionId.value, frames, mode, metadata) }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("MuacScan", "Research archive write failed", e)
        Toast.makeText(context, R.string.research_write_failed, Toast.LENGTH_LONG).show()
        false
    }

    when (step) {
        Step.Form -> ChildFormScreen(
            researchEnabled = c.research.enabled,
            onCancel = onExit,
            onNext = { info ->
                // Simulated records are labelled so they can never be mistaken for real children.
                child = if (simulate != null) info.copy(householdCode = info.householdCode ?: "SIMULATION") else info
                step = Step.Instructions
            },
        )
        Step.Instructions -> mr.supnum.muacscan.ui.home.InstructionsScreen(onStart = { step = Step.Capture }, onBack = { step = Step.Form })
        Step.Capture -> if (simulate != null) {
            LaunchedEffect(simulate) {
                frames = withContext(Dispatchers.Default) { SimulatedCapture.frames(simulate, c.config) }
                mode = MeasurementMode.ARCORE
                step = Step.Computing
            }
            ComputingScreen()
        } else {
            CaptureScreen(
                onBack = { step = Step.Form },
                forceCardMode = forceCardMode,
                onCaptured = { f, m -> frames = f; mode = m; step = Step.Computing },
            )
        }
        Step.Computing -> {
            ComputingScreen()
            LaunchedEffect(frames) {
                val out = c.orchestrator.measure(frames, mode)
                outcome = out
                archived = researchOn() && saveResearch(researchMeta())
                step = if (out.result is MeasurementResult.Success) Step.Oedema else Step.Rejected
            }
        }
        Step.Oedema -> OedemaScreen { oedema ->
            val ok = outcome!!.result as MeasurementResult.Success
            val ch = child!!
            val cls = Classifier.classify(ok.correctedMuacMm, oedema, ok.uncertaintyMm, c.config, ch.ageMonths,
                limitedFit = ok.boundActive || ok.coverageDeg < c.config.capture.minCoverageDeg)
            classification = cls
            val r = MeasurementRecord(
                id = sessionId.value, timestampMs = System.currentTimeMillis(), ageMonths = ch.ageMonths, sex = ch.sex,
                householdCode = ch.householdCode, rawMuacMm = ok.rawPerimeterMm, correctedMuacMm = ok.correctedMuacMm,
                uncertaintyMm = ok.uncertaintyMm, nutritionClass = cls.nutritionClass, color = cls.color,
                needsTapeCheck = cls.needsTapeCheck, oedema = oedema, mode = ok.mode, model = ok.model,
                keyframesUsed = ok.keyframesUsed, coverageDeg = ok.coverageDeg, fitResidualMm = ok.fitResidualMm,
                computeMs = outcome!!.timings.totalMs, appVersion = BuildConfig.VERSION_NAME,
                researchSessionId = if (archived && researchOn()) sessionId.value else null,
            )
            record = r
            scope.launch {
                c.measurements.save(r)
                SyncScheduler.requestNow(context)
                if (archived && researchOn()) saveResearch(researchMeta(oedema = oedema))
            }
            step = Step.Result
        }
        Step.Result -> ResultScreen(
            record = record!!,
            classification = classification!!,
            onSaveTape = { tape ->
                record = record!!.copy(tapeMuacMm = tape)
                scope.launch {
                    c.measurements.setTape(record!!.id, tape)
                    SyncScheduler.requestNow(context)
                    if (archived && researchOn()) saveResearch(researchMeta(tape, record!!.oedema))
                }
            },
            onFinish = { frames = emptyList(); onExit() },
        )
        Step.Rejected -> RejectedScreen(
            result = outcome!!.result as MeasurementResult.Rejected,
            canExport = archived && researchOn(),
            onExport = { pin -> c.research.export(pin, sessionId.value)?.also { shareResearch(context, it) } != null },
            onRetry = { frames = emptyList(); outcome = null; sessionId.value = UUID.randomUUID().toString(); step = Step.Capture },
            onExit = { frames = emptyList(); onExit() },
        )
    }
}
