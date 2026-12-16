package mr.supnum.muacscan.ui.flow

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mr.supnum.muacscan.R
import mr.supnum.muacscan.audio.GuidanceAudio
import mr.supnum.muacscan.core.classification.Classification
import mr.supnum.muacscan.core.classification.Classifier
import mr.supnum.muacscan.core.classification.NutritionClass
import mr.supnum.muacscan.core.classification.Oedema
import mr.supnum.muacscan.core.classification.ResultColor
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.data.MeasurementRecord
import mr.supnum.muacscan.core.data.PinHasher
import mr.supnum.muacscan.core.data.Sex
import mr.supnum.muacscan.core.model.MeasurementResult
import mr.supnum.muacscan.core.model.RejectionReason
import mr.supnum.muacscan.ui.common.BigButton
import mr.supnum.muacscan.ui.common.BigOutlinedButton
import mr.supnum.muacscan.ui.common.colorOf
import mr.supnum.muacscan.ui.common.onColorOf
import mr.supnum.muacscan.ui.common.shareFile
import mr.supnum.muacscan.ui.design.CheckCard
import mr.supnum.muacscan.ui.design.Choice
import mr.supnum.muacscan.ui.design.ChoiceRow
import mr.supnum.muacscan.ui.design.ListenButton
import mr.supnum.muacscan.ui.design.MuacGauge
import mr.supnum.muacscan.ui.design.Notice
import mr.supnum.muacscan.ui.design.PictCircle
import mr.supnum.muacscan.ui.design.ScreenScaffold
import mr.supnum.muacscan.ui.design.SectionCard
import mr.supnum.muacscan.ui.design.StepDots
import mr.supnum.muacscan.ui.design.TapeStripe
import mr.supnum.muacscan.ui.theme.Brand
import java.io.File
import java.util.Locale

/** Number of steps shown by the step dots (E2, E3, E4, E5, E6, E7). */
const val FLOW_STEPS = 6

/** E2 — child form: age 6–59 months, sex, optional household code, mandatory parental consent. */
@Composable
fun ChildFormScreen(researchEnabled: Boolean, onCancel: () -> Unit, onNext: (ChildInfo) -> Unit) {
    var age by rememberSaveable { mutableStateOf("") }
    var sex by rememberSaveable { mutableStateOf<Sex?>(null) }
    var household by rememberSaveable { mutableStateOf("") }
    var consent by rememberSaveable { mutableStateOf(false) }
    var research by rememberSaveable { mutableStateOf(false) }
    val ageInt = age.toIntOrNull()
    val cfg = MeasurementConfig.DEFAULT
    val canGo = consent && ageInt != null && ageInt in 0..120 && sex != null
    ScreenScaffold(
        title = stringResource(R.string.form_title),
        onBack = onCancel, backLabel = stringResource(R.string.back),
        pict = R.drawable.pict_child_calm,
        headerExtra = { StepDots(0, FLOW_STEPS) },
        bottomBar = {
            if (!consent) Text(stringResource(R.string.form_consent_required), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            BigButton(
                stringResource(R.string.form_next),
                onClick = { onNext(ChildInfo(ageInt!!, sex!!, household.trim().ifEmpty { null }, researchEnabled && research)) },
                enabled = canGo,
            )
        },
    ) {
        SectionCard {
            OutlinedTextField(
                age, { v -> age = v.filter { it.isDigit() }.take(3) }, label = { Text(stringResource(R.string.form_age)) },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.headlineSmall, shape = MaterialTheme.shapes.medium,
            )
            if (ageInt != null && !Classifier.isAgeInValidRange(ageInt, cfg)) {
                Notice("⚠️ " + stringResource(R.string.form_age_warning), Brand.Saffron)
            }
            Text(stringResource(R.string.form_sex), style = MaterialTheme.typography.titleMedium)
            ChoiceRow {
                Choice("♀ " + stringResource(R.string.form_girl), sex == Sex.F) { sex = Sex.F }
                Choice("♂ " + stringResource(R.string.form_boy), sex == Sex.M) { sex = Sex.M }
            }
            OutlinedTextField(
                household, { household = it.take(40) }, label = { Text(stringResource(R.string.form_household)) },
                singleLine = true, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
            )
        }
        CheckCard(consent, "✍️ " + stringResource(R.string.form_consent)) { consent = it }
        if (researchEnabled) CheckCard(research, "🔬 " + stringResource(R.string.form_research_consent)) { research = it }
    }
}

/** E5 — computing: pulsing pictogram on the brand gradient. */
@Composable
fun ComputingScreen() {
    val pulse = rememberInfiniteTransition(label = "pulse")
    val k by pulse.animateFloat(0.9f, 1.08f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "k")
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Brand.GreenDark, Brand.Green))).statusBarsPadding().navigationBarsPadding(),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StepDots(3, FLOW_STEPS)
        Box(Modifier.padding(32.dp).size(220.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(220.dp), color = Color.White, strokeWidth = 8.dp, trackColor = Color.White.copy(alpha = 0.15f))
            Box(Modifier.size(150.dp).scale(k).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.pict_arm_uncovered), null, tint = Brand.Green, modifier = Modifier.size(96.dp))
            }
        }
        Text(stringResource(R.string.computing), style = MaterialTheme.typography.headlineMedium, color = Color.White)
        TapeStripe(Modifier.padding(top = 32.dp, start = 48.dp, end = 48.dp), height = 10.dp)
    }
}

