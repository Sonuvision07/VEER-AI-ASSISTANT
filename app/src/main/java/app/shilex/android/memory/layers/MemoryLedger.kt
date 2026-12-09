package app.shilex.android.memory.layers

import android.content.Context
import app.shilex.android.data.SealedPrefs

/** The records (source, date, confidence, history) kept beside the memories. Encrypted like them; a failure here never blocks saving a memory. */
class MemoryLedger(context: Context) {
    private val prefs = SealedPrefs(context.applicationContext, "memory_meta")

    @Synchronized
    fun all(): List<Entry> = LedgerRules.decode(prefs.getString(KEY, null))

    @Synchronized
    fun record(layer: MemoryLayer, text: String, source: Source = Source.UserSaid, replaced: String? = null) {
        runCatching { write(LedgerRules.record(all(), layer, text, source, System.currentTimeMillis(), replaced)) }
    }

    @Synchronized
    fun confirm(query: String): Int {
        val (next, n) = LedgerRules.confirm(all(), query, System.currentTimeMillis())
        if (n > 0) write(next)
        return n
    }

    @Synchronized
    fun remove(text: String) {
        runCatching { write(LedgerRules.remove(all(), text)) }
    }

    private fun write(list: List<Entry>) { prefs.edit().putString(KEY, LedgerRules.encode(list)).apply() }

    private companion object { const val KEY = "entries" }
}
