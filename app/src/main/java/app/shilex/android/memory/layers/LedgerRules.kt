package app.shilex.android.memory.layers

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The six kinds of memory. "Verified" is not a place: it is a mark every item can carry (see [Entry.verified]). */
enum class MemoryLayer(val title: String, val use: String) {
    Working("Working Memory", "the current conversation"),
    Episodic("Episodic Memory", "old events and chats"),
    Semantic("Semantic Memory", "learned knowledge"),
    Procedural("Procedural Memory", "ways of doing things"),
    Personal("Personal Memory", "likes and instructions"),
    Project("Project Memory", "separate projects");

    companion object { fun parse(raw: String?): MemoryLayer? = entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } }
}

/** Where a memory came from. It decides the starting confidence. */
enum class Source(val label: String, val base: Int) {
    UserSaid("you said it", 90),
    Document("a file or document", 80),
    Chat("learned from a chat", 75),
    Synced("synced from another device", 75),
    Web("the web, not checked", 55),
    Inferred("a guess", 35);

    companion object {
        /** Blank means the user said it (the tools only pass blank for that); an unknown word is treated as a guess. */
        fun parse(raw: String?): Source = when (raw?.trim()?.lowercase(Locale.ROOT)) {
            null, "", "user_said", "user", "said" -> UserSaid
            "file", "document" -> Document
            "chat" -> Chat
            "sync", "synced" -> Synced
            "web" -> Web
            else -> Inferred
        }
    }
}

/** One earlier text of a memory, kept when it changed. */
data class Change(val at: Long, val before: String, val source: Source)

/** The record that goes with a memory: layer, source, dates, whether the user confirmed it, and what it used to say. */
data class Entry(
    val layer: MemoryLayer,
    val text: String,
    val source: Source,
    val verified: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val history: List<Change>,
)

/** Pure rules for the memory records, unit-tested. */
object LedgerRules {
    const val MAX_ENTRIES = 800
    const val MAX_HISTORY = 10
    const val MAX_TEXT = 200
    const val CONFIRMED = "(confirmed by you)"
    private const val DAY = 86_400_000L
    private val WHEN = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

    /** Knowledge items are recorded under "title: text" so a change of text finds its old record. */
    fun knowledgeKey(title: String, text: String) = "$title: $text".take(MAX_TEXT)

    fun clip(text: String) = text.trim().take(MAX_TEXT)

    /** Confirmed by the user: high. Otherwise the source's starting level; web content loses a point per 10 days after a month. */
    fun confidence(e: Entry, now: Long): Int {
        if (e.verified) return 95
        if (e.source != Source.Web) return e.source.base
        val days = ((now - e.updatedAt) / DAY).coerceAtLeast(0)
        return (e.source.base - (days - 30).coerceAtLeast(0) / 10).toInt().coerceAtLeast(20)
    }

    fun level(confidence: Int) = when { confidence >= 85 -> "high"; confidence >= 60 -> "medium"; else -> "low" }

    /**
     * Notes the memory [text] in [layer]. When [replaced] is given, that record becomes this one: its old text goes into
     * the history and it must be confirmed again. The same text again only refreshes its date.
     */
    fun record(list: List<Entry>, layer: MemoryLayer, text: String, source: Source, now: Long, replaced: String? = null): List<Entry> {
        val t = clip(text)
        if (t.isEmpty()) return list
        val old = replaced?.let { clip(it) }?.takeIf { it != t }?.let { r -> list.firstOrNull { it.text == r } }
        val same = list.firstOrNull { it.text == t && it.layer == layer }
        val next = when {
            old != null -> old.copy(layer = layer, text = t, source = source, verified = false, updatedAt = now, history = (old.history + Change(now, old.text, old.source)).takeLast(MAX_HISTORY))
            same != null -> same.copy(updatedAt = now)
            else -> Entry(layer, t, source, verified = false, createdAt = now, updatedAt = now, history = emptyList())
        }
        val rest = list.filter { it !== old && it !== same }
        return (rest + next).sortedBy { it.updatedAt }.takeLast(MAX_ENTRIES)
    }

