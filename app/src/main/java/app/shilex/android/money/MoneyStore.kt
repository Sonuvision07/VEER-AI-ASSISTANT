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

    fun clear() = prefs.edit().clear().apply()
}
