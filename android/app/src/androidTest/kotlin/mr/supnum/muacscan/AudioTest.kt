package mr.supnum.muacscan

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import mr.supnum.muacscan.audio.GuidanceAudio
import mr.supnum.muacscan.audio.GuidanceAudio.VoiceStatus
import mr.supnum.muacscan.core.quality.GuidanceMessage
import mr.supnum.muacscan.settings.AudioLanguage
import mr.supnum.muacscan.ui.capture.GuidanceTexts
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

/** Spoken guidance (T4.5): engine reachable, voices, texts in both languages, recordings declared. */
@RunWith(AndroidJUnit4::class)
class AudioTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun waitStatus(audio: GuidanceAudio, l: AudioLanguage): VoiceStatus {
        val end = System.currentTimeMillis() + 10_000
        var s = audio.status(l)
        while (s == VoiceStatus.LOADING && System.currentTimeMillis() < end) { Thread.sleep(200); s = audio.status(l) }
        return s
    }

    /** Fails if the app cannot bind the phone's TTS engine (e.g. missing <queries> on Android 11+). */
    @Test
    fun textToSpeechEngineIsReachable() {
        GuidanceAudio(context) { AudioLanguage.FR }.use { audio ->
            AudioLanguage.entries.forEach { l ->
                val s = waitStatus(audio, l)
                assertNotEquals("$l", VoiceStatus.LOADING, s)
                assertNotEquals("$l", VoiceStatus.NO_ENGINE, s)
            }
        }
    }

    /** A spoken message completes (engine reports "done") well before the safety timeout. */
    @Test
    fun spokenMessageCompletes() = runBlocking {
        GuidanceAudio(context) { AudioLanguage.FR }.use { audio ->
            if (waitStatus(audio, AudioLanguage.FR) != VoiceStatus.READY) return@runBlocking // no French voice on this phone
            val t0 = System.currentTimeMillis()
            audio.speak("hold_still", R.string.guidance_hold_still)
            assertTrue(System.currentTimeMillis() - t0 < GuidanceAudio.MAX_MESSAGE_MS)
        }
    }

    /** Every spoken text exists in French and in Arabic (read in the voice language, not the UI one). */
    @Test
    fun guidanceTextsTranslated() {
        fun res(tag: String) = context.createConfigurationContext(
            Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) },
        ).resources
        val fr = res("fr"); val ar = res("ar")
        val ids = GuidanceMessage.entries.map(GuidanceTexts::text) + listOf(
            R.string.instr_uncover, R.string.instr_along_body, R.string.instr_calm, R.string.instr_shade,
            R.string.result_sam, R.string.result_mam, R.string.result_normal, R.string.result_oedema,
            R.string.advice_sam, R.string.advice_mam, R.string.advice_normal,
            R.string.result_incomplete, R.string.advice_incomplete, R.string.result_out_of_range, R.string.advice_out_of_range,
        )
        ids.forEach { id ->
            assertTrue(fr.getString(id).isNotBlank())
            assertNotEquals(fr.getString(id), ar.getString(id))
            assertTrue("Arabic text expected for ${fr.getString(id)}", ar.getString(id).any { it in '؀'..'ۿ' })
        }
    }

    /** Every message × recorded language has its file slot in res/raw (docs/AUDIO_MESSAGES.md). */
    @Test
    @android.annotation.SuppressLint("DiscouragedApi")
    fun recordingSlotsDeclared() {
        AudioLanguage.entries.filterNot { it == AudioLanguage.ARABIC }.forEach { l ->
            GuidanceAudio.MESSAGES.forEach { m ->
                val id = context.resources.getIdentifier("${l.code}_$m", "raw", context.packageName)
                assertTrue("missing res/raw/${l.code}_$m.ogg", id != 0)
            }
        }
    }
}
