package mr.supnum.muacscan.settings

import android.content.Context
import android.content.res.Configuration
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/** Interface languages (§2.7): full French and Arabic (right-to-left). */
enum class UiLanguage(val tag: String) { FR("fr"), AR("ar") }

/**
 * Audio languages (§2.7). Android has no voice for hassaniya, pulaar, soninké, wolof: those use
 * the recordings `res/raw/<code>_<message>.ogg` (docs/AUDIO_MESSAGES.md). Codes are ISO 639.
 * [ttsFallback] is the phone voice used while a recording is missing: Arabic for hassaniya
 * (an Arabic dialect), French for the others (language of administration and health training).
 */
enum class AudioLanguage(val code: String, val ttsFallback: String) {
    FR("fr", "fr"), ARABIC("ar", "ar"), HASSANIYA("mey", "ar"), PULAAR("fuc", "fr"), SONINKE("snk", "fr"), WOLOF("wo", "fr");

    val hasPhoneVoice get() = code == ttsFallback
}

/**
 * Measurement mode preference (E9): automatic = ARCore depth when supported, else card.
 * STANDALONE = EXPERIMENTAL ArUco card without ARCore; only chosen explicitly, never picked automatically.
 */
enum class ModePreference { AUTO, CARD, STANDALONE }

/** Persistent app settings (E0, E9). Everything stays on the phone. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    data class State(
        val onboardingDone: Boolean,
        val uiLanguage: UiLanguage,
        val audioLanguage: AudioLanguage,
        val mode: ModePreference,
        /** Result of the E0 compatibility check: null = unknown (ARCore not installed yet). */
        val depthSupported: Boolean?,
        /** Sync flavor only (phase 7). Off by default (§0 rule 2). */
        val syncEnabled: Boolean,
        val syncUrl: String,
        /** Optional bearer token for the sync server. */
        val syncToken: String,
    )

    private val _state = MutableStateFlow(read())
    val state: StateFlow<State> = _state

    private fun read(): State {
        val ui = prefs.getString(UI_LANG, null)?.let { runCatching { UiLanguage.valueOf(it) }.getOrNull() } ?: defaultUiLanguage()
        return readWith(ui)
    }

    private fun readWith(ui: UiLanguage) = State(
        onboardingDone = prefs.getBoolean(ONBOARDING, false),
        uiLanguage = ui,
        // By default the voice speaks the interface language.
        audioLanguage = prefs.getString(AUDIO_LANG, null)?.let { runCatching { AudioLanguage.valueOf(it) }.getOrNull() }
            ?: if (ui == UiLanguage.AR) AudioLanguage.ARABIC else AudioLanguage.FR,
        mode = prefs.getString(MODE, null)?.let { runCatching { ModePreference.valueOf(it) }.getOrNull() } ?: ModePreference.AUTO,
        depthSupported = if (prefs.contains(DEPTH)) prefs.getBoolean(DEPTH, false) else null,
        syncEnabled = prefs.getBoolean(SYNC, false),
        syncUrl = prefs.getString(SYNC_URL, "") ?: "",
        syncToken = prefs.getString(SYNC_TOKEN, "") ?: "",
    )

    private fun update(block: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit(commit = true) { block() }
        _state.value = read()
    }

    fun setOnboardingDone() = update { putBoolean(ONBOARDING, true) }
    /**
     * Changes the interface language. If the voice was the other phone-voice language (French ↔ Arabic),
     * it follows, so that an Arabic interface does not speak French by default; local languages are kept.
     */
    fun setUiLanguage(l: UiLanguage) = update {
        putString(UI_LANG, l.name)
        val audio = _state.value.audioLanguage
        if (audio == AudioLanguage.FR || audio == AudioLanguage.ARABIC) {
            putString(AUDIO_LANG, (if (l == UiLanguage.AR) AudioLanguage.ARABIC else AudioLanguage.FR).name)
        }
    }
    fun setAudioLanguage(l: AudioLanguage) = update { putString(AUDIO_LANG, l.name) }
    fun setMode(m: ModePreference) = update { putString(MODE, m.name) }
    fun setDepthSupported(v: Boolean) = update { putBoolean(DEPTH, v) }
    fun setSync(enabled: Boolean, url: String, token: String) = update {
        putBoolean(SYNC, enabled); putString(SYNC_URL, url); putString(SYNC_TOKEN, token)
    }

    /** Random installation id sent with synchronised measurements (no hardware identifier). */
    fun installId(): String = prefs.getString(INSTALL_ID, null) ?: java.util.UUID.randomUUID().toString().also { id ->
        prefs.edit(commit = true) { putString(INSTALL_ID, id) }
    }

    /** True when the EXPERIMENTAL standalone ArUco mode was chosen (it is never selected automatically). */
    fun standalone(): Boolean = _state.value.mode == ModePreference.STANDALONE

    /** True when the capture must use the ArUco card. */
    fun forceCard(): Boolean = _state.value.mode == ModePreference.CARD || _state.value.depthSupported == false

    companion object {
        const val FILE = "muac_settings"
        private const val ONBOARDING = "onboarding_done"
        private const val UI_LANG = "ui_language"
        private const val AUDIO_LANG = "audio_language"
        private const val MODE = "mode"
        private const val DEPTH = "depth_supported"
        private const val SYNC = "sync_enabled"
        private const val SYNC_URL = "sync_url"
        private const val SYNC_TOKEN = "sync_token"
        private const val INSTALL_ID = "install_id"

        private fun defaultUiLanguage() = if (Locale.getDefault().language == "ar") UiLanguage.AR else UiLanguage.FR

        /** Context with the chosen interface language (and RTL for Arabic), used by the Activity. */
        fun wrap(base: Context): Context {
            val stored = base.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(UI_LANG, null)
            val lang = stored?.let { runCatching { UiLanguage.valueOf(it) }.getOrNull() } ?: defaultUiLanguage()
            val locale = Locale.forLanguageTag(lang.tag)
            Locale.setDefault(locale)
            val config = Configuration(base.resources.configuration)
            config.setLocale(locale)
            config.setLayoutDirection(locale)
            return base.createConfigurationContext(config)
        }
    }
}