/** E6 — bilateral pitting oedema question. */
@Composable
fun OedemaScreen(onAnswer: (Oedema) -> Unit) {
    ScreenScaffold(
        title = stringResource(R.string.oedema_question),
        pict = R.drawable.pict_hold_still,
        headerExtra = { StepDots(4, FLOW_STEPS) },
    ) {
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("🦶🦶", fontSize = 48.sp)
                Text(stringResource(R.string.oedema_help), style = MaterialTheme.typography.bodyLarge)
            }
        }
        BigButton(stringResource(R.string.oedema_yes), { onAnswer(Oedema.YES) }, color = Brand.TapeRed)
        BigButton(stringResource(R.string.oedema_no), { onAnswer(Oedema.NO) })
        BigOutlinedButton(stringResource(R.string.oedema_unknown), { onAnswer(Oedema.UNKNOWN) })
    }
}

private fun classTexts(c: Classification): Pair<Int, Int> = when {
    c.decidedByOedema -> R.string.result_oedema to R.string.advice_sam
    c.nutritionClass == NutritionClass.SAM -> R.string.result_sam to R.string.advice_sam
    c.nutritionClass == NutritionClass.MAM -> R.string.result_mam to R.string.advice_mam
    c.nutritionClass == NutritionClass.INCOMPLETE -> R.string.result_incomplete to R.string.advice_incomplete
    c.nutritionClass == NutritionClass.OUT_OF_RANGE -> R.string.result_out_of_range to R.string.advice_out_of_range
    else -> R.string.result_normal to R.string.advice_normal
}

