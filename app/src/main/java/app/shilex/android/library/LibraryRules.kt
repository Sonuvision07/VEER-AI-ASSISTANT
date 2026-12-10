package app.shilex.android.library

import java.security.MessageDigest
import java.net.URI

/** One saved text of a source. Only the newest two keep their full text; older ones keep what changed and when. */
data class Version(val n: Int, val at: Long, val hash: String, val text: String?, val note: String)

/** A web page, a search answer, a paper or a document kept in the library, with its versions. */
data class Source(
    val id: String,
    val title: String,
    val url: String?,
    val kind: String, // web, search, paper, document, note
    val published: Long?, // when the author published it, if the page said so
    val trust: Int, // 0..100, from where it came from
    val query: String?, // for a saved search: the question, so it can be asked again
    val versions: List<Version>,
) {
    val latest: Version get() = versions.last()
    val fetchedAt: Long get() = latest.at
    val text: String get() = latest.text.orEmpty()
}

/** A found passage and where it is from. */
class Passage(val source: Source, val text: String, val score: Double)

object LibraryRules {
    const val MAX_CHARS = 40_000
    const val MAX_SOURCES = 200
    const val MAX_VERSIONS = 8
    const val KEEP_TEXT = 2

    fun sha256(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    /** The same link (without #fragment, tracking parameters or a trailing slash) always gives the same id. */
    fun idFor(url: String?, title: String): String = sha256(url?.let { normalise(it) } ?: ("t:" + title.trim().lowercase())).take(12)

    fun normalise(url: String): String {
        val u = url.trim().substringBefore('#')
        val (base, q) = (u.substringBefore('?') to u.substringAfter('?', ""))
        val keep = q.split('&').filter { it.isNotEmpty() && !it.startsWith("utm_") && !it.startsWith("fbclid") && !it.startsWith("gclid") }
        return (base.trimEnd('/') + if (keep.isEmpty()) "" else "?" + keep.joinToString("&")).lowercase()
    }

    private val STOP = setOf(
        "the", "a", "an", "of", "to", "in", "on", "and", "or", "is", "are", "was", "were", "be", "been", "for", "with", "as", "at", "by", "it", "this", "that", "from", "has", "have", "had",
        "what", "which", "who", "how", "do", "does", "did", "not", "but", "its", "their", "than", "then", "so", "if", "about", "into", "also", "can", "will",
        "hai", "hain", "ka", "ki", "ke", "ko", "me", "mein", "se", "par", "aur", "ye", "yeh", "wo", "woh", "kya", "to", "tha", "thi", "ho", "hota", "kitna", "kitni", "bata", "batao",
    )

    fun tokens(s: String): List<String> =
        Regex("[\\p{L}\\p{N}]+").findAll(s.lowercase()).map { it.value }.filter { it.length > 1 && it !in STOP }.toList()

    /** Trust from where a source comes from. It says how careful to be, not whether a page is right. */
    fun trust(url: String?, kind: String): Int {
        if (url == null) return when (kind) { "document", "note" -> 60; "search" -> 45; else -> 50 }
        val host = runCatching { URI(url).host?.lowercase().orEmpty().removePrefix("www.") }.getOrDefault("")
        fun any(vararg s: String) = s.any { host == it || host.endsWith(".$it") }
        return when {
            host.endsWith(".gov") || host.endsWith(".gov.in") || host.endsWith(".nic.in") || host.endsWith(".edu") || host.endsWith(".ac.in") || host.endsWith(".gov.uk") -> 88
            any("who.int", "un.org", "worldbank.org", "imf.org", "rbi.org.in", "pib.gov.in") -> 90
            any("nature.com", "science.org", "thelancet.com", "nejm.org", "pubmed.ncbi.nlm.nih.gov", "ncbi.nlm.nih.gov", "ieee.org", "acm.org") -> 90
            any("arxiv.org", "biorxiv.org", "medrxiv.org", "ssrn.com") -> 70 // preprints: not yet peer reviewed
            any("reuters.com", "apnews.com", "bbc.com", "bbc.co.uk", "thehindu.com", "indianexpress.com") -> 78
            any("wikipedia.org") -> 68
            any("github.com", "stackoverflow.com") -> 62
            any("medium.com", "blogspot.com", "wordpress.com", "substack.com", "tumblr.com") -> 40
            any("twitter.com", "x.com", "facebook.com", "instagram.com", "reddit.com", "quora.com", "youtube.com", "t.me", "whatsapp.com") -> 25
            else -> 50
        }
    }

    /** Paragraph-sized pieces of about [size] characters. */
    fun chunks(text: String, size: Int = 500): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        for (p in text.split(Regex("\\n+")).map { it.trim() }.filter { it.isNotEmpty() }) {
            if (cur.isNotEmpty() && cur.length + p.length > size) { out += cur.toString(); cur.clear() }
            if (p.length > size * 2) {
                p.chunked(size).forEach { out += it }
            } else {
                if (cur.isNotEmpty()) cur.append(' ')
                cur.append(p)
            }
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }

    /** Word search over every source (BM25-style: rare words count more, short passages are not punished). Works with no internet and no model. */
    fun search(sources: List<Source>, query: String, limit: Int = 5): List<Passage> {
        val q = tokens(query).distinct()
        if (q.isEmpty()) return emptyList()
        val all = sources.flatMap { s -> chunks(s.text).map { s to it } }
        if (all.isEmpty()) return emptyList()
        val docs = all.map { (_, c) -> tokens(c) }
        val avg = docs.sumOf { it.size }.toDouble() / docs.size
        val df = q.associateWith { w -> docs.count { w in it } }
        val scored = all.indices.mapNotNull { i ->
            val d = docs[i]
            val tf = d.groupingBy { it }.eachCount()
            var score = 0.0
            for (w in q) {
                val f = tf[w] ?: continue
                val idf = Math.log(1 + (docs.size - df.getValue(w) + 0.5) / (df.getValue(w) + 0.5))
                score += idf * (f * 2.2) / (f + 1.2 * (0.25 + 0.75 * d.size / avg))
            }
            if (score <= 0.0) null else Passage(all[i].first, all[i].second, score * (0.7 + all[i].first.trust / 300.0))
        }
        return scored.sortedByDescending { it.score }.take(limit)
    }
}
