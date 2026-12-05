package app.shilex.android.security

import java.net.URI
import java.util.Locale

/** A rough scam and phishing check of a message or link. Rules of thumb, not a verdict; unit-tested. */
object ScamCheck {
    enum class Level(val label: String) { Low("Looks okay"), Medium("Be careful"), High("Very likely a scam") }

    class Result(val level: Level, val score: Int, val reasons: List<String>, val links: List<String>)

    private val URL = Regex("(?i)\\b((?:https?://|www\\.)[^\\s<>\"']+|[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.(?:com|in|co|net|org|xyz|top|click|link|info|online|site|live|shop|icu|vip|club|tk|ml|ga|cf|gq|ru|cn)(?:/[^\\s<>\"']*)?)")
    private val SHORTENERS = setOf("bit.ly", "tinyurl.com", "t.co", "goo.gl", "cutt.ly", "is.gd", "rb.gy", "shorturl.at", "tiny.cc", "ow.ly", "wa.me")
    private val BAD_TLDS = setOf("xyz", "top", "click", "link", "icu", "vip", "club", "tk", "ml", "ga", "cf", "gq", "live", "shop", "online", "site")
    private val BRANDS = listOf("sbi", "hdfc", "icici", "axis", "paytm", "phonepe", "gpay", "googlepay", "amazon", "flipkart", "airtel", "jio", "irctc", "incometax", "epfo", "aadhaar", "upi", "kotak", "pnb", "bob")
    private val URGENT = listOf("urgent", "immediately", "within 24", "last chance", "blocked", "suspended", "expire", "turant", "abhi", "band ho", "block ho")
    private val MONEY_BAIT = listOf("lottery", "you won", "you have won", "prize", "cashback", "reward", "refund", "free gift", "jeet", "inaam", "kbc", "work from home", "part time job", "earn daily", "guaranteed profit")
    private val SENSITIVE_ASK = listOf("otp", "pin", "cvv", "password", "card number", "kyc", "aadhaar", "pan card", "verify your account", "update your account", "anydesk", "teamviewer", "quicksupport", "screen share")

    fun links(text: String): List<String> = URL.findAll(text).map { it.value.trimEnd('.', ',', ')', ']', '!', '?') }.distinct().toList()

    private fun host(link: String): String? = try {
        URI(if (link.contains("://")) link else "http://$link").host?.lowercase(Locale.ROOT)?.removePrefix("www.")
    } catch (_: Exception) {
        null
    }

    private fun linkReasons(link: String): List<String> {
        val reasons = mutableListOf<String>()
        val h = host(link) ?: return listOf("The link looks broken or hidden")
        if (Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(h)) reasons += "The link is a bare number address, not a real website name"
        if (h.startsWith("xn--") || ".xn--" in h) reasons += "The link uses look-alike letters (punycode)"
        if (h in SHORTENERS) reasons += "A shortened link hides where it really goes"
        if (h.substringAfterLast('.') in BAD_TLDS) reasons += "The ending .${h.substringAfterLast('.')} is often used by scam sites"
        if (link.startsWith("http://", ignoreCase = true)) reasons += "The link is not secure (http)"
        if (link.lowercase(Locale.ROOT).substringBefore('?').endsWith(".apk")) reasons += "The link downloads an app file (.apk); never install apps from links"
        if (h.count { it == '-' } >= 2) reasons += "The website name has many dashes"
        if (h.count { it == '.' } >= 3) reasons += "The website name has many parts, a common trick"
        val brand = BRANDS.firstOrNull { b -> h.contains(b) }
        if (brand != null) {
            val root = h.split('.').takeLast(2).joinToString(".")
            val official = h == "$brand.com" || h == "$brand.in" || h == "$brand.co.in" || root.startsWith("$brand.")
            if (!official) reasons += "The name contains \"$brand\" but it is not the official website"
        }
        return reasons
    }

    fun assess(text: String): Result {
        val lower = text.lowercase(Locale.ROOT)
        val reasons = mutableListOf<String>()
        var score = 0
        val links = links(text)
        links.forEach { link ->
            val r = linkReasons(link)
            reasons += r.map { "$it (${host(link) ?: link})" }
            score += r.size * 2
        }
        val ask = SENSITIVE_ASK.filter { lower.contains(it) }
        if (ask.isNotEmpty()) {
            reasons += "It asks for or mentions: ${ask.take(3).joinToString()}. Real banks never ask for this on message or call"
            score += 3
        }
        val bait = MONEY_BAIT.filter { lower.contains(it) }
        if (bait.isNotEmpty()) {
            reasons += "It promises money or prizes (${bait.take(2).joinToString()})"
            score += 3
        }
        val urgent = URGENT.filter { lower.contains(it) }
        if (urgent.isNotEmpty()) {
            reasons += "It rushes or threatens you (${urgent.take(2).joinToString()})"
            score += 2
        }
        if (links.isNotEmpty() && (ask.isNotEmpty() || bait.isNotEmpty() || urgent.isNotEmpty())) score += 2
        val level = when {
            score >= 7 -> Level.High
            score >= 3 -> Level.Medium
            else -> Level.Low
        }
        return Result(level, score, reasons.distinct().take(6), links)
    }

    /** What to tell the user, in a few plain lines. */
    fun describe(r: Result): String = buildString {
        append(r.level.label).append('.')
        if (r.reasons.isEmpty()) {
            append(" Nothing suspicious stands out, but never share an OTP or PIN, and open links only from people you trust.")
        } else {
            r.reasons.forEach { append("\n- ").append(it) }
            if (r.level != Level.Low) append("\nDon't tap the link, don't share any OTP, PIN or password, and don't install anything. If it claims to be your bank, call the number on your card or the official app.")
        }
    }
}