    private fun matches(e: Entry, query: String): Boolean {
        val words = query.lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotBlank() }
        return words.isNotEmpty() && words.all { it in e.text.lowercase(Locale.ROOT) }
    }

    /** Records whose text has every word of [query], newest first; the newest records for an empty query. */
    fun find(list: List<Entry>, query: String, limit: Int = 5): List<Entry> =
        (if (query.isBlank()) list else list.filter { matches(it, query) }).sortedByDescending { it.updatedAt }.take(limit)

    /** The user confirmed what [query] finds: those records become verified and say so in their history. */
    fun confirm(list: List<Entry>, query: String, now: Long): Pair<List<Entry>, Int> {
        var n = 0
        val next = list.map { e ->
            if (!e.verified && matches(e, query)) { n++; e.copy(verified = true, updatedAt = now, history = (e.history + Change(now, CONFIRMED, Source.UserSaid)).takeLast(MAX_HISTORY)) } else e
        }
        return next to n
    }

    fun remove(list: List<Entry>, text: String): List<Entry> = clip(text).let { t -> list.filter { it.text != t } }

    fun describe(e: Entry, now: Long, zone: ZoneId): String {
        fun day(ms: Long) = WHEN.format(Instant.ofEpochMilli(ms).atZone(zone))
        val c = confidence(e, now)
        val changes = if (e.history.isEmpty()) "never changed" else "changed ${e.history.size}x: " +
            e.history.takeLast(3).joinToString("; ") { "${day(it.at)} " + if (it.before == CONFIRMED) "you confirmed it" else "was \"${it.before.take(60)}\"" }
        return "[${e.layer.title}] \"${e.text.take(100)}\" - source: ${e.source.label}; saved ${day(e.createdAt)}; last updated ${day(e.updatedAt)}; " +
            "confidence ${level(c)} ($c%)${if (e.verified) ", verified by you" else ", not verified"}; $changes."
    }

    /** Which layers a question is about, from its words. Several can apply; Semantic is the default. */
    fun layersFor(query: String, projectActive: Boolean): List<MemoryLayer> {
        val t = query.lowercase(Locale.ROOT)
        val out = linkedSetOf<MemoryLayer>()
        if (Regex("pichhli baar|pichli baar|last time|kal |yesterday|chat|kya kaha tha|bataya tha|conversation|pehle").containsMatchIn(t)) out += MemoryLayer.Episodic
        if (Regex("kaise karte|how do i|how to|routine|steps|tarika|tareeka|method|skill").containsMatchIn(t)) out += MemoryLayer.Procedural
        if (Regex("pasand|like|prefer|hamesha|always|never|instruction|style|favourite|favorite|mera naam|my name").containsMatchIn(t)) out += MemoryLayer.Personal
        if (projectActive) out += MemoryLayer.Project
        if (out.isEmpty() || Regex("kya hai|what is|kitna|kab|kaha|where|when").containsMatchIn(t)) out += MemoryLayer.Semantic
        return out.toList()
    }

    fun encode(list: List<Entry>): String = JSONArray().also { a ->
        list.forEach { e ->
            a.put(
                JSONObject().put("l", e.layer.name).put("t", e.text).put("s", e.source.name).put("v", e.verified).put("c", e.createdAt).put("u", e.updatedAt)
                    .put("h", JSONArray().also { h -> e.history.forEach { h.put(JSONObject().put("at", it.at).put("b", it.before).put("s", it.source.name)) } }),
            )
        }
    }.toString()

    fun decode(json: String?): List<Entry> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val a = JSONArray(json)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val layer = MemoryLayer.parse(o.optString("l")) ?: return@mapNotNull null
                val h = o.optJSONArray("h") ?: JSONArray()
                Entry(
                    layer, o.optString("t"), Source.entries.firstOrNull { it.name == o.optString("s") } ?: Source.Inferred, o.optBoolean("v"), o.optLong("c"), o.optLong("u"),
                    (0 until h.length()).mapNotNull { j -> h.optJSONObject(j)?.let { Change(it.optLong("at"), it.optString("b"), Source.entries.firstOrNull { s -> s.name == it.optString("s") } ?: Source.Inferred) } },
                )
            }
        } catch (e: org.json.JSONException) {
            emptyList()
        }
    }
}
