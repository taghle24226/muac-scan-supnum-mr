package mr.supnum.muacscan.ui.home

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import mr.supnum.muacscan.BuildConfig
import mr.supnum.muacscan.R
import mr.supnum.muacscan.ar.ArCompatibility
import mr.supnum.muacscan.ar.Compatibility
import mr.supnum.muacscan.audio.GuidanceAudio
import mr.supnum.muacscan.settings.AudioLanguage
import mr.supnum.muacscan.settings.ModePreference
import mr.supnum.muacscan.settings.UiLanguage
import mr.supnum.muacscan.sync.SyncScheduler
import mr.supnum.muacscan.ui.common.BigButton
import mr.supnum.muacscan.ui.common.BigOutlinedButton
import mr.supnum.muacscan.ui.common.container

@Composable
private fun Page(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) { content() }
}

@Composable
fun Pictogram(res: Int, size: Int = 96, tint: Color = MaterialTheme.colorScheme.primary) =
    Icon(painterResource(res), contentDescription = null, tint = tint, modifier = Modifier.size(size.dp))

@Composable
private fun Title(text: String) = Text(text, fontSize = 28.sp, fontWeight = FontWeight.Bold)

/** Interface language buttons: changing it recreates the Activity in the new language (RTL for Arabic). */
@Composable
fun LanguageChoice() {
    val settings = container().settings
    val state by settings.state.collectAsState()
    val activity: Activity? = LocalActivity.current
    Text(stringResource(R.string.settings_ui_language), fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FilterChip(state.uiLanguage == UiLanguage.FR, { settings.setUiLanguage(UiLanguage.FR); activity?.recreate() }, label = { Text("Français", fontSize = 20.sp) })
        FilterChip(state.uiLanguage == UiLanguage.AR, { settings.setUiLanguage(UiLanguage.AR); activity?.recreate() }, label = { Text("العربية", fontSize = 20.sp) })
    }
    Text(stringResource(R.string.settings_audio_language), fontSize = 20.sp, fontWeight = FontWeight.Bold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AudioLanguage.entries.forEach { l ->
            FilterChip(state.audioLanguage == l, { settings.setAudioLanguage(l) }, label = { Text(stringResource(audioName(l)), fontSize = 18.sp) })
        }
    }
}

fun audioName(l: AudioLanguage) = when (l) {
    AudioLanguage.FR -> R.string.audio_fr
    AudioLanguage.HASSANIYA -> R.string.audio_hassaniya
    AudioLanguage.PULAAR -> R.string.audio_pulaar
    AudioLanguage.SONINKE -> R.string.audio_soninke
    AudioLanguage.WOLOF -> R.string.audio_wolof
    AudioLanguage.ARABIC -> R.string.audio_arabic
}

/** E0 — first launch: language, 3-picture presentation, ARCore compatibility check (§2.1). */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val settings = container().settings
    val context = LocalContext.current
    var page by rememberSaveable { mutableIntStateOf(0) }
    val intro = listOf(
        Triple(R.drawable.pict_arm_uncovered, R.string.intro1_title, R.string.intro1_text),
        Triple(R.drawable.pict_rotate, R.string.intro2_title, R.string.intro2_text),
        Triple(R.drawable.pict_ok, R.string.intro3_title, R.string.intro3_text),
    )
    Page {
        when (page) {
            0 -> {
                Title(stringResource(R.string.onboarding_welcome))
                LanguageChoice()
                BigButton(stringResource(R.string.form_next), { page = 1 })
            }
            in 1..3 -> {
                val (pict, title, text) = intro[page - 1]
                Text("${page}/3", fontSize = 18.sp)
                Pictogram(pict, 140)
                Title(stringResource(title))
                Text(stringResource(text), fontSize = 20.sp)
                BigButton(stringResource(R.string.form_next), { page += 1 })
                BigOutlinedButton(stringResource(R.string.back), { page -= 1 })
            }
            else -> {
                var result by remember { mutableStateOf<Compatibility?>(null) }
                LaunchedEffect(Unit) {
                    val r = ArCompatibility.check(context)
                    when (r) {
                        Compatibility.DEPTH_OK -> settings.setDepthSupported(true)
                        Compatibility.NO_DEPTH, Compatibility.NOT_SUPPORTED -> settings.setDepthSupported(false)
                        else -> Unit
                    }
                    result = r
                }
                Title(stringResource(R.string.compat_title))
                val r = result
                if (r == null) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.compat_checking), fontSize = 20.sp)
                } else {
                    Pictogram(if (r == Compatibility.DEPTH_OK) R.drawable.pict_ok else R.drawable.pict_card, 120)
                    Text(stringResource(compatText(r)), fontSize = 20.sp)
                    BigButton(stringResource(R.string.onboarding_start), { settings.setOnboardingDone(); onDone() })
                }
            }
        }
    }
}

