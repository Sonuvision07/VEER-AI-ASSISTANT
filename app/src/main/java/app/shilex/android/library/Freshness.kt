package app.shilex.android.library

import java.util.Calendar

enum class Fresh { Fresh, Aging, Stale }

class Freshness(val state: Fresh, val reason: String, val ageDays: Long, val shelfDays: Int)

/** Decides when saved knowledge has probably gone out of date. A rule of thumb on the kind of fact, not a check against the world. */
object StaleRules {
    private val LIVE = Regex("(?i)\\b(price|rate|rates|stock|share price|sensex|nifty|bitcoin|score|weather|temperature|live|today|aaj|bhav|exchange rate)\\b")
    private val NEWS = Regex("(?i)\\b(news|breaking|election|announced|khabar|headline|latest|current|currently|this week|abhi)\\b")
    private val RULES = Regex("(?i)\\b(law|act|tax|gst|itr|policy|regulation|version|release|update|api|deadline|due date|scheme|subsidy|fee|fees)\\b")

    /** How many days saved knowledge of this kind is trusted to stay right. */
    fun shelfDays(title: String, text: String, kind: String): Int {
        val head = title + " " + text.take(1500)
        return when {
            kind == "paper" -> 1095
            LIVE.containsMatchIn(head) -> 1
            NEWS.containsMatchIn(head) -> 14
            RULES.containsMatchIn(head) -> 180
            kind == "document" || kind == "note" -> 730
            else -> 365
        }
    }

    fun year(now: Long): Int = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.YEAR)

    fun check(s: Source, now: Long): Freshness {
        val shelf = shelfDays(s.title, s.text, s.kind)
        val basis = s.published ?: s.fetchedAt
        val age = ((now - basis) / DAY).coerceAtLeast(0)
        val what = if (s.published != null) "published $age days ago" else "saved $age days ago"
        var state = when {
            age > shelf -> Fresh.Stale
            age > shelf * 6 / 10 -> Fresh.Aging
            else -> Fresh.Fresh
        }
        var reason = "$what; this kind of fact is trusted for about $shelf days"
        // A page that says "latest" or "current" but only talks about old years has gone stale whatever the calendar says.
        val years = Regex("\\b(19|20)\\d\\d\\b").findAll(s.text).map { it.value.toInt() }.filter { it <= year(now) + 1 }.toList()
        val newest = years.maxOrNull()
        if (newest != null && year(now) - newest >= 2 && NEWS.containsMatchIn(s.title + " " + s.text.take(1500)) && s.kind != "paper") {
            state = Fresh.Stale
            reason += "; it calls itself current but its newest year is $newest"
        }
        return Freshness(state, reason, age, shelf)
    }

    const val DAY = 86_400_000L
}

/** What changed between two saved texts of the same source. */
class Diff(val added: List<String>, val removed: List<String>) {
    val changed get() = added.isNotEmpty() || removed.isNotEmpty()
    fun summary(max: Int = 3): String {
        if (!changed) return "no change"
        fun part(label: String, l: List<String>) = if (l.isEmpty()) "" else "$label ${l.size}: " + l.take(max).joinToString(" | ") { it.take(120) }
        return listOf(part("added", added), part("removed", removed)).filter { it.isNotEmpty() }.joinToString("; ")
    }
}

object Versions {
    private fun sentences(t: String) = t.split(Regex("(?<=[.!?।])\\s+|\\n+")).map { it.trim() }.filter { it.length > 8 }

    fun diff(old: String, new: String): Diff {
        val a = sentences(old)
        val b = sentences(new)
        val sa = a.toSet()
        val sb = b.toSet()
        return Diff(b.filter { it !in sa }, a.filter { it !in sb })
    }
}
