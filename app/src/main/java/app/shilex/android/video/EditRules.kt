package app.shilex.android.video

import org.json.JSONArray
import org.json.JSONException

data class Caption(val startMs: Long, val endMs: Long, val text: String)

enum class CaptionMode(val label: String) { None("No captions"), Hook("My text"), Auto("Auto captions") }

/** Pure parts of the video editor (trim window, speed, auto-caption timing). Unit-tested. */
object EditRules {
    val SPEEDS = listOf(0.5f, 1f, 1.25f, 1.5f, 2f)
    const val HOOK_MS = 3_000L

    fun speed(asked: Float): Float = SPEEDS.minByOrNull { kotlin.math.abs(it - asked) } ?: 1f

    /** (start, end) in milliseconds inside a clip of [durationMs], from optional seconds; null when it makes no sense. */
    fun window(startSec: Double?, endSec: Double?, durationMs: Long): Pair<Long, Long>? {
        val start = ((startSec ?: 0.0) * 1000).toLong().coerceAtLeast(0)
        val end = ((endSec ?: (durationMs / 1000.0)) * 1000).toLong().coerceAtMost(durationMs)
        return if (durationMs <= 0 || start >= durationMs || end - start < 1000) null else start to end
    }

    fun outputMs(startMs: Long, endMs: Long, speed: Float): Long = ((endMs - startMs) / speed).toLong()

    fun captionPrompt(): String =
        "Write down the speech in this audio as short caption chunks of at most 4 words each. Keep the language the person speaks; " +
            "write Hindi in Roman letters (Hinglish). Skip music and silence. " +
            "Answer with JSON only: [{\"start\":seconds,\"end\":seconds,\"text\":\"...\"}]"

    private fun seconds(any: Any?): Double? = when (any) {
        is Number -> any.toDouble()
        is String -> {
            val parts = any.trim().split(":")
            runCatching { parts.fold(0.0) { acc, p -> acc * 60 + p.toDouble() } }.getOrNull()
        }
        else -> null
    }

    /** The model's caption list, sorted, with bad entries dropped. */
    fun parseCaptions(answer: String): List<Caption> {
        val start = answer.indexOf('[')
        val end = answer.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        return try {
            val a = JSONArray(answer.substring(start, end + 1))
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { o ->
                val s = seconds(o.opt("start")) ?: return@mapNotNull null
                val e = seconds(o.opt("end")) ?: return@mapNotNull null
                val text = o.optString("text").trim()
                if (text.isEmpty() || e <= s) null else Caption((s * 1000).toLong(), (e * 1000).toLong(), text.take(60))
            }.sortedBy { it.startMs }
        } catch (_: JSONException) {
            emptyList()
        }
    }

    /** The caption to show at [outputUs] in the finished video, given the clip is played at [speed]. */
    fun captionAt(captions: List<Caption>, outputUs: Long, speed: Float): String? {
        val sourceMs = (outputUs / 1000.0 * speed).toLong()
        return captions.firstOrNull { sourceMs >= it.startMs && sourceMs < it.endMs }?.text
    }

    /** The hook line is shown at the start only. */
    fun hookAt(hook: String, outputUs: Long): String? = hook.takeIf { it.isNotBlank() && outputUs / 1000 < HOOK_MS }
}
