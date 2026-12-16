package mr.supnum.muacscan.ui.flow

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import mr.supnum.muacscan.ui.common.BigButton
import mr.supnum.muacscan.ui.design.ScreenScaffold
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
import mr.supnum.muacscan.ui.capture.StandaloneCaptureScreen
import mr.supnum.muacscan.capture.StandaloneCapture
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
    class Saving(val write: suspend () -> Unit, val onSaved: () -> Unit) : Step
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
    /** EXPERIMENTAL standalone ArUco mode chosen in the settings: its own screen; never replaced by another mode. */
    standalone: Boolean = false,
    /** Debug builds only: replace the camera capture by a synthetic one (SimulatedCapture). */
    simulate: SimulatedCapture.Case? = null,
) {
    val c = container()
    val context = LocalContext.current

    var step by remember { mutableStateOf<Step>(Step.Form) }
    var child by remember { mutableStateOf<ChildInfo?>(null) }
    var frames by remember { mutableStateOf<List<CapturedFrame>>(emptyList()) }
    var standaloneCapture by remember { mutableStateOf<StandaloneCapture?>(null) }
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
            // Standalone ArUco (experimental): the research archive keeps the measurement data, not the view images.
            "images_archived" to (mode != MeasurementMode.STANDALONE_ARUCO),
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

    fun archiveWrite(metadata: Map<String, Any?>): () -> Unit {
        val id = sessionId.value
        val capture = frames.toList()
        val captureMode = mode
        return { c.research.save(id, capture, captureMode, metadata) }
    }

    // The phone's Back button does what the on-screen Back does (Instructions and Capture → child form), and it never
    // throws away a capture being measured or a computed measurement not saved yet (oedema answer required). Before,
    // it left the whole flow: child form and measurement were lost silently (FlowBackTest).
    BackHandler(enabled = step == Step.Instructions || step == Step.Capture || step == Step.Computing || step == Step.Oedema) {
        if (step == Step.Instructions || step == Step.Capture) step = Step.Form
    }
    when (val current = step) {
        is Step.Saving -> {
            var attempt by remember(current) { mutableStateOf(0) }
            var failed by remember(current) { mutableStateOf(false) }
            BackHandler { /* Retain the capture while its save is pending. */ }
            LaunchedEffect(current, attempt) {
                try {
                    withContext(Dispatchers.IO) { current.write() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("MuacScan", "Measurement save failed", e)
                    failed = true
                    return@LaunchedEffect
                }
                current.onSaved()
            }
            if (failed) {
                ScreenScaffold(title = stringResource(R.string.save_failed)) {
                    Text(stringResource(R.string.save_retry_help))
                    BigButton(stringResource(R.string.save_retry), { failed = false; attempt++ })
                }
            } else ComputingScreen()
        }
        Step.Form -> ChildFormScreen(
            researchEnabled = c.research.enabled,
            onCancel = onExit,
            onNext = { info ->
                // Simulated records are ALWAYS labelled so they can never be mistaken for real children, even when the
                // household field was filled in (it used to keep the typed code and lose the label).
                child = if (simulate != null) info.copy(householdCode = simulationLabel(info.householdCode)) else info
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
        } else if (standalone) {
            StandaloneCaptureScreen(
                onBack = { step = Step.Form },
                onCaptured = { cap -> standaloneCapture = cap; frames = emptyList(); mode = MeasurementMode.STANDALONE_ARUCO; step = Step.Computing },
            )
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
                val sa = standaloneCapture
                val out = if (mode == MeasurementMode.STANDALONE_ARUCO && sa != null) c.orchestrator.measureStandalone(sa)
                else c.orchestrator.measure(frames, mode)
                // The images of the views are released as soon as they are measured (no photo kept).
                standaloneCapture = null
                outcome = out
                val next = if (out.result is MeasurementResult.Success) Step.Oedema else Step.Rejected
                archived = false
                if (researchOn()) {
                    val write = archiveWrite(researchMeta())
                    step = Step.Saving({ write() }, { archived = true; step = next })
                } else step = next
            }
        }
        Step.Oedema -> OedemaScreen { oedema ->
            val ok = outcome!!.result as MeasurementResult.Success
            val ch = child!!
            val cls = Classifier.classify(ok.correctedMuacMm, oedema, ok.uncertaintyMm, c.config, ch.ageMonths,
                // EXPERIMENTAL standalone ArUco: always a tape check (thresholds from simulations only).
                limitedFit = ok.boundActive || ok.coverageDeg < c.config.capture.minCoverageDeg || ok.mode == MeasurementMode.STANDALONE_ARUCO)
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
            val writeArchive = if (archived && researchOn()) archiveWrite(researchMeta(oedema = oedema)) else null
            step = Step.Saving({
                writeArchive?.invoke()
                c.measurements.save(r)
            }, {
                record = r
                step = Step.Result
                runCatching { SyncScheduler.requestNow(context) }.onFailure { Log.w("MuacScan", "Sync scheduling failed", it) }
            })
        }
        Step.Result -> ResultScreen(
            record = record!!,
            classification = classification!!,
            simulated = simulate != null,
            onSaveTape = { tape ->
                val updated = record!!.copy(tapeMuacMm = tape)
                val writeArchive = if (archived && researchOn()) archiveWrite(researchMeta(tape, updated.oedema)) else null
                step = Step.Saving({
                    writeArchive?.invoke()
                    c.measurements.setTape(updated.id, tape)
                }, {
                    record = updated
                    step = Step.Result
                    runCatching { SyncScheduler.requestNow(context) }.onFailure { Log.w("MuacScan", "Sync scheduling failed", it) }
                })
            },
            onFinish = { frames = emptyList(); onExit() },
        )
        Step.Rejected -> RejectedScreen(
            result = outcome!!.result as MeasurementResult.Rejected,
            canExport = archived && researchOn(),
            onExport = { pin -> c.research.export(pin, sessionId.value) },
            onRetry = { frames = emptyList(); standaloneCapture = null; outcome = null; sessionId.value = UUID.randomUUID().toString(); step = Step.Capture },
            onExit = { frames = emptyList(); onExit() },
        )
    }
}

/** Household code of a simulated record: always starts with "SIMULATION"; a typed code is kept after it. */
internal fun simulationLabel(typed: String?): String {
    val t = typed?.trim().orEmpty()
    return if (t.isEmpty() || t == "SIMULATION" || t.startsWith("SIMULATION ")) t.ifEmpty { "SIMULATION" } else "SIMULATION $t"
}
