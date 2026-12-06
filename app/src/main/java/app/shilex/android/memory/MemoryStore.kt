package app.shilex.android.memory

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Notes and routines in JARVIS's private storage on this phone. Never backed up or moved to
 * another device (see data_extraction_rules.xml); a note reaches Gemini only when recalled.
 */
class MemoryStore(context: Context) {
    private val prefs = context.getSharedPreferences("memory", Context.MODE_PRIVATE)

    fun notes(): List<Note> = array(NOTES).let { a ->
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { Note(it.optString("t"), it.optLong("at"), Semantic.decode(it.optString("v"))) } }
    }

    fun addNote(text: String) {
        val kept = (notes() + Note(text, System.currentTimeMillis())).takeLast(MemoryRules.MAX_NOTES)
        saveNotes(kept)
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

    /** Saves meaning-vectors worked out later for notes that had none. */
    fun setNoteVectors(vectors: Map<String, FloatArray>) {
        if (vectors.isEmpty()) return
        saveNotes(notes().map { n -> vectors[n.text]?.let { n.copy(vec = it) } ?: n })
    }

    fun knowledge(): List<Knowledge> = array(KNOWLEDGE).let { a ->
        (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)?.let { Knowledge(it.optString("title"), it.optString("t"), it.optLong("at"), Semantic.decode(it.optString("v"))) }
        }
    }

    /** Saves or replaces the item with the same title. */
    fun addKnowledge(item: Knowledge) {
        val others = knowledge().filter { it.title.equals(item.title, ignoreCase = true).not() }
        saveKnowledge((others + item).takeLast(MemoryRules.MAX_KNOWLEDGE))
    }

    fun setKnowledgeVectors(vectors: Map<String, FloatArray>) {
        if (vectors.isEmpty()) return
        saveKnowledge(knowledge().map { k -> vectors[k.title]?.let { k.copy(vec = it) } ?: k })
    }

    /** Removes knowledge items whose title or text contains every word of [query] ("all" for everything). */
    fun forgetKnowledge(query: String): Int {
        val all = knowledge()
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        val gone = if (query.trim().equals("all", true)) all else if (words.isEmpty()) emptyList() else
            all.filter { k -> words.all { it in k.title.lowercase() || it in k.text.lowercase() } }
        if (gone.isNotEmpty()) saveKnowledge(all - gone.toSet())
        return gone.size
    }

    private fun saveKnowledge(items: List<Knowledge>) = prefs.edit().putString(
        KNOWLEDGE,
        JSONArray(items.map { JSONObject().put("title", it.title).put("t", it.text).put("at", it.atMillis).apply { it.vec?.let { v -> put("v", Semantic.encode(v)) } } }).toString(),
    ).apply()

    fun clearNotes() = saveNotes(emptyList())

    private fun savedRoutines() = routines().filter { it !== MemoryRules.GOOD_MORNING }

    private fun saveNotes(notes: List<Note>) = prefs.edit().putString(
        NOTES,
        JSONArray(notes.map { JSONObject().put("t", it.text).put("at", it.atMillis).apply { it.vec?.let { v -> put("v", Semantic.encode(v)) } } }).toString(),
    ).apply()

    private fun writeRoutines(routines: List<Routine>) = prefs.edit().putString(
        ROUTINES,
        JSONArray(routines.map { JSONObject().put("name", it.name).put("steps", JSONArray(it.steps)) }).toString(),
    ).apply()

    private fun array(key: String) = runCatching { JSONArray(prefs.getString(key, "[]")) }.getOrDefault(JSONArray())

    private companion object {
        const val NOTES = "notes"
        const val ROUTINES = "routines"
        const val KNOWLEDGE = "knowledge"
    }
}
