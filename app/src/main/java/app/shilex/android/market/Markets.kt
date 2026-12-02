package app.shilex.android.market

import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale

data class Quote(val symbol: String, val name: String, val price: Double, val previous: Double) {
    val percent: Double get() = if (previous == 0.0) 0.0 else (price - previous) / previous * 100
}

/** Names, Yahoo Finance answers and the text of the report. Pure, so it is unit-tested. */
object Markets {
    private val ALIASES = mapOf(
        "nifty" to "^NSEI", "nifty 50" to "^NSEI", "nifty50" to "^NSEI",
        "sensex" to "^BSESN",
        "bank nifty" to "^NSEBANK", "banknifty" to "^NSEBANK", "nifty bank" to "^NSEBANK",
        "s&p 500" to "^GSPC", "sp500" to "^GSPC", "s&p" to "^GSPC",
        "nasdaq" to "^IXIC", "dow" to "^DJI", "dow jones" to "^DJI",
        "gold" to "GC=F", "crude" to "BZ=F", "brent" to "BZ=F", "crude oil" to "BZ=F",
        "dollar" to "USDINR=X", "usdinr" to "USDINR=X", "rupee" to "USDINR=X",
    )

    private val NAMES = mapOf(
        "^NSEI" to "Nifty 50", "^BSESN" to "Sensex", "^NSEBANK" to "Bank Nifty", "^GSPC" to "S&P 500",
        "^IXIC" to "Nasdaq", "^DJI" to "Dow Jones", "GC=F" to "Gold", "BZ=F" to "Brent crude", "USDINR=X" to "Dollar in rupees",
    )

    val DEFAULT_WATCH = listOf("^NSEI", "^BSESN", "^NSEBANK")
    val GLOBAL_CUES = listOf("^GSPC", "^IXIC", "BZ=F", "USDINR=X")

    /** A Yahoo symbol for what the user said ("nifty", "reliance", "TCS", "AAPL.US"), or null. */
    fun resolve(word: String): String? {
        val w = word.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        if (w.isEmpty() || w.length > 20) return null
        ALIASES[w]?.let { return it }
        if (Regex("[\\^][a-z0-9]+").matches(w) || Regex("[a-z0-9&-]+\\.[a-z]{1,3}").matches(w) || w.endsWith("=f") || w.endsWith("=x")) return w.uppercase(Locale.ROOT)
        // A plain company ticker: Indian shares are what this is for.
        return if (Regex("[a-z0-9&-]{1,15}").matches(w)) w.uppercase(Locale.ROOT) + ".NS" else null
    }

    fun resolveAll(text: String): List<String> =
        text.split(',', ';', '\n').mapNotNull { resolve(it) }.distinct()

    fun nameOf(symbol: String, fallback: String): String =
        NAMES[symbol] ?: fallback.ifBlank { symbol.removeSuffix(".NS") }

    /** A quote from a Yahoo "chart" answer (range 5d, interval 1d), or null. */
    fun parseQuote(json: String): Quote? {
        val result = JSONObject(json).optJSONObject("chart")?.optJSONArray("result")?.optJSONObject(0) ?: return null
        val meta = result.optJSONObject("meta") ?: return null
        val price = meta.optDouble("regularMarketPrice", Double.NaN)
        if (price.isNaN()) return null
        val closesJson = result.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0)?.optJSONArray("close")
        val closes = (0 until (closesJson?.length() ?: 0)).mapNotNull { i -> closesJson!!.optDouble(i, Double.NaN).takeIf { !it.isNaN() } }
        // While the market is open (or after it closed today) the last close is today's own price.
        val previous = when {
            closes.isEmpty() -> meta.optDouble("chartPreviousClose", Double.NaN)
            Math.abs(closes.last() - price) < 1e-6 * maxOf(1.0, Math.abs(price)) -> closes.getOrNull(closes.size - 2) ?: Double.NaN
            else -> closes.last()
        }
        if (previous.isNaN()) return null
        val symbol = meta.optString("symbol")
        return Quote(symbol, nameOf(symbol, meta.optString("shortName")), price, previous)
    }

    private fun money(v: Double) = String.format(Locale.US, "%,.2f", v)

    private fun line(q: Quote): String {
        val sign = if (q.percent >= 0) "+" else ""
        return "${q.name} ${money(q.price)} ($sign${String.format(Locale.US, "%.2f", q.percent)}%)"
    }

    /** The report text; [missing] are names that couldn't be fetched. */
    fun report(date: LocalDate, watch: List<Quote>, global: List<Quote>, missing: List<String>): String = buildString {
        append("Market report for ${date.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }}, ${date.dayOfMonth} ${date.month.name.lowercase().replaceFirstChar { it.uppercase() }}\n")
        if (watch.isNotEmpty()) {
            append("\nYour list (last close):\n")
            watch.forEach { append("• ${line(it)}\n") }
        }
        if (global.isNotEmpty()) {
            append("\nGlobal cues:\n")
            global.forEach { append("• ${line(it)}\n") }
        }
        if (missing.isNotEmpty()) append("\nNo data for: ${missing.joinToString()}.\n")
        append("\nFrom Yahoo Finance, can be delayed. Not investment advice.")
    }

    /** The next weekday morning at [hour]:[minute] after [now]. */
    fun nextRun(now: LocalDateTime, hour: Int, minute: Int): LocalDateTime {
        var day = now.toLocalDate()
        var at = LocalDateTime.of(day, LocalTime.of(hour, minute))
        while (!at.isAfter(now) || at.dayOfWeek == DayOfWeek.SATURDAY || at.dayOfWeek == DayOfWeek.SUNDAY) {
            day = day.plusDays(1)
            at = LocalDateTime.of(day, LocalTime.of(hour, minute))
        }
        return at
    }
}