fun compatText(c: Compatibility) = when (c) {
    Compatibility.DEPTH_OK -> R.string.compat_depth_ok
    Compatibility.NO_DEPTH -> R.string.compat_no_depth
    Compatibility.NOT_SUPPORTED -> R.string.compat_not_supported
    Compatibility.NOT_INSTALLED -> R.string.compat_not_installed
    Compatibility.UNKNOWN -> R.string.compat_unknown
}

/** E1 — home: big buttons with pictograms, "offline OK" indicator. */
@Composable
fun HomeScreen(onMeasure: () -> Unit, onHistory: () -> Unit, onSettings: () -> Unit) {
    val c = container()
    val state by c.settings.state.collectAsState()
    Page {
        Title(stringResource(R.string.app_name))
        Row(
            Modifier.fillMaxWidth().background(Color(0xFFE8F5E9), RoundedCornerShape(12.dp)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Pictogram(R.drawable.pict_ok, 40, Color(0xFF1B5E20))
            Text(stringResource(R.string.offline_ok), fontSize = 20.sp, color = Color(0xFF1B5E20), fontWeight = FontWeight.Bold)
        }
        val modeText = when {
            state.mode == ModePreference.CARD || state.depthSupported == false -> R.string.home_mode_card
            state.depthSupported == true -> R.string.home_mode_arcore
            else -> R.string.home_mode_unknown
        }
        Text(stringResource(modeText), fontSize = 18.sp)
        if (c.research.enabled) Text("🔬 " + stringResource(R.string.research_on), fontSize = 18.sp, color = MaterialTheme.colorScheme.error)
        HomeButton(R.drawable.pict_arm_uncovered, stringResource(R.string.home_new_measurement), onMeasure, primary = true)
        HomeButton(R.drawable.pict_ok, stringResource(R.string.home_history), onHistory)
        HomeButton(R.drawable.pict_tracking, stringResource(R.string.home_settings), onSettings)
        Text(stringResource(R.string.disclaimer), fontSize = 18.sp)
    }
}

@Composable
private fun HomeButton(pict: Int, text: String, onClick: () -> Unit, primary: Boolean = false) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = if (primary) 96.dp else 72.dp)) {
        Icon(painterResource(pict), contentDescription = null, modifier = Modifier.size(48.dp))
        Text(text, fontSize = if (primary) 26.sp else 22.sp, modifier = Modifier.padding(start = 16.dp))
    }
}

/** E3 — instructions: looping pictograms + text, read aloud in the chosen audio language. */
@Composable
fun InstructionsScreen(onStart: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val settings = container().settings
    val steps = listOf(
        Triple(R.drawable.pict_arm_uncovered, R.string.instr_uncover, "instr_uncover"),
        Triple(R.drawable.pict_show_arm, R.string.instr_along_body, "instr_along_body"),
        Triple(R.drawable.pict_child_calm, R.string.instr_calm, "instr_calm"),
        Triple(R.drawable.pict_shade, R.string.instr_shade, "instr_shade"),
    )
    var current by remember { mutableIntStateOf(0) }
    val audio = remember { GuidanceAudio(context) { settings.state.value.audioLanguage.code } }
    DisposableEffect(Unit) { onDispose { audio.close() } }
    LaunchedEffect(Unit) {
        delay(500) // TTS initialisation
        while (true) {
            val (_, text, key) = steps[current]
            audio.play(key, resources.getString(text))
            delay(INSTRUCTION_STEP_MS)
            current = (current + 1) % steps.size
        }
    }
    Page {
        Title(stringResource(R.string.instr_title))
        Crossfade(targetState = current, label = "instructions") { i ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Pictogram(steps[i].first, 160)
                Text(stringResource(steps[i].second), fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
        }
        steps.forEachIndexed { i, (pict, text, _) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Pictogram(pict, 40, if (i == current) MaterialTheme.colorScheme.primary else Color.Gray)
                Text(stringResource(text), fontSize = 20.sp)
            }
        }
        BigButton(stringResource(R.string.instr_start), onStart)
        BigOutlinedButton(stringResource(R.string.back), onBack)
    }
}

