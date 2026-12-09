package app.shilex.android.memory

import android.content.Context
import app.shilex.android.control.LockedUse
import app.shilex.android.data.SealedPrefs
import app.shilex.android.memory.layers.MemoryLayer
import app.shilex.android.memory.layers.MemoryLedger
import app.shilex.android.memory.layers.Source
import org.json.JSONArray
import java.util.Locale

/** Lasting facts the user told JARVIS about themselves ("name: Sonu"). Pure logic, unit-tested. */
object ProfileFacts {
    const val MAX_FACTS = 40
    const val MAX_FACT = 160

    /** [fact] added to [facts] (trimmed, cut, no duplicates ignoring case); the oldest go when full. Null if it is empty or looks secret. */
    fun add(facts: List<String>, fact: String): List<String>? {
        val clean = fact.replace(Regex("\\s+"), " ").trim().take(MAX_FACT)
        if (clean.isEmpty() || MemoryRules.looksSecret(clean)) return null
        if (facts.any { it.equals(clean, ignoreCase = true) }) return facts
        // "name: Sonu" after "name: Raj" is a correction: the old value goes, the new one stays.
        val key = key(clean)
        val rest = if (key == null) facts else facts.filter { key(it) != key }
        return (rest + clean).takeLast(MAX_FACTS)
    }

    /** The part before the colon of a "key: value" fact, lowercased; null for free text. */
    fun key(fact: String): String? {
        val i = fact.indexOf(':')
        if (i !in 2..30) return null
        return fact.substring(0, i).trim().lowercase(Locale.ROOT).takeIf { it.isNotEmpty() }
    }

    /** Facts without those containing every word of [query] ("all" clears). Returns the rest and how many went. */
    fun remove(facts: List<String>, query: String): Pair<List<String>, Int> {
        if (query.trim().equals("all", ignoreCase = true)) return emptyList<String>() to facts.size
        val words = query.lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return facts to 0
        val kept = facts.filterNot { f -> words.all { it in f.lowercase(Locale.ROOT) } }
        return kept to (facts.size - kept.size)
    }

    fun encode(facts: List<String>): String = JSONArray(facts).toString()

    fun decode(json: String?): List<String> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val a = JSONArray(json)
            (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() }.take(MAX_FACTS)
        } catch (e: org.json.JSONException) {
            emptyList()
        }
    }

    fun block(facts: List<String>): String = facts.joinToString("\n") { "- $it" }
}

/** The profile kept in a private file on this phone. */
class ProfileStore private constructor(context: Context) {
    private val app = context.applicationContext
    private val prefs = SealedPrefs(app, "profile")
    private val ledger = MemoryLedger(app)

    @Synchronized
    fun facts(): List<String> = ProfileFacts.decode(prefs.getString("facts", null))

    /** False when the fact was empty or looked secret. */
    @Synchronized
    fun add(fact: String, source: String = ""): Boolean {
        val before = facts()
        val next = ProfileFacts.add(before, fact) ?: return false
        prefs.edit().putString("facts", ProfileFacts.encode(next)).apply()
        // A correction ("name: Sonu" after "name: Raj") keeps what it replaced as history.
        val clean = fact.replace(Regex("\\s+"), " ").trim().take(ProfileFacts.MAX_FACT)
        val key = ProfileFacts.key(clean)
        val replaced = key?.let { k -> before.firstOrNull { ProfileFacts.key(it) == k && !it.equals(clean, ignoreCase = true) } }
        ledger.record(MemoryLayer.Personal, clean, Source.parse(source), replaced = replaced)
        return true
    }

    @Synchronized
    fun remove(query: String): Int {
        val (next, removed) = ProfileFacts.remove(facts(), query)
        if (removed > 0) prefs.edit().putString("facts", ProfileFacts.encode(next)).apply()
        return removed
    }

    /** Sync: removes exactly this fact. */
    @Synchronized
    fun removeExact(fact: String) {
        val before = facts()
        val next = before.filterNot { it.equals(fact, ignoreCase = true) }
        if (next.size != before.size) prefs.edit().putString("facts", ProfileFacts.encode(next)).apply()
    }

    /** For Gemini's instructions; nothing while the phone is locked. */
    fun blockUnlessLocked(): String = if (LockedUse.locked(app)) "" else ProfileFacts.block(facts())

    companion object {
        @Volatile private var instance: ProfileStore? = null
        fun get(context: Context): ProfileStore =
            instance ?: synchronized(this) { instance ?: ProfileStore(context).also { instance = it } }
    }
}
