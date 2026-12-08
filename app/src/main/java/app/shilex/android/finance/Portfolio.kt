package app.shilex.android.finance

import app.shilex.android.market.Quote
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class Holding(val symbol: String, val qty: Double, val cost: Double)

/** Holdings the user tells the assistant about, and the profit and loss text. Kept on the phone only. */
object PortfolioRules {
    const val MAX = 40

    fun tradable(symbol: String) = symbol.isNotBlank() && !symbol.startsWith("^") && !symbol.endsWith("=F") && !symbol.endsWith("=X")

    fun upsert(list: List<Holding>, h: Holding): List<Holding>? {
        val without = list.filterNot { it.symbol == h.symbol }
        return if (without.size >= MAX) null else without + h
    }

    fun remove(list: List<Holding>, symbol: String) = list.filterNot { it.symbol == symbol }

    fun encode(list: List<Holding>): String = JSONArray().also { a ->
        list.forEach { a.put(JSONObject().put("s", it.symbol).put("q", it.qty).put("c", it.cost)) }
    }.toString()

    fun decode(json: String?): List<Holding> = runCatching {
        val a = JSONArray(json ?: "[]")
        (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            val h = Holding(o.optString("s"), o.optDouble("q", Double.NaN), o.optDouble("c", Double.NaN))
            h.takeIf { it.symbol.isNotBlank() && it.qty > 0 && !it.cost.isNaN() && it.cost >= 0 }
        }
    }.getOrDefault(emptyList())

    private fun inr(symbol: String) = symbol.endsWith(".NS") || symbol.endsWith(".BO")
    private fun m(v: Double) = String.format(Locale.US, "%,.0f", v)
    private fun p(v: Double) = String.format(Locale.US, "%+.1f", v)

    fun view(holdings: List<Holding>, quotes: List<Quote>): String {
        if (holdings.isEmpty()) return "The portfolio is empty. Tell me the shares: name, how many, buy price."
        val bySymbol = quotes.associateBy { it.symbol }
        val lines = mutableListOf<String>()
        val missing = mutableListOf<String>()
        var value = 0.0; var invested = 0.0; var day = 0.0
        val weights = mutableListOf<Pair<String, Double>>()
        for (h in holdings) {
            val q = bySymbol[h.symbol]
            if (q == null) { missing += h.symbol; continue }
            val v = h.qty * q.price; val inv = h.qty * h.cost
            val label = q.name
            val unit = if (inr(h.symbol)) "₹" else "(other currency) "
            lines += "• $label: ${h.qty.let { if (it == Math.floor(it)) it.toLong().toString() else it.toString() }} × ${m(q.price)} = $unit${m(v)}, " +
                "profit/loss ${p(if (inv == 0.0) 0.0 else (v - inv) / inv * 100)}% (${m(v - inv)})"
            if (inr(h.symbol)) { value += v; invested += inv; day += h.qty * (q.price - q.previous); weights += label to v }
        }
        val out = StringBuilder(lines.joinToString("\n"))
        if (weights.isNotEmpty()) {
            out.append("\n\nRupee holdings: worth ₹${m(value)}, put in ₹${m(invested)}, profit/loss ₹${m(value - invested)} (${p(if (invested == 0.0) 0.0 else (value - invested) / invested * 100)}%). Today ₹${m(day)}.")
            val top = weights.maxByOrNull { it.second }!!
            if (value > 0 && top.second / value > 0.4 && weights.size > 1) out.append("\nNote: ${top.first} is ${m(top.second / value * 100)}% of the portfolio, a big single bet.")
        }
        if (lines.any { it.contains("(other currency)") }) out.append("\nHoldings in other currencies are not added to the total.")
        if (missing.isNotEmpty()) out.append("\nNo price for: ${missing.joinToString()}.")
        out.append("\nPrices from Yahoo Finance, can be delayed. Not investment advice.")
        return out.toString()
    }
}
