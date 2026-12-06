package app.shilex.android.elevenlabs

import org.json.JSONObject

/** Pure helpers for the ElevenLabs voice: splitting a reply into sentences and reading the voice list. */
object ElevenRules {
    class Voice(val id: String, val name: String)

    /** Text without markdown noise, ready to be spoken. */
    fun speakable(text: String): String =
        text.replace(Regex("[*_#`>~]+"), "").replace(Regex("\\s+"), " ").trim()

    fun parseVoices(json: String): List<Voice> = runCatching {
        val arr = JSONObject(json).getJSONArray("voices")
        (0 until arr.length()).mapNotNull { i ->
            val v = arr.getJSONObject(i)
            val id = v.optString("voice_id")
            val name = v.optString("name")
            if (id.isNotBlank() && name.isNotBlank()) Voice(id, name) else null
        }
    }.getOrDefault(emptyList())

    fun ttsBody(text: String): String =
        JSONObject().put("text", text).put("model_id", MODEL).toString()

    fun ttsUrl(voiceId: String): String =
        "https://api.elevenlabs.io/v1/text-to-speech/${voiceId.filter { it.isLetterOrDigit() }}?output_format=pcm_16000"

    fun friendlyError(code: Int): String = when (code) {
        401 -> "ElevenLabs didn't accept the key."
        402, 429 -> "ElevenLabs credits or rate limit are used up. Using the Gemini voice."
        422 -> "ElevenLabs refused that voice."
        else -> "ElevenLabs gave an error ($code)."
    }

    const val MODEL = "eleven_multilingual_v2"
    const val RATE = 16_000
}

/** Collects streamed text and hands back whole sentences as they complete. */
class SentenceChunker {
    private val buffer = StringBuilder()

    fun add(text: String): List<String> {
        buffer.append(text)
        val out = ArrayList<String>()
        while (true) {
            val end = cut(buffer)
            if (end < 0) break
            val sentence = ElevenRules.speakable(buffer.substring(0, end))
            buffer.delete(0, end)
            if (sentence.any { it.isLetterOrDigit() }) out.add(sentence)
        }
        return out
    }

    /** What is left at the end of a turn. */
    fun rest(): String? {
        val left = ElevenRules.speakable(buffer.toString())
        buffer.clear()
        return left.takeIf { it.any { c -> c.isLetterOrDigit() } }
    }

    fun clear() = buffer.setLength(0)

    /** End index (exclusive) of the first finished sentence, or -1. Short pieces wait for more text. */
    private fun cut(text: CharSequence): Int {
        for (i in text.indices) {
            val c = text[i]
            val stop = c == '.' || c == '?' || c == '!' || c == '।' || c == '\n'
            if (!stop || i < MIN - 1) continue
            // "3.5" or "e.g." are not sentence ends: wait for a space or the end after the mark.
            val next = text.getOrNull(i + 1)
            if (c != '\n' && next != null && !next.isWhitespace()) continue
            if (c != '\n' && next == null) continue
            return i + 1
        }
        return -1
    }

    private companion object {
        const val MIN = 12
    }
}
