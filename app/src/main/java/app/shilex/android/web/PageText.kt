package app.shilex.android.web

import java.net.URI

/** Turning a web page into plain text, and deciding which links are safe to fetch. Pure, unit-tested. */
object PageText {
    const val MAX_CHARS = 7000

    /** [raw] if it is a plain public http(s) link, else null. No logins in the link, no local or private addresses. */
    fun safeUrl(raw: String): String? {
        val text = raw.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
        val uri = try { URI(text) } catch (e: java.net.URISyntaxException) { return null }
        val host = uri.host?.lowercase() ?: return null
        if (uri.userInfo != null || uri.scheme !in setOf("http", "https")) return null
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".internal") || !host.contains('.')) return null
        val parts = host.split('.')
        if (parts.all { p -> p.isNotEmpty() && p.all { it.isDigit() } }) {
            val n = parts.map { it.toIntOrNull() ?: return null }
            if (n.size != 4 || n.any { it > 255 }) return null
            val (a, b) = n
            if (a == 10 || a == 127 || a == 0 || (a == 169 && b == 254) || (a == 172 && b in 16..31) || (a == 192 && b == 168)) return null
        }
        return text
    }

    /** Readable text from [html]: no scripts, styles or tags; at most [MAX_CHARS]. */
    fun extract(html: String, max: Int = MAX_CHARS): String {
        var s = html
        s = Regex("(?is)<(script|style|noscript|svg|head)\\b.*?</\\1>").replace(s, " ")
        s = Regex("(?is)<!--.*?-->").replace(s, " ")
        s = Regex("(?i)</?(p|div|br|li|h[1-6]|tr|section|article)\\b[^>]*>").replace(s, "\n")
        s = Regex("(?s)<[^>]*>").replace(s, " ")
        s = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'").replace("&rsquo;", "'")
        val lines = s.lines().map { it.replace(Regex("[ \\t]+"), " ").trim() }.filter { it.length > 1 }
        return lines.joinToString("\n").take(max)
    }
}
