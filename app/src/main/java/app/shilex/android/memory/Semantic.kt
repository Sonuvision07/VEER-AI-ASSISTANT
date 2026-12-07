package app.shilex.android.memory

import org.json.JSONObject
import java.nio.ByteBuffer
import kotlin.math.sqrt

/** One thing that can be searched: a note or a knowledge item, with its meaning-vector if known. */
class Searchable(val key: String, val text: String, val atMillis: Long, val vec: FloatArray?)

/** Meaning-based search over what the user asked JARVIS to remember. Pure, so it is unit-tested. */
object Semantic {
    const val DIMS = 256
    const val MIN_SIMILARITY = 0.6f

    fun cosine(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0.0; var na = 0.0; var nb = 0.0
        for (i in a.indices) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        return if (na == 0.0 || nb == 0.0) 0f else (dot / (sqrt(na) * sqrt(nb))).toFloat()
    }

    fun encode(v: FloatArray): String {
        val buf = ByteBuffer.allocate(v.size * 4)
        v.forEach { buf.putFloat(it) }
        return java.util.Base64.getEncoder().encodeToString(buf.array())
    }

    fun decode(text: String?): FloatArray? {
        if (text.isNullOrEmpty()) return null
        return runCatching {
            val buf = ByteBuffer.wrap(java.util.Base64.getDecoder().decode(text))
            FloatArray(buf.remaining() / 4) { buf.getFloat() }
        }.getOrNull()?.takeIf { it.size == DIMS }
    }

    /** Vectors from a batchEmbedContents answer, in request order; null if the answer is not complete. */
    fun parseEmbeddings(json: String, expected: Int): List<FloatArray>? = runCatching {
        val arr = JSONObject(json).getJSONArray("embeddings")
        if (arr.length() != expected) return@runCatching null
        (0 until arr.length()).map { i ->
            val values = arr.getJSONObject(i).getJSONArray("values")
            FloatArray(values.length()) { values.getDouble(it).toFloat() }
        }
    }.getOrNull()

    /**
     * Items matching [query] best first. An item counts when it shares words with the query or its
     * meaning is close (cosine >= MIN_SIMILARITY); close meaning counts most, shared words add a little.
     */
    fun rank(query: String, queryVec: FloatArray?, items: List<Searchable>, limit: Int = 5): List<Searchable> {
        if (query.isBlank()) return items.sortedByDescending { it.atMillis }.take(limit)
        return items.mapNotNull { item ->
            val sim = if (queryVec != null && item.vec != null) cosine(queryVec, item.vec) else 0f
            val words = MemoryRules.overlap(query, item.text)
            if (sim < MIN_SIMILARITY && words == 0) null else Triple(item, sim + 0.15f * words, item.atMillis)
        }.sortedWith(compareByDescending<Triple<Searchable, Float, Long>> { it.second }.thenByDescending { it.third })
            .take(limit).map { it.first }
    }
}

/** Facts picked out of a finished chat, for the (opt-in) "learn from my chats" setting. */
object LearnRules {
    const val MAX_NEW = 3

    fun prompt(userLines: List<String>): String =
        "Below is what a user said to their phone assistant. Pick at most $MAX_NEW LASTING personal facts or preferences the user " +
            "clearly stated about themselves (name, family, work, likes, habits, language), and how they want the assistant to work " +
            "(style, corrections like \"always answer short\"). Use only what the user actually said; never guess or add details. Skip passwords, codes, card or bank details, " +
            "health details, other people's private information, and anything one-off. Answer ONLY with a JSON array of short strings " +
            "in the user's language, or [] if nothing qualifies.\n\n" + userLines.joinToString("\n") { "- $it" }

    fun parseFacts(answer: String): List<String> {
        val start = answer.indexOf('['); val end = answer.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(answer.substring(start, end + 1))
            (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotEmpty() } }
        }.getOrDefault(emptyList()).take(MAX_NEW)
    }
}