/** Only https:// URLs with a host are accepted (T7.1). */
fun isHttpsUrl(url: String): Boolean = runCatching { java.net.URI(url) }.getOrNull()?.let { it.scheme == "https" && !it.host.isNullOrBlank() } == true

/** Time each instruction stays on screen (and its audio). UI pacing, not a measurement threshold. */
private const val INSTRUCTION_STEP_MS = 4000L

/** E9 — settings: languages, mode, research (PIN), sync (sync flavor only, off by default), about. */
@Composable
fun SettingsScreen(onResearch: () -> Unit, onAbout: () -> Unit, onTools: () -> Unit, onBack: () -> Unit) {
    val settings = container().settings
    val state by settings.state.collectAsState()
    Page {
        Title(stringResource(R.string.home_settings))
        LanguageChoice()
        HorizontalDivider()
        Text(stringResource(R.string.settings_mode), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilterChip(state.mode == ModePreference.AUTO, { settings.setMode(ModePreference.AUTO) }, label = { Text(stringResource(R.string.settings_mode_auto), fontSize = 18.sp) })
            FilterChip(state.mode == ModePreference.CARD, { settings.setMode(ModePreference.CARD) }, label = { Text(stringResource(R.string.settings_mode_card), fontSize = 18.sp) })
        }
        Text(
            stringResource(when (state.depthSupported) { true -> R.string.settings_depth_yes; false -> R.string.settings_depth_no; null -> R.string.settings_depth_unknown }),
            fontSize = 18.sp,
        )
        HorizontalDivider()
        BigOutlinedButton("🔬 " + stringResource(R.string.research_title), onResearch)
        if (BuildConfig.SYNC_AVAILABLE) {
            HorizontalDivider()
            Text(stringResource(R.string.settings_sync), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            val context = LocalContext.current
            var url by remember { mutableStateOf(state.syncUrl) }
            var token by remember { mutableStateOf(state.syncToken) }
            OutlinedTextField(url, { url = it.trim() }, label = { Text(stringResource(R.string.settings_sync_url), fontSize = 18.sp) },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
                enabled = !state.syncEnabled)
            OutlinedTextField(token, { token = it.trim() }, label = { Text(stringResource(R.string.settings_sync_token), fontSize = 18.sp) },
                singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !state.syncEnabled)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Switch(state.syncEnabled, { on ->
                    settings.setSync(on && isHttpsUrl(url), url, token)
                    SyncScheduler.apply(context, on && isHttpsUrl(url))
                }, enabled = isHttpsUrl(url))
                Text(stringResource(if (state.syncEnabled) R.string.settings_sync_on else R.string.settings_sync_off), fontSize = 18.sp)
            }
            Text(stringResource(R.string.settings_sync_note), fontSize = 18.sp)
            if (!isHttpsUrl(url) && url.isNotEmpty()) Text(stringResource(R.string.settings_sync_https_only), fontSize = 18.sp, color = MaterialTheme.colorScheme.error)
        }
        HorizontalDivider()
        BigOutlinedButton(stringResource(R.string.about_title), onAbout)
        BigOutlinedButton(stringResource(R.string.menu_phase1_tools), onTools)
        BigButton(stringResource(R.string.back), onBack)
    }
}