/** E7 — result (§2.3): big MUAC, WHO colour, class, advice, tape gauge, audio, tape check and entry (T5.3). */
@Composable
fun ResultScreen(
    record: MeasurementRecord, classification: Classification, onSaveTape: (Double?) -> Unit, onFinish: () -> Unit,
    /** Synthetic arm (team tools): said on the result itself, so a screenshot can never pass for a real measurement. */
    simulated: Boolean = false,
) {
    val context = LocalContext.current
    val (titleRes, adviceRes) = classTexts(classification)
    val bg = colorOf(classification.color)
    val fg = onColorOf(classification.color)
    var tape by rememberSaveable { mutableStateOf(record.tapeMuacMm?.toString() ?: "") }
    val saved = record.tapeMuacMm != null && tape.toDoubleOrNull() == record.tapeMuacMm
    val settings = mr.supnum.muacscan.ui.common.container().settings
    val audio = remember { GuidanceAudio(context) { settings.state.value.audioLanguage } }
    val audioKey = if (classification.decidedByOedema) "result_oedema" else "result_" + classification.nutritionClass.name.lowercase(Locale.ROOT)
    LaunchedEffect(Unit) { audio.play(audioKey, titleRes, adviceRes) }
    DisposableEffect(Unit) { onDispose { audio.close() } }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Coloured hero: the class colour IS the message.
        Column(
            Modifier.fillMaxWidth()
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(bottomStart = 36.dp, bottomEnd = 36.dp))
                .background(bg).statusBarsPadding().padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StepDots(5, FLOW_STEPS, onDark = classification.color != ResultColor.YELLOW)
            Text(stringResource(R.string.result_title), style = MaterialTheme.typography.titleMedium, color = fg.copy(alpha = 0.85f))
            if (simulated) {
                Text(
                    stringResource(R.string.result_simulated), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    color = Brand.Ink, textAlign = TextAlign.Center,
                    modifier = Modifier.clip(MaterialTheme.shapes.medium).background(Color.White).padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
            Text(stringResource(R.string.muac_mm_value, record.correctedMuacMm), fontSize = 76.sp, fontWeight = FontWeight.Black, color = fg)
            Text(stringResource(titleRes), style = MaterialTheme.typography.headlineSmall, color = fg, textAlign = TextAlign.Center)
            Text(stringResource(adviceRes), style = MaterialTheme.typography.bodyLarge, color = fg, textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
            ListenButton(stringResource(R.string.listen_again), fg.copy(alpha = 0.16f), fg, Modifier.padding(top = 6.dp)) { audio.play(audioKey, titleRes, adviceRes) }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (classification.needsTapeCheck) {
                Notice("📏 " + stringResource(R.string.tape_check), MaterialTheme.colorScheme.error)
            }
            if (record.mode == mr.supnum.muacscan.core.model.MeasurementMode.STANDALONE_ARUCO) {
                Notice(stringResource(R.string.result_standalone_note), MaterialTheme.colorScheme.error)
            }
            SectionCard(title = stringResource(R.string.result_gauge_label)) {
                if (classification.color != ResultColor.NEUTRAL) {
                    MuacGauge(record.correctedMuacMm, record.uncertaintyMm, Modifier.fillMaxWidth())
                }
                Text(stringResource(R.string.result_details, record.uncertaintyMm, record.keyframesUsed, record.coverageDeg), style = MaterialTheme.typography.bodyMedium, color = Brand.InkSoft)
            }
            SectionCard(title = stringResource(R.string.tape_card_title), pict = R.drawable.pict_distance) {
                OutlinedTextField(
                    tape, { v -> tape = v.replace(',', '.').filter { it.isDigit() || it == '.' }.take(6) },
                    label = { Text(stringResource(R.string.tape_entry)) },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium, textStyle = MaterialTheme.typography.headlineSmall,
                )
                BigOutlinedButton(
                    if (saved) stringResource(R.string.tape_saved) else stringResource(R.string.tape_save),
                    { onSaveTape(tape.toDoubleOrNull()) },
                    enabled = !saved && tape.toDoubleOrNull() != null,
                )
            }
            Text(stringResource(R.string.disclaimer), style = MaterialTheme.typography.bodyMedium, color = Brand.InkSoft)
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
            BigButton(stringResource(R.string.finish), onFinish)
        }
    }
}

/** Measurement impossible: never show a number (§0 rule 7). Plan B export in research mode (T5.7). */
@Composable
fun RejectedScreen(result: MeasurementResult.Rejected, canExport: Boolean, onExport: suspend (String) -> File?, onRetry: () -> Unit, onExit: () -> Unit) {
    var pin by remember { mutableStateOf("") }

    val reason = when (result.reason) {
        RejectionReason.NOT_ENOUGH_KEYFRAMES -> R.string.rejected_keyframes
        RejectionReason.NOT_ENOUGH_DEPTH -> R.string.rejected_depth
        RejectionReason.INCONSISTENT_WIDTHS -> R.string.rejected_inconsistent
        RejectionReason.FIT_FAILED -> R.string.rejected_fit
        RejectionReason.INFERENCE_FAILED -> R.string.rejected_inference
        RejectionReason.CALIBRATION_UNAVAILABLE -> R.string.rejected_calibration
        RejectionReason.ARM_OR_CARD_MOVED -> R.string.rejected_moved
        RejectionReason.CARD_TOO_FAR -> R.string.rejected_card_far
        RejectionReason.COVERAGE_TOO_SMALL -> R.string.rejected_coverage
        RejectionReason.IMPLAUSIBLE_SECTION -> R.string.rejected_section
    }
    ScreenScaffold(
        title = stringResource(R.string.rejected_title),
        pict = R.drawable.pict_hold_still,
        bottomBar = {
            BigButton(stringResource(R.string.restart), onRetry)
            BigOutlinedButton(stringResource(R.string.finish), onExit)
        },
    ) {
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                PictCircle(R.drawable.pict_hold_still, 64.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.12f), MaterialTheme.colorScheme.error)
                Text(stringResource(reason), style = MaterialTheme.typography.bodyLarge)
            }
        }
        Notice("📏 " + stringResource(R.string.rejected_use_tape), Brand.Green)
        if (canExport) {
            SectionCard(title = stringResource(R.string.export_session), pict = R.drawable.pict_card) {
                OutlinedTextField(
                    pin, { pin = it.filter { c -> c.isDigit() }.take(12) }, label = { Text(stringResource(R.string.research_pin)) },
                    singleLine = true,
                    // Keep PIN masking with the existing string-based digit filter.
                    visualTransformation = @Suppress("DEPRECATION") PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth(),
                )
                ExportButton(stringResource(R.string.export_session), "application/zip", PinHasher.isValidPin(pin)) { onExport(pin) }
            }
        }
    }
}

/** A null result means invalid PIN. All other export and share failures are retryable. */
@Composable
internal fun ExportButton(title: String, mime: String, enabled: Boolean, export: suspend () -> File?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    BigButton(title, {
        if (!busy) {
            busy = true
            error = null
            scope.launch {
                try {
                    val file = export()
                    if (file == null) error = R.string.research_wrong_pin
                    else shareFile(context, file, mime, title)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    error = R.string.export_failed
                } finally {
                    busy = false
                }
            }
        }
    }, enabled = enabled && !busy)
    error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
}
