package app.shilex.android.money

import android.content.Context

/** Money entries and clients, kept only on this phone. */
class MoneyStore(context: Context) {
    private val prefs = context.getSharedPreferences("money", Context.MODE_PRIVATE)

    var entries: List<Entry>
        get() = Ledger.decode(prefs.getString("entries", null))
        set(v) = prefs.edit().putString("entries", Ledger.encode(v)).apply()

    var clients: List<Client>
        get() = Clients.decode(prefs.getString("clients", null))
        set(v) = prefs.edit().putString("clients", Clients.encode(v)).apply()

    /** The next invoice number for [year]; counts up and starts again each year. */
    fun nextInvoice(year: Int): Int {
        val n = if (prefs.getInt("invoice_year", 0) == year) prefs.getInt("invoice_n", 0) + 1 else 1
        prefs.edit().putInt("invoice_year", year).putInt("invoice_n", n).apply()
        return n
    }

    var portfolio: String
        get() = prefs.getString("portfolio", "") ?: ""
        set(v) = prefs.edit().putString("portfolio", v).apply()

    var competitors: String
        get() = prefs.getString("competitors", "") ?: ""
        set(v) = prefs.edit().putString("competitors", v).apply()

    fun clear() = prefs.edit().clear().apply()
}
