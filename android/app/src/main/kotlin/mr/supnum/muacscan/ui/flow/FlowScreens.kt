package mr.supnum.muacscan.ui.flow

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mr.supnum.muacscan.R
import mr.supnum.muacscan.audio.GuidanceAudio
import mr.supnum.muacscan.core.classification.Classification
import mr.supnum.muacscan.core.classification.Classifier
import mr.supnum.muacscan.core.classification.NutritionClass
import mr.supnum.muacscan.core.classification.Oedema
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
import java.io.File
import java.util.Locale

@Composable
private fun Page(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) { content() }
}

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
    Page {
        Text("🧒 " + stringResource(R.string.form_title), fontSize = 26.sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            age, { v -> age = v.filter { it.isDigit() }.take(3) }, label = { Text(stringResource(R.string.form_age), fontSize = 18.sp) },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.headlineSmall,
        )
        if (ageInt != null && !Classifier.isAgeInValidRange(ageInt, cfg)) {
            Text("⚠️ " + stringResource(R.string.form_age_warning), color = MaterialTheme.colorScheme.error, fontSize = 18.sp)
        }
        Text(stringResource(R.string.form_sex), fontSize = 18.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilterChip(sex == Sex.F, { sex = Sex.F }, label = { Text("♀ " + stringResource(R.string.form_girl), fontSize = 20.sp) })
            FilterChip(sex == Sex.M, { sex = Sex.M }, label = { Text("♂ " + stringResource(R.string.form_boy), fontSize = 20.sp) })
        }
        OutlinedTextField(
            household, { household = it.take(40) }, label = { Text(stringResource(R.string.form_household), fontSize = 18.sp) },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        CheckRow(consent, { consent = it }, "✍️ " + stringResource(R.string.form_consent))
        if (researchEnabled) CheckRow(research, { research = it }, "🔬 " + stringResource(R.string.form_research_consent))
        if (!consent) Text(stringResource(R.string.form_consent_required), color = MaterialTheme.colorScheme.error, fontSize = 18.sp)
        BigButton(
            stringResource(R.string.form_next),
            onClick = { onNext(ChildInfo(ageInt!!, sex!!, household.trim().ifEmpty { null }, researchEnabled && research)) },
            enabled = consent && ageInt != null && ageInt in 0..120 && sex != null,
        )
        BigOutlinedButton(stringResource(R.string.back), onCancel)
    }
}

/** Whole row toggles the box: large touch target (§3), one accessibility node. */
@Composable
private fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, text: String) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null)
        Text(text, fontSize = 18.sp, modifier = Modifier.padding(start = 12.dp))
    }
}

/** E5 — computing. */
@Composable
fun ComputingScreen() {
    Column(Modifier.fillMaxSize().safeDrawingPadding(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(Modifier.size(96.dp), strokeWidth = 8.dp)
        Text(stringResource(R.string.computing), fontSize = 24.sp, modifier = Modifier.padding(24.dp))
    }
}

/** E6 — bilateral pitting oedema question. */
@Composable
fun OedemaScreen(onAnswer: (Oedema) -> Unit) {
    Page {
        Text("🦶🦶 " + stringResource(R.string.oedema_question), fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.oedema_help), fontSize = 18.sp)
        BigButton(stringResource(R.string.oedema_yes), { onAnswer(Oedema.YES) }, color = colorOf(mr.supnum.muacscan.core.classification.ResultColor.RED))
        BigButton(stringResource(R.string.oedema_no), { onAnswer(Oedema.NO) })
        BigOutlinedButton(stringResource(R.string.oedema_unknown), { onAnswer(Oedema.UNKNOWN) })
    }
}

private fun classTexts(c: Classification): Pair<Int, Int> = when {
    c.decidedByOedema -> R.string.result_oedema to R.string.advice_sam
    c.nutritionClass == NutritionClass.SAM -> R.string.result_sam to R.string.advice_sam
    c.nutritionClass == NutritionClass.MAM -> R.string.result_mam to R.string.advice_mam
    else -> R.string.result_normal to R.string.advice_normal
}

