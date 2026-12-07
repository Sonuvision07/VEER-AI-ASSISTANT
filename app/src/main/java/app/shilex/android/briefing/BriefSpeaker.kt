package app.shilex.android.briefing

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import app.shilex.android.Diag
import java.util.Locale

/** Reads a briefing aloud with the phone's own voice (Hindi if installed), then lets go of it. */
object BriefSpeaker {
    @Volatile private var tts: TextToSpeech? = null

    /** Sentences in groups short enough for the engine's per-call text limit. */
    fun chunks(text: String, max: Int = 300): List<String> {
        val out = mutableListOf<String>()
        var current = StringBuilder()
        text.split(Regex("(?<=[.!?।])\\s+")).filter { it.isNotBlank() }.forEach { sentence ->
            if (current.isNotEmpty() && current.length + sentence.length + 1 > max) {
                out += current.toString()
                current = StringBuilder()
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(sentence.take(max))
        }
        if (current.isNotEmpty()) out += current.toString()
        return out
    }

    /**
     * The user's ElevenLabs voice when it is on and works, else the phone's own voice. Blocks while it
     * fetches the speech, so call it off the main thread (the phone voice path starts at once).
     */
    fun speakBest(context: Context, text: String) {
        if (text.isBlank()) return
        val ctx = context.applicationContext
        val settings = app.shilex.android.data.Settings(ctx)
        val key = app.shilex.android.data.KeyVault(ctx).read(app.shilex.android.data.KeyVault.ELEVEN_KEY)
        if (settings.elevenOn && key != null && settings.elevenVoiceId.isNotBlank()) {
            val pcm = runCatching { app.shilex.android.elevenlabs.ElevenLabs.speak(key, settings.elevenVoiceId, text.take(2_500)) }
                .onFailure { Diag.w("briefing: ElevenLabs failed (${Diag.clean(it.message)})") }.getOrNull()
            if (pcm != null && pcm.isNotEmpty()) {
                app.shilex.android.video.VoicePreview.playPcm(ctx, pcm, 16_000)
                return
            }
        }
        speak(ctx, text)
    }

    fun speak(context: Context, text: String) {
        if (text.isBlank()) return
        stop()
        val app = context.applicationContext
        var engine: TextToSpeech? = null
        engine = TextToSpeech(app) { status ->
            val e = engine ?: return@TextToSpeech
            if (status != TextToSpeech.SUCCESS) {
                Diag.w("briefing: no voice engine")
                e.shutdown()
                return@TextToSpeech
            }
            val hindi = Locale("hi", "IN")
            if (e.isLanguageAvailable(hindi) >= TextToSpeech.LANG_AVAILABLE) e.language = hindi
            val parts = chunks(text)
            e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == "last") { e.shutdown(); if (tts === e) tts = null }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { e.shutdown(); if (tts === e) tts = null }
            })
            parts.forEachIndexed { i, part ->
                e.speak(part, TextToSpeech.QUEUE_ADD, null, if (i == parts.lastIndex) "last" else "p$i")
            }
        }
        tts = engine
    }

    fun stop() {
        tts?.let { runCatching { it.stop(); it.shutdown() } }
        tts = null
    }
}
