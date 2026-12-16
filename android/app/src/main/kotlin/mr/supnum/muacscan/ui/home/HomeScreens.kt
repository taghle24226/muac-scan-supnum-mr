package mr.supnum.muacscan.ui.home

import androidx.compose.ui.platform.testTag
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.ui.common.detectModes
import mr.supnum.muacscan.ui.common.modeNameText
import mr.supnum.muacscan.ui.common.modeReasonText

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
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
import mr.supnum.muacscan.ui.design.ActionTile
import mr.supnum.muacscan.ui.design.Choice
import mr.supnum.muacscan.ui.design.ChoiceRow
import mr.supnum.muacscan.ui.design.ListenButton
import mr.supnum.muacscan.ui.design.Notice
import mr.supnum.muacscan.ui.design.PictCircle
import mr.supnum.muacscan.ui.design.Pill
import mr.supnum.muacscan.ui.design.ScreenScaffold
import mr.supnum.muacscan.ui.design.SectionCard
import mr.supnum.muacscan.ui.design.StepDots
import mr.supnum.muacscan.ui.design.TapeStripe
import mr.supnum.muacscan.ui.theme.Brand

@Composable
fun Pictogram(res: Int, size: Int = 96, tint: Color = MaterialTheme.colorScheme.primary) =
    Icon(painterResource(res), contentDescription = null, tint = tint, modifier = Modifier.size(size.dp))

/** Interface and audio language choices. Changing the interface language recreates the Activity (RTL for Arabic). */
@Composable
fun LanguageChoice() {
    val settings = container().settings
    val state by settings.state.collectAsState()
    val activity: Activity? = LocalActivity.current
    SectionCard(title = stringResource(R.string.settings_ui_language), pict = R.drawable.pict_show_arm) {
        ChoiceRow {
            Choice("Français", state.uiLanguage == UiLanguage.FR) { settings.setUiLanguage(UiLanguage.FR); activity?.recreate() }
            Choice("العربية", state.uiLanguage == UiLanguage.AR) { settings.setUiLanguage(UiLanguage.AR); activity?.recreate() }
        }
    }
    SectionCard(title = stringResource(R.string.settings_audio_language), pict = R.drawable.pict_child_calm) {
        ChoiceRow {
            AudioLanguage.entries.forEach { l -> Choice(stringResource(audioName(l)), state.audioLanguage == l) { settings.setAudioLanguage(l) } }
        }
        VoiceCheck(state.audioLanguage)
    }
}

/**
 * Voice check for the chosen audio language: "Test the voice" button, and a clear warning when the
 * phone has no voice for it (with a shortcut to install it) or when recordings are still missing.
 */
