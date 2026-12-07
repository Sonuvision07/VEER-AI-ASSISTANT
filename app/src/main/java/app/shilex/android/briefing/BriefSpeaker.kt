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
