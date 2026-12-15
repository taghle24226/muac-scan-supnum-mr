package mr.supnum.muacscan.audio

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.annotation.StringRes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import mr.supnum.muacscan.core.quality.GuidanceMessage
import mr.supnum.muacscan.settings.AudioLanguage
import mr.supnum.muacscan.ui.capture.GuidanceTexts
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Spoken guidance (T4.5, §2.7).
 *
 * 1. A recording `res/raw/<code>_<message>.ogg` is played when the team has provided it (empty files
 *    are placeholders, docs/AUDIO_MESSAGES.md). Hassaniya, pulaar, soninké and wolof have no Android
 *    voice, so recordings are the only way to speak them natively.
 * 2. Otherwise the phone's text-to-speech engine reads the message **in the voice language**, not the
 *    interface language: texts come from the fr/ar resources of [AudioLanguage.ttsFallback]
 *    (hassaniya → Arabic, other local languages → French until their recordings exist).
 *    An offline voice is preferred; the text is generic guidance, never patient data.
 *
 * Messages requested before the engine is ready are kept and spoken as soon as it is (the last one wins).
 * Rate limiting stays in core `GuidanceAnnouncer`; this class only plays.
 */
class GuidanceAudio(context: Context, private val language: () -> AudioLanguage) : AutoCloseable {
    private val app = context.applicationContext
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val localized = ConcurrentHashMap<String, Resources>()
    private val waiters = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private var player: MediaPlayer? = null
    private var playerDone: CompletableDeferred<Unit>? = null
    private var tts: TextToSpeech? = null
    @Volatile private var engineStatus: Int? = null // null = initialising
    private var pending: Request? = null
    private var utteranceSeq = 0
    private var closed = false

    private class Request(val name: String, val texts: IntArray, val done: CompletableDeferred<Unit>)