@Composable
fun VoiceCheck(language: AudioLanguage) {
    val context = LocalContext.current
    val currentLanguage by rememberUpdatedState(language)
    val audio = remember { GuidanceAudio(context) { currentLanguage } }
    DisposableEffect(Unit) { onDispose { audio.close() } }
    var status by remember { mutableStateOf(GuidanceAudio.VoiceStatus.LOADING) }
    LaunchedEffect(language) {
        status = GuidanceAudio.VoiceStatus.LOADING
        while (true) { // the engine binds asynchronously; refresh also after "install voice"
            status = audio.status(language)
            delay(1500)
        }
    }
    ListenButton(stringResource(R.string.voice_test), Brand.GreenSoft, Brand.GreenDark) {
        audio.play(GuidanceAudio.resourceName(mr.supnum.muacscan.core.quality.GuidanceMessage.PERFECT), R.string.guidance_perfect)
    }
    val fallbackName = stringResource(if (language.ttsFallback == "ar") R.string.voice_lang_ar else R.string.voice_lang_fr)
    when (status) {
        GuidanceAudio.VoiceStatus.LOADING -> Unit
        GuidanceAudio.VoiceStatus.RECORDED -> Text(stringResource(R.string.voice_recorded), style = MaterialTheme.typography.bodyMedium, color = Brand.GreenDark)
        GuidanceAudio.VoiceStatus.READY -> Text(
            if (language.hasPhoneVoice) stringResource(R.string.voice_ready)
            else stringResource(R.string.voice_fallback, stringResource(audioName(language)), fallbackName),
            style = MaterialTheme.typography.bodyMedium, color = if (language.hasPhoneVoice) Brand.GreenDark else Brand.InkSoft,
        )
        GuidanceAudio.VoiceStatus.MISSING, GuidanceAudio.VoiceStatus.NO_ENGINE -> {
            Notice(stringResource(R.string.voice_missing, fallbackName), MaterialTheme.colorScheme.error)
            BigOutlinedButton(stringResource(R.string.voice_install), {
                val install = android.content.Intent(android.speech.tts.TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                val settingsIntent = android.content.Intent("com.android.settings.TTS_SETTINGS").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(install) }.recoverCatching { context.startActivity(settingsIntent) }
            })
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

/** E0 — first launch: language, 3-picture presentation, ARCore compatibility (§2.1). */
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
    val back = stringResource(R.string.back)
    // The phone's Back goes to the previous page, like the on-screen Back (it used to close the app mid-onboarding).
    androidx.activity.compose.BackHandler(enabled = page > 0) { page -= 1 }
    when (page) {
        0 -> ScreenScaffold(
            title = stringResource(R.string.onboarding_welcome),
            subtitle = stringResource(R.string.home_subtitle),
            pict = R.drawable.pict_arm_uncovered,
            headerExtra = { StepDots(0, 5) },
            bottomBar = { BigButton(stringResource(R.string.form_next), { page = 1 }) },
        ) { LanguageChoice() }
        in 1..3 -> {
            Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Brand.GreenDark, Brand.Green)))) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().statusBarsPadding().verticalScroll(rememberScrollState()).padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
                ) {
                    StepDots(page, 5)
                    AnimatedContent(page, transitionSpec = { (slideInHorizontally { it / 3 } + fadeIn()) togetherWith fadeOut() }, label = "intro") { p ->
                        val (pp, tt, xx) = intro[p - 1]
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            Box(Modifier.size(200.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                                Box(Modifier.size(150.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                                    Icon(painterResource(pp), contentDescription = null, tint = Brand.Green, modifier = Modifier.size(100.dp))
                                }
                            }
                            Text(stringResource(tt), style = MaterialTheme.typography.headlineLarge, color = Color.White, textAlign = TextAlign.Center)
                            Text(stringResource(xx), style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.92f), textAlign = TextAlign.Center)
                        }
                    }
                }
                TapeStripe(height = 10.dp)
                Column(Modifier.fillMaxWidth().background(Brand.Sand).navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigButton(stringResource(R.string.form_next), { page += 1 })
                    BigOutlinedButton(back, { page -= 1 })
                }
            }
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
            val r = result
            ScreenScaffold(
                title = stringResource(R.string.compat_title),
                pict = R.drawable.pict_tracking,
                headerExtra = { StepDots(4, 5) },
                bottomBar = if (r != null) ({ BigButton(stringResource(R.string.onboarding_start), { settings.setOnboardingDone(); onDone() }) }) else null,
            ) {
                SectionCard {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (r == null) {
                            CircularProgressIndicator(Modifier.size(72.dp), strokeWidth = 7.dp)
                            Text(stringResource(R.string.compat_checking), style = MaterialTheme.typography.titleMedium)
                        } else {
                            val good = r == Compatibility.DEPTH_OK
                            PictCircle(if (good) R.drawable.pict_ok else R.drawable.pict_card, 120.dp,
                                if (good) Brand.GreenSoft else Color(0xFFFBE7C4), if (good) Brand.Green else Brand.Ink)
                            Text(stringResource(compatText(r)), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                        }
                    }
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

/** E1 — home: hero with status pills, three big action tiles. */
@Composable
fun HomeScreen(onMeasure: () -> Unit, onHistory: () -> Unit, onSettings: () -> Unit) {
    val c = container()
    val state by c.settings.state.collectAsState()
    val modeText = when {
        state.mode == ModePreference.STANDALONE -> R.string.home_mode_standalone
        state.mode == ModePreference.CARD || state.depthSupported == false -> R.string.home_mode_card
        state.depthSupported == true -> R.string.home_mode_arcore
        else -> R.string.home_mode_unknown
    }
    ScreenScaffold(
        title = stringResource(R.string.app_name),
        subtitle = stringResource(R.string.home_subtitle),
        pict = R.drawable.pict_arm_uncovered,
        headerExtra = {
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(stringResource(R.string.offline_ok), Color.White, Brand.Green, pict = R.drawable.pict_ok)
                if (c.research.enabled) Pill(stringResource(R.string.research_on), Brand.Saffron, Brand.Ink)
            }
        },
    ) {
        ActionTile(R.drawable.pict_arm_uncovered, stringResource(R.string.home_new_measurement), stringResource(R.string.home_new_measurement_sub), emphasized = true, onClick = onMeasure)
        ActionTile(R.drawable.pict_ok, stringResource(R.string.home_history), stringResource(R.string.home_history_sub), onClick = onHistory)
        ActionTile(R.drawable.pict_tracking, stringResource(R.string.home_settings), stringResource(R.string.home_settings_sub), onClick = onSettings)
        Notice(stringResource(modeText), Brand.Green, if (modeText == R.string.home_mode_card) R.drawable.pict_card else R.drawable.pict_distance)
        Text(stringResource(R.string.disclaimer), style = MaterialTheme.typography.bodyMedium, color = Brand.InkSoft)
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
    var listenRound by remember { mutableIntStateOf(0) }
    val audio = remember { GuidanceAudio(context) { settings.state.value.audioLanguage } }
    DisposableEffect(Unit) { onDispose { audio.close() } }
    // Each instruction is read once, entirely, then the pictures keep cycling silently.
    // "Listen again" restarts the reading from the first instruction.
    LaunchedEffect(listenRound) {
        steps.forEachIndexed { i, (_, text, key) ->
            current = i
            val started = System.currentTimeMillis()
            audio.speak(key, text)
            delay((INSTRUCTION_STEP_MS - (System.currentTimeMillis() - started)).coerceAtLeast(INSTRUCTION_GAP_MS))
        }
        while (true) {
            current = (current + 1) % steps.size
            delay(INSTRUCTION_STEP_MS)
        }
    }
    ScreenScaffold(
        title = stringResource(R.string.instr_title),
        onBack = onBack, backLabel = stringResource(R.string.back),
        headerExtra = { StepDots(1, 6) },
        bottomBar = { BigButton(stringResource(R.string.instr_start), onStart) },
    ) {
        SectionCard {
            AnimatedContent(current, transitionSpec = { (slideInHorizontally { it / 4 } + fadeIn()) togetherWith fadeOut() }, label = "instr") { i ->
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    PictCircle(steps[i].first, 150.dp)
                    Text(stringResource(steps[i].second), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                }
            }
            ListenButton(stringResource(R.string.listen_again), Brand.GreenSoft, Brand.GreenDark) { listenRound++ }
        }
        steps.forEachIndexed { i, (pict, text, _) ->
            val active = i == current
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(if (active) Brand.GreenSoft else Color.Transparent).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                PictCircle(pict, 48.dp, if (active) Brand.Green else Brand.SandDeep, if (active) Color.White else Brand.InkSoft)
                Text(stringResource(text), style = MaterialTheme.typography.titleMedium, color = if (active) Brand.GreenDark else Brand.InkSoft)
            }
        }
    }
}

/** Time each instruction stays on screen (and its audio). UI pacing, not a measurement threshold. */
private const val INSTRUCTION_STEP_MS = 4000L
/** Pause after a long spoken instruction before the next one. */
private const val INSTRUCTION_GAP_MS = 700L

/** Only https:// URLs with a host are accepted (T7.1). */
fun isHttpsUrl(url: String): Boolean = runCatching { java.net.URI(url) }.getOrNull()?.let { it.scheme == "https" && !it.host.isNullOrBlank() } == true

/** E9 — settings: languages, mode, research (PIN), sync (sync flavor only, off by default), about. */
@Composable
fun SettingsScreen(onResearch: () -> Unit, onAbout: () -> Unit, onTools: () -> Unit, onBack: () -> Unit) {
    val settings = container().settings
    val state by settings.state.collectAsState()
    ScreenScaffold(
        title = stringResource(R.string.home_settings),
        subtitle = stringResource(R.string.home_settings_sub),
        onBack = onBack, backLabel = stringResource(R.string.back),
        pict = R.drawable.pict_tracking,
    ) {
        LanguageChoice()
        SectionCard(title = stringResource(R.string.settings_mode), pict = R.drawable.pict_card) {
            val context = LocalContext.current
            val modes = remember(state.depthSupported) { detectModes(context.applicationContext, state.depthSupported) }
            val standaloneOk = modes.first { it.mode == MeasurementMode.STANDALONE_ARUCO }.available
            ChoiceRow {
                Choice(stringResource(R.string.settings_mode_auto), state.mode == ModePreference.AUTO) { settings.setMode(ModePreference.AUTO) }
                Choice(stringResource(R.string.settings_mode_card), state.mode == ModePreference.CARD) { settings.setMode(ModePreference.CARD) }
            }
            // The experimental mode is offered only when this phone really can use it.
            if (standaloneOk || state.mode == ModePreference.STANDALONE) {
                ChoiceRow {
                    Choice(stringResource(R.string.settings_mode_standalone), state.mode == ModePreference.STANDALONE) { settings.setMode(ModePreference.STANDALONE) }
                }
                Notice(stringResource(R.string.mode_standalone_warning), MaterialTheme.colorScheme.error)
            }
            Text(stringResource(R.string.settings_modes_title), style = MaterialTheme.typography.titleSmall)
            modes.forEach { o ->
                val reasons = o.reasons.map { r -> stringResource(modeReasonText(r)) }.joinToString(" ")
                Text(
                    stringResource(modeNameText(o.mode)) + " — " + if (o.available) stringResource(R.string.mode_available)
                    else stringResource(R.string.mode_unavailable, reasons),
                    style = MaterialTheme.typography.bodyMedium, color = if (o.available) Brand.GreenDark else Brand.InkSoft,
                    modifier = Modifier.testTag("mode_" + o.mode.name),
                )
            }
            Text(
                stringResource(when (state.depthSupported) { true -> R.string.settings_depth_yes; false -> R.string.settings_depth_no; null -> R.string.settings_depth_unknown }),
                style = MaterialTheme.typography.bodyMedium, color = Brand.InkSoft,
            )
        }
        if (BuildConfig.SYNC_AVAILABLE) {
            SectionCard(title = stringResource(R.string.settings_sync), pict = R.drawable.pict_tracking) {
                val context = LocalContext.current
                var url by remember { mutableStateOf(state.syncUrl) }
                var token by remember { mutableStateOf(state.syncToken) }
                OutlinedTextField(url, { url = it.trim() }, label = { Text(stringResource(R.string.settings_sync_url)) },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
                    enabled = !state.syncEnabled)
                OutlinedTextField(token, { token = it.trim() }, label = { Text(stringResource(R.string.settings_sync_token)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !state.syncEnabled)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Switch(state.syncEnabled, { on ->
                        settings.setSync(on && isHttpsUrl(url), url, token)
                        SyncScheduler.apply(context, on && isHttpsUrl(url))
                    }, enabled = isHttpsUrl(url))
                    Text(stringResource(if (state.syncEnabled) R.string.settings_sync_on else R.string.settings_sync_off), style = MaterialTheme.typography.titleSmall)
                }
                Text(stringResource(R.string.settings_sync_note), style = MaterialTheme.typography.bodyMedium, color = Brand.InkSoft)
                if (!isHttpsUrl(url) && url.isNotEmpty()) Text(stringResource(R.string.settings_sync_https_only), color = MaterialTheme.colorScheme.error)
            }
        }
        ActionTile(R.drawable.pict_card, stringResource(R.string.research_title), stringResource(R.string.settings_research_sub), onClick = onResearch)
        ActionTile(R.drawable.pict_ok, stringResource(R.string.about_title), null, onClick = onAbout)
        ActionTile(R.drawable.pict_distance, stringResource(R.string.menu_phase1_tools), null, onClick = onTools)
    }
}
