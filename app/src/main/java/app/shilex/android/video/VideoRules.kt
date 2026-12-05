package app.shilex.android.video

import org.json.JSONException
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class Scene(val caption: String, val narration: String, val imagePrompt: String)
data class Plan(val title: String, val scenes: List<Scene>)

/** Pure parts of the Short maker (the plan, timing, captions, audio headers). Unit-tested. */
object VideoRules {
    const val MIN_SCENES = 3
    const val MAX_SCENES = 16
    const val MIN_SECONDS = 30
    const val MAX_SECONDS = 120
    const val SCENE_SECONDS = 8
    const val MIN_SCENE_US = 1_500_000L

    fun seconds(asked: Int): Int = asked.coerceIn(MIN_SECONDS, MAX_SECONDS)

    /** About one picture per eight seconds. */
    fun scenesFor(seconds: Int): Int = ((seconds(seconds) + SCENE_SECONDS - 1) / SCENE_SECONDS).coerceIn(MIN_SCENES, MAX_SCENES)

    fun planPrompt(idea: String, language: String, seconds: Int): String {
        val total = seconds(seconds)
        val scenes = scenesFor(total)
        val words = (total / scenes * 2.2).toInt().coerceAtLeast(8)
        return planText(idea, language, total, scenes, words)
    }

    private fun planText(idea: String, language: String, total: Int, scenes: Int, words: Int): String =
        "Plan a vertical Instagram Reel / YouTube Short, about $total seconds when spoken, on this idea: $idea\n" +
            "Language of captions and narration: ${language.ifBlank { "Hinglish" }}. Use exactly $scenes scenes, about $words spoken words each.\n" +
            "Style that works now: a strong hook in scene 1 (a question or surprising line), fast scenes, one short idea per scene, " +
            "a clear ending line. No music, no real people's names, no claims about money, health or results.\n" +
            "Answer with JSON only: {\"title\":\"...\",\"scenes\":[{\"caption\":\"3-7 words shown on screen\"," +
            "\"narration\":\"about $words spoken words\",\"image\":\"a vivid picture description, vertical 9:16, no text in the picture\"}]}"

    /** Reads the model's JSON (maybe inside a code fence). Null when it can't be used. */
    fun parsePlan(answer: String): Plan? {
        val start = answer.indexOf('{')
        val end = answer.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            val o = JSONObject(answer.substring(start, end + 1))
            val a = o.optJSONArray("scenes") ?: return null
            val scenes = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { s ->
                val narration = s.optString("narration").trim()
                if (narration.isEmpty()) return@mapNotNull null
                Scene(
                    s.optString("caption").trim().ifEmpty { narration.take(40) }.take(60),
                    narration.take(300),
                    s.optString("image").trim().ifEmpty { s.optString("image_prompt").trim() }.ifEmpty { narration }.take(400),
                )
            }.take(MAX_SCENES)
            if (scenes.size < MIN_SCENES) null else Plan(o.optString("title").trim().ifEmpty { scenes[0].caption }.take(80), scenes)
        } catch (_: JSONException) {
            null
        }
    }

    /** Breaks a caption into short lines so it fits a phone screen. */
    fun wrap(text: String, width: Int = 16): String {
        val lines = mutableListOf<String>()
        var line = ""
        text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { word ->
            if (line.isNotEmpty() && line.length + 1 + word.length > width) {
                lines += line
                line = word
            } else {
                line = if (line.isEmpty()) word else "$line $word"
            }
        }
        if (line.isNotEmpty()) lines += line
        return lines.joinToString("\n")
    }

    /** Splits [totalUs] between scenes by how many words are spoken in each; the parts add up to [totalUs]. */
    fun durations(totalUs: Long, narrations: List<String>): List<Long> {
        if (narrations.isEmpty()) return emptyList()
        val words = narrations.map { it.trim().split(Regex("\\s+")).count { w -> w.isNotEmpty() }.coerceAtLeast(1) }
        val sum = words.sum().toDouble()
        val raw = words.map { maxOf(MIN_SCENE_US, (totalUs * (it / sum)).toLong()) }.toMutableList()
        val diff = totalUs - raw.sum()
        raw[raw.lastIndex] = maxOf(MIN_SCENE_US, raw.last() + diff)
        return raw
    }

    /** Slow push-in on one scene, pull-out on the next; progress 0..1. */
    fun zoom(progress: Float, index: Int): Float {
        val p = progress.coerceIn(0f, 1f)
        return if (index % 2 == 0) 1f + 0.12f * p else 1.12f - 0.12f * p
    }

    /** A WAV file around raw 16-bit mono PCM. */
    fun wav(pcm: ByteArray, sampleRate: Int = 24000): ByteArray {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
        header.put("data".toByteArray()).putInt(pcm.size)
        return header.array() + pcm
    }

    class Audio(val pcm: ByteArray, val rate: Int)

    /** The speech in a generateContent answer: raw PCM and its sample rate (from "...;rate=24000"). */
    fun ttsAudio(json: String): Audio? = try {
        val parts = JSONObject(json).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
        var found: Audio? = null
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val data = parts.optJSONObject(i)?.let { it.optJSONObject("inlineData") ?: it.optJSONObject("inline_data") } ?: continue
                val b64 = data.optString("data")
                if (b64.isEmpty()) continue
                val mime = data.optString("mimeType").ifEmpty { data.optString("mime_type") }
                val rate = Regex("rate=(\\d+)").find(mime)?.groupValues?.get(1)?.toIntOrNull() ?: 24000
                found = Audio(java.util.Base64.getMimeDecoder().decode(b64), rate)
                break
            }
        }
        found
    } catch (_: JSONException) {
        null
    }

    /** A speech model from a models list (JSON from the models endpoint), or null. */
    fun pickTtsModel(json: String): String? = try {
        val models = JSONObject(json).optJSONArray("models")
        val names = (0 until (models?.length() ?: 0)).map { models!!.getJSONObject(it) }
            .filter { m ->
                val methods = m.optJSONArray("supportedGenerationMethods")
                methods != null && (0 until methods.length()).any { methods.getString(it) == "generateContent" }
            }
            .map { it.optString("name").removePrefix("models/") }
            .filter { "tts" in it }
        names.sortedWith(compareByDescending<String> { "flash" in it }.thenByDescending { it }).firstOrNull()
    } catch (_: JSONException) {
        null
    }
}
