package app.shilex.android.memory

import android.content.Context
import app.shilex.android.data.KeyVault
import org.json.JSONArray
import org.json.JSONObject

/**
 * Notes and routines encrypted with an AES-GCM key held by Android Keystore.
 * Legacy plaintext preferences are migrated on first read. Data stays on this phone
 * and a note reaches Gemini only when explicitly recalled.
 */
class MemoryStore(context: Context) {
    private val prefs = context.getSharedPreferences("memory", Context.MODE_PRIVATE)
    private val vault = KeyVault(context)

    fun notes(): List<Note> = array(NOTES).let { a ->
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { Note(it.optString("t"), it.optLong("at"), MemoryRules.category(it.optString("category", "general"))) } }
    }

    fun addNote(text: String, category: String = "general") {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        // Enforce privacy and size limits at the storage boundary too, not only in the AI tool.
        if (clean.isEmpty() || clean.length > MemoryRules.MAX_LENGTH || MemoryRules.looksSecret(clean)) return
        saveNotes(MemoryRules.upsert(Note(clean, System.currentTimeMillis(), MemoryRules.category(category)), notes()))
    }

    /** Replaces one exact saved note, retaining its identity timestamp. */
    fun editNote(atMillis: Long, text: String, category: String): Boolean {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty() || clean.length > MemoryRules.MAX_LENGTH || MemoryRules.looksSecret(clean)) return false
        val all = notes()
        val index = all.indexOfFirst { it.atMillis == atMillis }
        if (index < 0) return false
        val edited = all.toMutableList().apply { set(index, Note(clean, atMillis, MemoryRules.category(category))) }
        saveNotes(edited)
        return true
    }
    /** Deletes one memory by its stable timestamp identity. */
    fun deleteNote(atMillis: Long): Boolean {
        val all = notes()
        val remaining = all.filterNot { it.atMillis == atMillis }
        if (remaining.size == all.size) return false
        saveNotes(remaining)
        return true
    }

    /** Removes the notes matching [query] (all of them for "all"); returns how many. */
    fun forget(query: String): Int {
        val all = notes()
        val gone = if (query.trim().equals("all", ignoreCase = true)) all else MemoryRules.find(query, all, limit = 1)
        if (gone.isNotEmpty()) saveNotes(all - gone.toSet())
        return gone.size
    }

    fun routines(): List<Routine> {
        val a = array(ROUTINES)
        val saved = (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)?.let { o ->
                val steps = o.optJSONArray("steps") ?: JSONArray()
                Routine(o.optString("name"), (0 until steps.length()).map { steps.optString(it) })
            }
        }
        val builtIn = MemoryRules.GOOD_MORNING.takeUnless { gm -> saved.any { MemoryRules.key(it.name) == MemoryRules.key(gm.name) } }
        return listOfNotNull(builtIn) + saved
    }

    /** Saves or replaces the routine with the same name. */
    fun saveRoutine(routine: Routine) {
        val others = savedRoutines().filter { MemoryRules.key(it.name) != MemoryRules.key(routine.name) }
        writeRoutines((others + routine).takeLast(MemoryRules.MAX_ROUTINES))
    }

    fun deleteRoutine(name: String) = writeRoutines(savedRoutines().filter { MemoryRules.key(it.name) != MemoryRules.key(name) })

    fun clearNotes() = saveNotes(emptyList())

    private fun savedRoutines() = routines().filter { it !== MemoryRules.GOOD_MORNING }

    private fun saveNotes(notes: List<Note>) = writeSecure(
        NOTES,
        JSONArray(notes.map { JSONObject().put("t", it.text).put("at", it.atMillis).put("category", MemoryRules.category(it.category)) }).toString(),
    )

    private fun writeRoutines(routines: List<Routine>) = writeSecure(
        ROUTINES,
        JSONArray(routines.map { JSONObject().put("name", it.name).put("steps", JSONArray(it.steps)) }).toString(),
    )

    /** Read encrypted data first; migrate old plaintext values without dropping them on failure. */
    private fun readSecure(key: String): String? {
        vault.read(key)?.let { return it }
        val legacy = prefs.getString(key, null) ?: return null
        return runCatching {
            vault.write(key, legacy)
            prefs.edit().remove(key).apply()
            legacy
        }.getOrNull()
    }

    private fun writeSecure(key: String, value: String) {
        vault.write(key, value)
        prefs.edit().remove(key).apply()
    }

    private fun array(key: String) = runCatching { JSONArray(readSecure(key) ?: "[]") }.getOrDefault(JSONArray())

    private companion object {
        const val NOTES = "notes"
        const val ROUTINES = "routines"
    }
}