    init {
        tts = TextToSpeech(app) { status ->
            engineStatus = status
            if (status == TextToSpeech.SUCCESS) {
                tts?.apply {
                    setAudioAttributes(attributes)
                    setSpeechRate(SPEECH_RATE)
                    setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String) = Unit
                        override fun onDone(id: String) { waiters.remove(id)?.complete(Unit) }
                        @Deprecated("API < 21") override fun onError(id: String) { waiters.remove(id)?.complete(Unit) }
                        override fun onError(id: String, errorCode: Int) { waiters.remove(id)?.complete(Unit) }
                        override fun onStop(id: String, interrupted: Boolean) { waiters.remove(id)?.complete(Unit) }
                    })
                }
            } else {
                Log.w(TAG, "text-to-speech engine unavailable (status $status)")
            }
            synchronized(this) { pending?.let { pending = null; start(it) } }
        }
    }

    /** Guidance message on the capture screen (fire and forget). */
    fun play(message: GuidanceMessage) {
        play(resourceName(message), GuidanceTexts.text(message))
    }

    /** Plays message [name]; [texts] (string resources) are read aloud if no recording exists. */
    fun play(name: String, @StringRes vararg texts: Int) {
        enqueue(Request(name, texts, CompletableDeferred()))
    }

    /** Same as [play] but suspends until the message has been spoken (or [MAX_MESSAGE_MS]). */
    suspend fun speak(name: String, @StringRes vararg texts: Int) {
        val r = Request(name, texts, CompletableDeferred())
        enqueue(r)
        withTimeoutOrNull(MAX_MESSAGE_MS) { r.done.await() }
    }

    /** Stops whatever is being spoken. */
    @Synchronized
    fun stop() {
        pending?.done?.complete(Unit); pending = null
        releasePlayer()
        tts?.stop()
        waiters.values.forEach { it.complete(Unit) }; waiters.clear()
    }

    @Synchronized
    private fun enqueue(r: Request) {
        if (closed) { r.done.complete(Unit); return }
        stop()
        if (!hasRecording(r.name) && engineStatus == null) {
            pending = r // engine still starting: speak as soon as it is ready
        } else {
            start(r)
        }
    }

    @Synchronized
    private fun start(r: Request) {
        if (closed) { r.done.complete(Unit); return }
        val lang = language()
        val resId = recordingId(lang.code, r.name)
        if (resId != 0) {
            val mp = MediaPlayer.create(app, resId, attributes, audioSessionId())
            if (mp != null) {
                player = mp
                playerDone = r.done
                mp.setOnCompletionListener { releasePlayer() }
                mp.setOnErrorListener { _, _, _ -> releasePlayer(); true }
                mp.start()
                return
            }
        }
        val engine = tts
        if (engine == null || engineStatus != TextToSpeech.SUCCESS || selectVoice(engine, lang.ttsFallback) == VoiceStatus.MISSING) {
            Log.w(TAG, "no audio for ${lang.code}_${r.name}")
            r.done.complete(Unit)
            return
        }
        val res = resourcesFor(lang.ttsFallback)
        val text = r.texts.joinToString(". ") { res.getString(it).trimEnd('.', ' ') }
        val id = "${r.name}#${utteranceSeq++}"
        waiters[id] = r.done
        if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), id) != TextToSpeech.SUCCESS) waiters.remove(id)?.complete(Unit)
    }

    /** Voice availability for [language], for the settings screen. Call after the engine is ready. */
    @Synchronized
    fun status(language: AudioLanguage): VoiceStatus {
        val engine = tts
        return when {
            hasAllRecordings(language) -> VoiceStatus.RECORDED
            engineStatus == null -> VoiceStatus.LOADING
            engine == null || engineStatus != TextToSpeech.SUCCESS -> VoiceStatus.NO_ENGINE
            else -> selectVoice(engine, language.ttsFallback)
        }
    }

    /** Chooses an installed voice for [tag] ("fr"/"ar"), offline ones first. */
    private fun selectVoice(engine: TextToSpeech, tag: String): VoiceStatus {
        val locale = Locale.forLanguageTag(tag)
        val voices = runCatching { engine.voices }.getOrNull().orEmpty()
            .filter { it.locale.language == locale.language }
            .filterNot { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in it.features }
        val offline = voices.filterNot { it.isNetworkConnectionRequired }.maxByOrNull { it.quality }
        if (offline == null) return VoiceStatus.MISSING
        return runCatching {
            if (engine.voice?.name != offline.name && engine.setVoice(offline) != TextToSpeech.SUCCESS) {
                return VoiceStatus.MISSING
            }
            val selected = engine.voice
            if (selected != null && selected.name == offline.name && !selected.isNetworkConnectionRequired &&
                selected.locale.language == locale.language && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in selected.features
            ) VoiceStatus.READY else VoiceStatus.MISSING
        }.getOrDefault(VoiceStatus.MISSING)
    }

    private fun resourcesFor(tag: String): Resources = localized.getOrPut(tag) {
        val config = Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
        app.createConfigurationContext(config).resources
    }

    private fun hasRecording(name: String) = recordingId(language().code, name) != 0

    private fun hasAllRecordings(l: AudioLanguage) = MESSAGES.all { recordingId(l.code, it) != 0 }

    /** Resource id of a non-empty recording, or 0. */
    @android.annotation.SuppressLint("DiscouragedApi") // recordings are optional per language (docs/AUDIO_MESSAGES.md)
    private fun recordingId(code: String, name: String): Int {
        val id = app.resources.getIdentifier("${code}_$name", "raw", app.packageName)
        if (id == 0) return 0
        val nonEmpty = runCatching { app.resources.openRawResourceFd(id)?.use { it.length > 0 } == true }.getOrDefault(false)
        return if (nonEmpty) id else 0
    }

    private fun audioSessionId() = (app.getSystemService(Context.AUDIO_SERVICE) as AudioManager).generateAudioSessionId()

    @Synchronized
    private fun releasePlayer() {
        player?.release(); player = null
        playerDone?.complete(Unit); playerDone = null
    }

    @Synchronized
    override fun close() {
        stop()
        closed = true
        tts?.shutdown(); tts = null
    }

    enum class VoiceStatus { LOADING, READY, RECORDED, MISSING, NO_ENGINE }

    companion object {
        private const val TAG = "MuacScan"
        /** Slightly slower than default: field conditions, non-native listeners. UI pacing, not a measurement value. */
        private const val SPEECH_RATE = 0.9f
        /** Upper bound to wait for one message. */
        const val MAX_MESSAGE_MS = 12_000L

        /** File name stem, e.g. `fr_move_closer` → res/raw/fr_move_closer.ogg (docs/AUDIO_MESSAGES.md). */
        fun resourceName(message: GuidanceMessage) = message.name.lowercase(Locale.ROOT)

        /** Every message of docs/AUDIO_MESSAGES.md. */
        val MESSAGES: List<String> = GuidanceMessage.entries.map(::resourceName) + listOf(
            "instr_uncover", "instr_along_body", "instr_calm", "instr_shade",
            "result_sam", "result_mam", "result_normal", "result_oedema", "result_incomplete", "result_out_of_range",
        )
    }
}
