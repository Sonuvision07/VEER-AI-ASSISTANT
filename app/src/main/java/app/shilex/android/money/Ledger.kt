package app.shilex.android.money

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

/** One money entry. [paise] is always positive; [income] says which way it went. */
data class Entry(val id: Long, val at: LocalDateTime, val paise: Long, val income: Boolean, val who: String, val note: String)

/** Pure income and expense bookkeeping (storage format, totals, wording), unit-tested without a phone. */
object Ledger {
    const val MAX_ENTRIES = 2000
    const val MAX_RUPEES = 100_000_000.0

    fun toPaise(rupees: Double): Long? =
        if (rupees.isNaN() || rupees <= 0.0 || rupees > MAX_RUPEES) null else Math.round(rupees * 100)

    /** 1234567 paise-less rupees → "12,34,567" (Indian grouping). */
    fun group(rupees: Long): String {
        val digits = rupees.toString()
        if (digits.length <= 3) return digits
        val last3 = digits.takeLast(3)
        val rest = digits.dropLast(3).reversed().chunked(2).joinToString(",").reversed()
        return "$rest,$last3"
    }

    fun money(paise: Long): String {
        val rupees = paise / 100
        val rest = paise % 100
        return "₹" + group(rupees) + if (rest != 0L) String.format(Locale.US, ".%02d", rest) else ""
    }

    fun add(entries: List<Entry>, entry: Entry): List<Entry>? = if (entries.size >= MAX_ENTRIES) null else entries + entry

    fun removeLast(entries: List<Entry>): Pair<List<Entry>, Entry?> =
        if (entries.isEmpty()) entries to null else entries.dropLast(1) to entries.last()

    fun encode(entries: List<Entry>): String = JSONArray().also { a ->
        entries.forEach {
            a.put(JSONObject().put("i", it.id).put("t", it.at.toString()).put("p", it.paise).put("in", it.income).put("w", it.who).put("n", it.note))
        }
    }.toString()

    fun decode(json: String?): List<Entry> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val a = JSONArray(json)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val at = runCatching { LocalDateTime.parse(o.optString("t")) }.getOrNull() ?: return@mapNotNull null
                Entry(o.optLong("i"), at, o.optLong("p"), o.optBoolean("in"), o.optString("w"), o.optString("n"))
            }
        } catch (_: JSONException) {
            emptyList()
        }
    }

    data class Totals(val earned: Long, val spent: Long) {
        val net get() = earned - spent
    }

    fun totals(entries: List<Entry>, from: LocalDate, to: LocalDate): Totals {
        val inRange = entries.filter { !it.at.toLocalDate().isBefore(from) && !it.at.toLocalDate().isAfter(to) }
        return Totals(inRange.filter { it.income }.sumOf { it.paise }, inRange.filterNot { it.income }.sumOf { it.paise })
    }

    fun weekStart(day: LocalDate): LocalDate = day.with(DayOfWeek.MONDAY)

    private fun line(label: String, t: Totals) =
        "$label: earned ${money(t.earned)}, spent ${money(t.spent)}, " + (if (t.net < 0) "loss ${money(-t.net)}" else "net ${money(t.net)}")

    /** A short report: today, this week, this month, and who paid the most this month. */
    fun report(entries: List<Entry>, today: LocalDate): String {
        if (entries.isEmpty()) return "No money noted yet."
        val month = today.withDayOfMonth(1)
        val top = entries.filter { it.income && !it.at.toLocalDate().isBefore(month) && it.who.isNotBlank() }
            .groupBy { it.who.trim().lowercase() }
            .mapValues { e -> e.value.sumOf { it.paise } }
            .maxByOrNull { it.value }
        return buildString {
            append(line("Today", totals(entries, today, today))).append('\n')
            append(line("This week", totals(entries, weekStart(today), today))).append('\n')
            append(line("This month", totals(entries, month, today)))
            if (top != null) append("\nTop payer this month: ").append(entries.first { it.who.trim().lowercase() == top.key }.who.trim()).append(' ').append(money(top.value))
        }
    }

    /** One line for the morning briefing: yesterday and this month so far. */
    fun briefingLine(entries: List<Entry>, today: LocalDate): String {
        if (entries.isEmpty()) return ""
        val y = totals(entries, today.minusDays(1), today.minusDays(1))
        val m = totals(entries, today.withDayOfMonth(1), today)
        return "Money: yesterday earned ${money(y.earned)}; this month ${money(m.earned)} earned, ${money(m.spent)} spent."
    }
}