/** E7 — result (§2.3): MUAC in mm, colour, class, advice, audio, tape check and tape entry (T5.3). */
@Composable
fun ResultScreen(record: MeasurementRecord, classification: Classification, onSaveTape: (Double?) -> Unit, onFinish: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val (titleRes, adviceRes) = classTexts(classification)
    val bg = colorOf(classification.color)
    val fg = onColorOf(classification.color)
    var tape by rememberSaveable { mutableStateOf(record.tapeMuacMm?.toString() ?: "") }
    var saved by remember { mutableStateOf(record.tapeMuacMm != null) }
    val settings = mr.supnum.muacscan.ui.common.container().settings
    val audio = remember { GuidanceAudio(context) { settings.state.value.audioLanguage.code } }
    LaunchedEffect(Unit) {
        val key = when {
            classification.decidedByOedema -> "result_oedema"
            else -> "result_" + classification.nutritionClass.name.lowercase(Locale.ROOT)
        }
        kotlinx.coroutines.delay(600) // let the TTS engine initialise
        audio.play(key, resources.getString(titleRes) + ". " + resources.getString(adviceRes))
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { audio.close() } }
    Page {
        Column(
            Modifier.fillMaxWidth().background(bg, RoundedCornerShape(16.dp)).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                String.format(Locale.ROOT, "%.0f mm", record.correctedMuacMm),
                fontSize = 64.sp, fontWeight = FontWeight.Bold, color = fg,
            )
            Text(stringResource(titleRes), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = fg)
            Text(stringResource(adviceRes), fontSize = 20.sp, color = fg)
        }
        if (classification.needsTapeCheck) {
            Text(
                "📏 " + stringResource(R.string.tape_check),
                fontSize = 24.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error,
            )
        }
        Text(stringResource(R.string.result_details, record.uncertaintyMm, record.keyframesUsed, record.coverageDeg), fontSize = 18.sp)
        OutlinedTextField(
            tape, { v -> tape = v.replace(',', '.').filter { it.isDigit() || it == '.' }.take(6); saved = false },
            label = { Text(stringResource(R.string.tape_entry), fontSize = 18.sp) },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
        )
        BigOutlinedButton(
            if (saved) stringResource(R.string.tape_saved) else stringResource(R.string.tape_save),
            { onSaveTape(tape.toDoubleOrNull()); saved = true },
            enabled = !saved && tape.toDoubleOrNull() != null,
        )
        BigButton(stringResource(R.string.finish), onFinish)
        Text(stringResource(R.string.disclaimer), fontSize = 18.sp)
    }
}

/** Measurement impossible: never show a number (§0 rule 7). Plan B export in research mode (T5.7). */
@Composable
fun RejectedScreen(result: MeasurementResult.Rejected, canExport: Boolean, onExport: (String) -> Boolean, onRetry: () -> Unit, onExit: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var exportFailed by remember { mutableStateOf(false) }
    val reason = when (result.reason) {
        RejectionReason.NOT_ENOUGH_KEYFRAMES -> R.string.rejected_keyframes
        RejectionReason.NOT_ENOUGH_DEPTH -> R.string.rejected_depth
        RejectionReason.INCONSISTENT_WIDTHS -> R.string.rejected_inconsistent
        RejectionReason.FIT_FAILED -> R.string.rejected_fit
    }
    Page {
        Text("⚠️ " + stringResource(R.string.rejected_title), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
        Text(stringResource(reason), fontSize = 20.sp)
        Text("📏 " + stringResource(R.string.rejected_use_tape), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        BigButton(stringResource(R.string.restart), onRetry)
        if (canExport) {
            OutlinedTextField(
                pin, { pin = it.filter { c -> c.isDigit() }.take(12) }, label = { Text(stringResource(R.string.research_pin), fontSize = 18.sp) },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth(),
            )
            BigOutlinedButton(stringResource(R.string.export_session), { exportFailed = !onExport(pin) }, enabled = PinHasher.isValidPin(pin))
            if (exportFailed) Text(stringResource(R.string.research_wrong_pin), color = MaterialTheme.colorScheme.error, fontSize = 18.sp)
        }
        BigOutlinedButton(stringResource(R.string.finish), onExit)
    }
}

fun shareResearch(context: Context, file: File) =
    shareFile(context, file, "application/zip", context.getString(R.string.export_session))

