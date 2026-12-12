package mr.supnum.muacscan.ui.flow

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mr.supnum.muacscan.R
import mr.supnum.muacscan.capture.CapturedFrame
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.MeasurementResult
import mr.supnum.muacscan.core.model.PerimeterModel
import mr.supnum.muacscan.data.AdultTestLog
import mr.supnum.muacscan.measure.MeasurementOutcome
import mr.supnum.muacscan.ui.capture.CaptureScreen
import mr.supnum.muacscan.ui.common.BigButton
import mr.supnum.muacscan.ui.common.BigOutlinedButton
import mr.supnum.muacscan.ui.common.container
import mr.supnum.muacscan.ui.design.CheckCard
import mr.supnum.muacscan.ui.design.Notice
import mr.supnum.muacscan.ui.design.ScreenScaffold
import mr.supnum.muacscan.ui.design.SectionCard
import mr.supnum.muacscan.ui.theme.Brand
import java.util.Locale
import kotlin.math.abs

/** Phase 1 objective on adult volunteers (§3): mean error ≤ 10 mm. Display only. */
private const val ADULT_TARGET_ERROR_MM = 10.0

/** Phase 1 repeatability objective (§3): 3 scans of the same arm within 5 mm. Display only. */
private const val ADULT_TARGET_SPREAD_MM = 5.0

private sealed interface AdultStep {
    data object Form : AdultStep
    data object Capture : AdultStep
    data object Computing : AdultStep
    data object Result : AdultStep
    data object Rejected : AdultStep
}

/** One scan of the volunteer, for the repeatability list. */
data class AdultScan(val attempt: Int, val muacMm: Double)

/**
 * Adult test mode (jury demonstrations, phase 1 volunteers): the same guided capture, segmentation
 * and geometry as the child flow, with [MeasurementConfig.ADULT_TEST] (adult arm size only).
 * Shows the measured arm circumference, the camera–arm distance and the scan details, and compares
 * with the tape. No WHO classification (valid for children 6–59 months only); results go to
 * [AdultTestLog], never to the children's history.
 */
