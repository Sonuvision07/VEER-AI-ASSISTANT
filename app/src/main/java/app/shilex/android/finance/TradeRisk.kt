package app.shilex.android.finance

import java.util.Locale

/** Position size and risk of one trade. Plain arithmetic, not advice. */
object TradeRisk {
    class Result(val ok: Boolean, val text: String)

    private fun m(v: Double) = String.format(Locale.US, "%,.2f", v)
    private fun p(v: Double) = String.format(Locale.US, "%.2f", v)

    fun analyse(capital: Double, entry: Double, stop: Double, target: Double?, quantity: Double?, riskPercent: Double?): Result {
        if (listOf(capital, entry, stop).any { it.isNaN() || it <= 0.0 }) return Result(false, "Capital, entry and stop must be positive numbers.")
        if (entry == stop) return Result(false, "Entry and stop are the same, so the risk can't be measured.")
        val long = stop < entry
        val perUnit = Math.abs(entry - stop)
        val riskPct = (riskPercent?.takeIf { !it.isNaN() } ?: 1.0).coerceIn(0.1, 5.0)
        val suggested = Math.floor(capital * riskPct / 100 / perUnit)
        val qty = quantity?.takeIf { !it.isNaN() && it > 0 } ?: suggested
        val out = StringBuilder()
        out.append(if (long) "Long (buy) trade, stop below entry.\n" else "Short (sell) trade, stop above entry.\n")
        out.append("Risk per unit: ${m(perUnit)} (${p(perUnit / entry * 100)}% of entry).\n")
        out.append("For ${p(riskPct)}% of capital at risk you could take about ${suggested.toLong()} unit(s).\n")
        if (qty <= 0) {
            out.append("Even one unit risks more than ${p(riskPct)}% of your capital, so this stop is too wide for that risk level.")
            return Result(true, out.toString())
        }
        val risk = qty * perUnit
        val position = qty * entry
        out.append("With ${qty.let { if (it == Math.floor(it)) it.toLong().toString() else p(it) }} unit(s): you risk ${m(risk)} (${p(risk / capital * 100)}% of capital); the position is ${m(position)} (${p(position / capital * 100)}% of capital).\n")
        val warnings = mutableListOf<String>()
        if (risk / capital * 100 > 2.0) warnings += "More than 2% of capital at risk on one trade is high."
        if (position > capital) warnings += "The position is bigger than your capital, so it needs margin or leverage, which can lose more than the stop suggests."
        else if (position > capital * 0.5) warnings += "More than half of the capital sits in one position."
        if (perUnit / entry * 100 < 0.3) warnings += "The stop is very tight; normal price noise can hit it."
        if (target != null && !target.isNaN() && target > 0) {
            val right = if (long) target > entry else target < entry
            if (!right) warnings += "The target is on the wrong side of the entry for this direction."
            else {
                val reward = Math.abs(target - entry)
                val rr = reward / perUnit
                out.append("Target gain ${m(reward * qty)}. Reward to risk 1 : ${p(rr)}. You must win about ${p(100 / (1 + rr))}% of such trades just to break even.\n")
                if (rr < 1.5) warnings += "Reward to risk below 1 : 1.5 is thin."
            }
        }
        warnings.forEach { out.append("Warning: $it\n") }
        out.append("Only arithmetic, not advice. Fees, slippage and gaps can make the real loss bigger than the stop.")
        return Result(true, out.toString())
    }
}
