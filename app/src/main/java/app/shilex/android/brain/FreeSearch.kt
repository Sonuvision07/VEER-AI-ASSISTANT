package app.shilex.android.brain

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Web search that needs no key and has no daily limit of its own: DuckDuckGo's plain results page and Wikipedia.
 * Used when Gemini's free search quota is used up. Parsing is pure and unit-tested.
 */
object FreeSearchRules {
    data class Hit(val title: String, val url: String, val snippet: String)

    private val TAG = Regex("<[^>]+>")
    private val RESULT = Regex("""<a[^>]*class="result__a"[^>]*href="([^"]+)"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
    private val SNIPPET = Regex("""class="result__snippet"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)

    fun clean(s: String): String = TAG.replace(s, "")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#x27;", "'").replace("&#39;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
        .replace(Regex("\\s+"), " ").trim()

    /** DuckDuckGo wraps links as //duckduckgo.com/l/?uddg=<encoded target>. */
    fun realUrl(href: String): String {
        val m = Regex("""[?&]uddg=([^&]+)""").find(href) ?: return href.removePrefix("//")
        return runCatching { URLDecoder.decode(m.groupValues[1], "UTF-8") }.getOrDefault(href)
    }

    fun parseDuck(html: String, limit: Int = 5): List<Hit> {
        val results = RESULT.findAll(html).toList()
        val snippets = SNIPPET.findAll(html).map { clean(it.groupValues[1]) }.toList()
        return results.mapIndexedNotNull { i, m ->
            val url = realUrl(m.groupValues[1])
            val title = clean(m.groupValues[2])
            if (title.isEmpty() || !url.startsWith("http") || "duckduckgo.com/y.js" in url) null
            else Hit(title, url, snippets.getOrElse(i) { "" })
        }.take(limit)
    }

    fun parseWikipedia(json: String, limit: Int = 3): List<Hit> = runCatching {
        val arr = JSONObject(json).getJSONObject("query").getJSONArray("search")
        (0 until minOf(arr.length(), limit)).map {
            val o = arr.getJSONObject(it)
            val title = o.getString("title")
            Hit(title, "https://en.wikipedia.org/wiki/" + URLEncoder.encode(title.replace(' ', '_'), "UTF-8"), clean(o.optString("snippet")))
        }
    }.getOrDefault(emptyList())

    fun format(hits: List<Hit>): String =
        hits.joinToString("\n") { "- ${it.title}: ${it.snippet.ifEmpty { "(no summary)" }} [${it.url}]" }
}

object FreeSearch {
    private val client = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    private const val UA = "Mozilla/5.0 (Android 14; Mobile) VEER"

    private fun get(url: String): String? = runCatching {
        client.newCall(Request.Builder().url(url).header("User-Agent", UA).build()).execute().use { if (it.isSuccessful) it.body?.string() else null }
    }.getOrNull()

    /** Up to a few results as short lines, or null when nothing answered. */
    fun lookup(query: String): String? {
        val q = URLEncoder.encode(query.take(200), "UTF-8")
        val hits = get("https://html.duckduckgo.com/html/?q=$q")?.let { FreeSearchRules.parseDuck(it) }.orEmpty().toMutableList()
        if (hits.size < 3) get("https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$q&format=json&srlimit=3")
            ?.let { hits += FreeSearchRules.parseWikipedia(it) }
        return hits.takeIf { it.isNotEmpty() }?.let { FreeSearchRules.format(it.take(6)) }
    }
}

/** Remembers recent answers so asking the same thing again costs no search quota. */
object SearchCache {
    private const val TTL_MS = 30 * 60_000L
    private const val MAX = 40
    private val map = LinkedHashMap<String, Pair<Long, String>>()

    fun key(q: String) = q.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    @Synchronized fun get(q: String, now: Long = System.currentTimeMillis()): String? =
        map[key(q)]?.takeIf { now - it.first < TTL_MS }?.second

    @Synchronized fun put(q: String, answer: String, now: Long = System.currentTimeMillis()) {
        if (key(q).isEmpty()) return
        map[key(q)] = now to answer
        while (map.size > MAX) map.remove(map.keys.first())
    }
}