@Composable
fun AdultTestFlow(onExit: () -> Unit, forceCardMode: Boolean = false) {
    val c = container()
    val context = LocalContext.current
    val log = remember { AdultTestLog(context.applicationContext) }
    var step by remember { mutableStateOf<AdultStep>(AdultStep.Form) }
    var volunteer by rememberSaveable { mutableStateOf("V01") }
    var tape by rememberSaveable { mutableStateOf("") }
    var frames by remember { mutableStateOf<List<CapturedFrame>>(emptyList()) }
    var mode by remember { mutableStateOf(MeasurementMode.ARCORE) }
    var outcome by remember { mutableStateOf<MeasurementOutcome?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val scans = remember { mutableStateListOf<AdultScan>() }
    var logged by remember { mutableStateOf(false) }

    fun distanceMm(o: MeasurementOutcome?): Double? =
        o?.diagnostics?.mapNotNull { it?.zSurfaceMm }?.sorted()?.let { if (it.isEmpty()) null else it[it.size / 2] }

    fun saveOnce() {
        val o = outcome ?: return
        if (logged) return
        logged = true
        log.append(volunteer, attempt, o.result, tape.toDoubleOrNull(), distanceMm(o), o.timings.totalMs)
    }

    fun scan() { frames = emptyList(); outcome = null; logged = false; attempt += 1; step = AdultStep.Capture }

    when (step) {
        AdultStep.Form -> AdultFormScreen(
            volunteer = volunteer, onVolunteer = { volunteer = it },
            tape = tape, onTape = { tape = it },
            savedCount = log.count(), onShare = { log.share(context) },
            onCancel = onExit,
            onStart = { scans.clear(); attempt = 0; scan() },
        )
        AdultStep.Capture -> CaptureScreen(
            onBack = { step = AdultStep.Form },
            forceCardMode = forceCardMode,
            onCaptured = { f, m -> frames = f; mode = m; step = AdultStep.Computing },
            config = MeasurementConfig.ADULT_TEST,
        )
        AdultStep.Computing -> {
            ComputingScreen()
            LaunchedEffect(frames) {
                val out = c.adultOrchestrator.measure(frames, mode)
                outcome = out
                val ok = out.result as? MeasurementResult.Success
                if (ok != null) {
                    scans += AdultScan(attempt, ok.correctedMuacMm)
                    step = AdultStep.Result
                } else {
                    withContext(Dispatchers.IO) { saveOnce() }
                    step = AdultStep.Rejected
                }
            }
        }
        AdultStep.Result -> AdultResultScreen(
            result = outcome!!.result as MeasurementResult.Success,
            distanceMm = distanceMm(outcome),
            computeMs = outcome!!.timings.totalMs,
            volunteer = volunteer,
            tape = tape, onTape = { tape = it },
            scans = scans,
            onAgain = { saveOnce(); scan() },
            onNext = { saveOnce(); volunteer = nextCode(volunteer); tape = ""; step = AdultStep.Form },
            onFinish = { saveOnce(); onExit() },
        )
        AdultStep.Rejected -> RejectedScreen(
            result = outcome!!.result as MeasurementResult.Rejected,
            canExport = false, onExport = { false },
            onRetry = { scan() },
            onExit = onExit,
        )
    }
}

/** V01 → V02, A9 → A10; codes without a trailing number get "2". */
internal fun nextCode(code: String): String {
    val digits = code.takeLastWhile { it.isDigit() }
    if (digits.isEmpty()) return code + "2"
    val next = (digits.toLong() + 1).toString().padStart(digits.length, '0')
    return code.dropLast(digits.length) + next
}

@Composable
fun AdultFormScreen(
    volunteer: String, onVolunteer: (String) -> Unit,
    tape: String, onTape: (String) -> Unit,
    savedCount: Int, onShare: () -> Unit,
    onCancel: () -> Unit, onStart: () -> Unit,
) {
    var consent by rememberSaveable { mutableStateOf(false) }
    ScreenScaffold(
        title = stringResource(R.string.adult_test),
        subtitle = stringResource(R.string.adult_test_sub),
        onBack = onCancel, backLabel = stringResource(R.string.back),
        pict = R.drawable.pict_show_arm,
        bottomBar = {
            BigButton(stringResource(R.string.adult_start), onStart, enabled = consent && volunteer.isNotBlank())
        },
    ) {
        Notice(stringResource(R.string.adult_explain), Brand.Saffron)
        SectionCard {
            OutlinedTextField(
                volunteer, { onVolunteer(it.filter { ch -> ch.isLetterOrDigit() || ch == '-' }.take(12)) },
                label = { Text(stringResource(R.string.adult_volunteer)) },
                singleLine = true, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                textStyle = MaterialTheme.typography.headlineSmall,
            )
            OutlinedTextField(
                tape, { v -> onTape(v.replace(',', '.').filter { it.isDigit() || it == '.' }.take(6)) },
                label = { Text(stringResource(R.string.adult_tape)) },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, textStyle = MaterialTheme.typography.headlineSmall,
            )
        }
        SectionCard(title = stringResource(R.string.adult_position_title), pict = R.drawable.pict_face_arm) {
            listOf(R.string.adult_position_1, R.string.adult_position_2, R.string.adult_position_3, R.string.adult_position_4).forEach {
                Text("• " + stringResource(it), style = MaterialTheme.typography.bodyLarge)
            }
        }
        CheckCard(consent, "✍️ " + stringResource(R.string.adult_consent)) { consent = it }
        if (savedCount > 0) BigOutlinedButton(stringResource(R.string.adult_share, savedCount), onShare)
    }
}

@Composable
fun AdultResultScreen(
    result: MeasurementResult.Success,
    distanceMm: Double?,
    computeMs: Long,
    volunteer: String,
    tape: String, onTape: (String) -> Unit,
    scans: List<AdultScan>,
    onAgain: () -> Unit, onNext: () -> Unit, onFinish: () -> Unit,
) {
    val tapeMm = tape.toDoubleOrNull()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 36.dp, bottomEnd = 36.dp))
                .background(Brand.GreenDark).statusBarsPadding().padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(stringResource(R.string.adult_result_title, volunteer), style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.85f))
            Text(String.format(Locale.ROOT, "%.0f mm", result.correctedMuacMm), fontSize = 76.sp, fontWeight = FontWeight.Black, color = Color.White)
            Text(stringResource(R.string.adult_uncertainty, result.uncertaintyMm), style = MaterialTheme.typography.titleMedium, color = Color.White)
            Text(stringResource(R.string.adult_not_diagnosis), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f), textAlign = TextAlign.Center)
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SectionCard(title = stringResource(R.string.adult_compare_title), pict = R.drawable.pict_distance) {
                OutlinedTextField(
                    tape, { v -> onTape(v.replace(',', '.').filter { it.isDigit() || it == '.' }.take(6)) },
                    label = { Text(stringResource(R.string.adult_tape)) },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, textStyle = MaterialTheme.typography.headlineSmall,
                )
                if (tapeMm != null && tapeMm > 0) {
                    val diff = result.correctedMuacMm - tapeMm
                    val ok = abs(diff) <= ADULT_TARGET_ERROR_MM
                    Text(stringResource(R.string.adult_diff, diff, 100 * diff / tapeMm), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Notice(
                        stringResource(if (ok) R.string.adult_diff_ok else R.string.adult_diff_far, ADULT_TARGET_ERROR_MM),
                        if (ok) Brand.Green else MaterialTheme.colorScheme.error,
                    )
                }
            }
            SectionCard(title = stringResource(R.string.adult_details_title), pict = R.drawable.pict_tracking) {
                Detail(
                    if (distanceMm != null) stringResource(R.string.adult_distance, distanceMm / 10)
                    else stringResource(R.string.adult_distance_unknown),
                )
                Detail(stringResource(if (result.mode == MeasurementMode.CARD) R.string.adult_scale_card else R.string.adult_scale_depth))
                Detail(stringResource(R.string.adult_keyframes, result.keyframesUsed, result.coverageDeg))
                Detail(
                    stringResource(
                        R.string.adult_model,
                        stringResource(if (result.model == PerimeterModel.ELLIPSE) R.string.adult_model_ellipse else R.string.adult_model_circle),
                        result.fitResidualMm, 2 * result.semiAxisAMm, 2 * result.semiAxisBMm,
                    ),
                )
                Detail(stringResource(R.string.adult_raw, result.rawPerimeterMm))
                Detail(stringResource(R.string.adult_time, computeMs / 1000.0))
            }
            if (scans.size > 1) {
                SectionCard(title = stringResource(R.string.adult_repeat_title), pict = R.drawable.pict_rotate) {
                    scans.forEach { Detail(stringResource(R.string.adult_repeat_item, it.attempt, it.muacMm)) }
                    val spread = scans.maxOf { it.muacMm } - scans.minOf { it.muacMm }
                    Notice(
                        stringResource(R.string.adult_spread, spread, ADULT_TARGET_SPREAD_MM),
                        if (spread <= ADULT_TARGET_SPREAD_MM) Brand.Green else MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BigButton(stringResource(R.string.adult_again), onAgain)
            BigOutlinedButton(stringResource(R.string.adult_next), onNext)
            BigOutlinedButton(stringResource(R.string.finish), onFinish)
        }
    }
}

@Composable
private fun Detail(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge, color = Brand.Ink)
}
