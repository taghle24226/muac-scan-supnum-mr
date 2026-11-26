package mr.supnum.muacscan.audio

import android.content.Context
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.util.Log
import mr.supnum.muacscan.core.quality.GuidanceMessage
import java.util.Locale

/**
 * Plays guidance messages (T4.5). Pre-recorded files `res/raw/<lang>_<message>.ogg` are used when
 * present (hassaniya, pulaar, soninké, wolof have no Android voice, §2.7); otherwise the on-device
 * text-to-speech engine reads the displayed text (French/Arabic only, offline voices).
 * Rate limiting is done by core `GuidanceAnnouncer`; this class only plays.
 */
class GuidanceAudio(private val context: Context, private val language: () -> String) : AutoCloseable {
    private var player: MediaPlayer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    init {
        tts = TextToSpeech(context.applicationContext) { status -> ttsReady = status == TextToSpeech.SUCCESS }
    }

    // getIdentifier is intended in play(name): recordings are optional per language (docs/AUDIO_MESSAGES.md).
    fun play(message: GuidanceMessage, text: String) = play(resourceName(message), text)

    /** Plays `res/raw/<lang>_<name>.ogg`, or reads [text] aloud (fr/ar) if the recording is missing. */
    @android.annotation.SuppressLint("DiscouragedApi")
    fun play(name: String, text: String) {
        val lang = language()
        val resId = context.resources.getIdentifier("${lang}_$name", "raw", context.packageName)
        // Placeholder files are empty until the team's recordings replace them (docs/AUDIO_MESSAGES.md).
        val recorded = resId != 0 && context.resources.openRawResourceFd(resId)?.use { it.length > 0 } == true
        if (recorded) {
            player?.release()
            player = MediaPlayer.create(context, resId)?.apply {
                setOnCompletionListener { it.release(); if (player === it) player = null }
                start()
            }
            if (player != null) return
        }
        val engine = tts
        if (engine != null && ttsReady && lang in TTS_LANGUAGES) {
            engine.language = Locale.forLanguageTag(lang)
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, name)
        } else {
            Log.d("MuacScan", "no audio for ${lang}_$name")
        }
    }

    override fun close() {
        player?.release(); player = null
        tts?.shutdown(); tts = null
    }

    companion object {
        /** Languages for which the Android TTS fallback is used. */
        val TTS_LANGUAGES = setOf("fr", "ar")

        /** File name stem, e.g. `fr_move_closer` → res/raw/fr_move_closer.ogg (docs/AUDIO_MESSAGES.md). */
        fun resourceName(message: GuidanceMessage) = message.name.lowercase(Locale.ROOT)
    }
}
