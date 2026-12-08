package app.shilex.android.finance

import app.shilex.android.money.Entry
import app.shilex.android.money.Ledger
import java.time.LocalDate
import java.util.Locale

data class Item(val desc: String, val qty: Double, val ratePaise: Long) {
    val totalPaise: Long get() = Math.round(qty * ratePaise)
}

object InvoiceRules {
    const val MAX_ITEMS = 20
    private val FULL = Regex("^(.+?)\\s*[x×]\\s*(\\d+(?:\\.\\d+)?)\\s*@\\s*(\\d+(?:\\.\\d+)?)$", RegexOption.IGNORE_CASE)
    private val SHORT = Regex("^(.+?)\\s*@\\s*(\\d+(?:\\.\\d+)?)$")

    /** "Logo x1 @ 5000; Hosting x2 @ 1200" (one per line or separated by ;). Lines that don't fit are skipped. */
    fun parseItems(text: String): List<Item> = text.split(';', '\n').map { it.trim().trimStart('•', '-', ' ') }.filter { it.isNotEmpty() }.mapNotNull { line ->
        val full = FULL.matchEntire(line)
        if (full != null) {
            make(full.groupValues[1], full.groupValues[2].toDouble(), full.groupValues[3].toDouble())
        } else {
            SHORT.matchEntire(line)?.let { m -> make(m.groupValues[1], 1.0, m.groupValues[2].toDouble()) }
        }
    }.take(MAX_ITEMS)

    private fun make(desc: String, qty: Double, rate: Double): Item? {
        val paise = Ledger.toPaise(rate) ?: return null
        return if (qty <= 0 || qty > 100000) null else Item(desc.take(80), qty, paise)
    }

    fun number(year: Int, n: Int) = String.format(Locale.US, "INV-%d-%04d", year, n)

    fun subtotal(items: List<Item>) = items.sumOf { it.totalPaise }

    fun gst(subtotal: Long, percent: Double) = Math.round(subtotal * percent.coerceIn(0.0, 40.0) / 100.0)

    fun text(number: String, date: LocalDate, due: LocalDate, from: String, client: String, items: List<Item>, gstPercent: Double, note: String): String {
        val sub = subtotal(items)
        val tax = gst(sub, gstPercent)
        return buildString {
            append("Invoice $number\nDate: $date    Due: $due\n")
            if (from.isNotBlank()) append("From: ${from.take(80)}\n")
            append("To: ${client.take(80)}\n\n")
            items.forEachIndexed { i, it ->
                val qty = if (it.qty == Math.floor(it.qty)) it.qty.toLong().toString() else it.qty.toString()
                append("${i + 1}. ${it.desc}: $qty × ${Ledger.money(it.ratePaise)} = ${Ledger.money(it.totalPaise)}\n")
            }
            append("\nSubtotal: ${Ledger.money(sub)}\n")
            if (tax > 0) append("GST ${gstPercent.let { if (it == Math.floor(it)) it.toLong().toString() else it.toString() }}%: ${Ledger.money(tax)}\n")
            append("TOTAL: ${Ledger.money(sub + tax)}\n")
            if (note.isNotBlank()) append("\n${note.take(300)}\n")
            append("\nThank you.")
        }
    }
}

/** The ledger as a spreadsheet (CSV) that opens in Excel or Sheets. Cells that could run as a formula are neutralised. */
object LedgerExport {
    private fun cell(text: String): String {
        val safe = if (text.isNotEmpty() && text[0] in "=+-@\t\r") "'$text" else text
        return if (safe.any { it == ',' || it == '"' || it == '\n' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }

    fun csv(entries: List<Entry>, from: LocalDate?): String {
        val rows = entries.filter { from == null || !it.at.toLocalDate().isBefore(from) }.sortedBy { it.at }
        val sb = StringBuilder("Date,Type,Who,Note,Amount (INR)\n")
        rows.forEach { sb.append("${it.at.toLocalDate()},${if (it.income) "Income" else "Expense"},${cell(it.who)},${cell(it.note)},${String.format(Locale.US, "%.2f", it.paise / 100.0)}\n") }
        val earned = rows.filter { it.income }.sumOf { it.paise }
        val spent = rows.filterNot { it.income }.sumOf { it.paise }
        sb.append(",,,Total income,${String.format(Locale.US, "%.2f", earned / 100.0)}\n")
        sb.append(",,,Total expense,${String.format(Locale.US, "%.2f", spent / 100.0)}\n")
        sb.append(",,,Profit,${String.format(Locale.US, "%.2f", (earned - spent) / 100.0)}\n")
        return sb.toString()
    }
}
