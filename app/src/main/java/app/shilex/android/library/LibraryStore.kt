package app.shilex.android.library

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** What [LibraryStore.add] did. */
sealed class Added {
    abstract val source: Source
    class New(override val source: Source) : Added()
    class Unchanged(override val source: Source) : Added()
    class Updated(override val source: Source, val diff: Diff) : Added()
}

/**
 * The saved library: one file per source, so it can be read with no internet. [seal] and [open] encrypt each file
 * (the app passes its key vault; tests pass identity). Not synced, not in the backup: it can be large and can be fetched again.
 */
class LibraryStore(
    private val dir: File,
    private val seal: (String) -> String = { it },
    private val open: (String) -> String? = { it },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var cache: List<Source>? = null

    @Synchronized
    fun all(): List<Source> = cache ?: load().also { cache = it }

    private fun load(): List<Source> {
        val files = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
        return files.mapNotNull { f -> runCatching { open(f.readText())?.let { parse(JSONObject(it)) } }.getOrNull() }.sortedByDescending { it.fetchedAt }
    }

    @Synchronized
    fun get(id: String): Source? = all().firstOrNull { it.id == id }

    /** By id, or the shortest title that contains [part]. */
    @Synchronized
    fun find(part: String): Source? {
        val p = part.trim().lowercase()
        if (p.isEmpty()) return null
        return get(p) ?: all().filter { it.title.lowercase().contains(p) || (it.url?.lowercase()?.contains(p) == true) }.minByOrNull { it.title.length }
    }

    @Synchronized
    fun add(title: String, url: String?, kind: String, text: String, published: Long?, query: String? = null): Added {
        val clean = text.trim().take(LibraryRules.MAX_CHARS)
        val id = LibraryRules.idFor(url ?: query?.let { "q:$it" }, title)
        val hash = LibraryRules.sha256(clean)
        val now = clock()
        val old = get(id)
        if (old != null && old.latest.hash == hash) {
            // Same text: only note that it was looked at again, so freshness counts from now.
            val v = old.versions.dropLast(1) + old.latest.copy(at = now)
            return Added.Unchanged(old.copy(versions = v).also { write(it) })
        }
        if (old == null && all().size >= LibraryRules.MAX_SOURCES) throw IllegalStateException("The library is full (${LibraryRules.MAX_SOURCES} sources). Remove some first.")
        val diff = old?.let { Versions.diff(it.text, clean) }
        val n = (old?.latest?.n ?: 0) + 1
        val kept = (old?.versions.orEmpty() + Version(n, now, hash, clean, diff?.summary() ?: "first copy"))
            .let { vs -> vs.mapIndexed { i, v -> if (i < vs.size - LibraryRules.KEEP_TEXT) v.copy(text = null) else v } }
            .takeLast(LibraryRules.MAX_VERSIONS)
        val src = Source(id, title.take(120), url, kind, published ?: old?.published, LibraryRules.trust(url, kind), query ?: old?.query, kept)
        write(src)
        return if (old == null) Added.New(src) else Added.Updated(src, diff!!)
    }

    @Synchronized
    fun remove(id: String): Boolean {
        val ok = File(dir, "$id.json").delete()
        cache = null
        return ok
    }

    private fun write(s: Source) {
        dir.mkdirs()
        File(dir, "${s.id}.json").writeText(seal(toJson(s).toString()))
        cache = null
    }

    private fun toJson(s: Source) = JSONObject().put("id", s.id).put("title", s.title).put("url", s.url ?: JSONObject.NULL).put("kind", s.kind)
        .put("pub", s.published ?: JSONObject.NULL).put("trust", s.trust).put("q", s.query ?: JSONObject.NULL)
        .put("v", JSONArray(s.versions.map { JSONObject().put("n", it.n).put("at", it.at).put("h", it.hash).put("t", it.text ?: JSONObject.NULL).put("note", it.note) }))

    private fun parse(o: JSONObject): Source {
        val vs = o.getJSONArray("v")
        return Source(
            o.getString("id"), o.getString("title"), if (o.isNull("url")) null else o.getString("url"), o.getString("kind"),
            if (o.isNull("pub")) null else o.getLong("pub"), o.getInt("trust"), if (o.isNull("q")) null else o.getString("q"),
            (0 until vs.length()).map { i -> vs.getJSONObject(i).let { Version(it.getInt("n"), it.getLong("at"), it.getString("h"), if (it.isNull("t")) null else it.getString("t"), it.optString("note")) } },
        )
    }
}

/** When a page says it was published: the usual meta tags and a `<time>` tag. */
object PageMeta {
    private val PATTERNS = listOf(
        Regex("(?is)<meta[^>]+(?:article:published_time|datePublished|pubdate|og:published_time|citation_publication_date|citation_date|DC\\.date)[^>]*content=[\"']([^\"']+)[\"']"),
        Regex("(?is)<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+(?:article:published_time|datePublished|pubdate|citation_publication_date)"),
        Regex("(?is)\"datePublished\"\\s*:\\s*\"([^\"]+)\""),
        Regex("(?is)<time[^>]+datetime=[\"']([^\"']+)[\"']"),
    )

    fun published(html: String): Long? {
        for (p in PATTERNS) {
            val raw = p.find(html)?.groupValues?.get(1) ?: continue
            val m = Regex("(\\d{4})[-/](\\d{1,2})[-/](\\d{1,2})").find(raw) ?: continue
            val (y, mo, d) = m.destructured
            val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { clear(); set(y.toInt(), mo.toInt() - 1, d.toInt()) }
            if (y.toInt() in 1990..2100 && mo.toInt() in 1..12 && d.toInt() in 1..31) return cal.timeInMillis
        }
        return null
    }
}
