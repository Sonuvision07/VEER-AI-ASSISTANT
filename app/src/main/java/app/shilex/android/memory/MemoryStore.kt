package app.shilex.android.memory

import android.content.Context
import app.shilex.android.memory.layers.LedgerRules
import app.shilex.android.memory.layers.MemoryLayer
import app.shilex.android.memory.layers.MemoryLedger
import app.shilex.android.memory.layers.Source
import org.json.JSONArray
import org.json.JSONObject

/**
 * Notes and routines in JARVIS's private storage on this phone. Never backed up or moved to
 * another device (see data_extraction_rules.xml); a note reaches Gemini only when recalled.
 */
class MemoryStore(context: Context) {
    private val prefs = app.shilex.android.data.SealedPrefs(context, "memory")
    private val ledger = MemoryLedger(context)

    private fun layer(project: String) = if (project.isEmpty()) MemoryLayer.Semantic else MemoryLayer.Project

    /** Decoded once and kept until something is written (the decrypt + JSON + vector decode is the slow part of every lookup). */
    fun notes(): List<Note> = notesCache ?: array(NOTES).let { a ->
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { Note(it.optString("t"), it.optLong("at"), Semantic.decode(it.optString("v")), it.optString("p")) } }
    }.also { notesCache = it }

    /** The project new notes and knowledge belong to; empty is the general memory. */
    var activeProject: String
        get() = prefs.getString("project", "").orEmpty()
        set(v) = prefs.edit().putString("project", MemoryRules.projectName(v)).apply()

    /**
     * Saves a note in the active project. An older note about the same thing is replaced, so memory
     * doesn't keep two answers; that old text is returned.
     */
    fun addNote(text: String, source: String = ""): String? {
        val project = activeProject
        val old = notes().firstOrNull { it.project == project && MemoryRules.sameThing(it.text, text) }
        val kept = (notes().filter { it !== old } + Note(text, System.currentTimeMillis(), project = project)).takeLast(MemoryRules.MAX_NOTES)
        saveNotes(kept)
        ledger.record(layer(project), text, Source.parse(source), replaced = old?.text)
        return old?.text
    }

    /** Sync: puts a note exactly as another device has it (no "same thing" replacement, no active project). */
    fun putNoteRaw(text: String, project: String, at: Long) {
        if (notes().any { it.text == text && it.project == project }) return
        saveNotes((notes() + Note(text, at.takeIf { it > 0 } ?: System.currentTimeMillis(), project = project)).takeLast(MemoryRules.MAX_NOTES))
        ledger.record(layer(project), text, Source.Synced)
    }

    fun removeNoteRaw(text: String, project: String) {
        val all = notes()
        val gone = all.filter { it.text == text && it.project == project }
        if (gone.isNotEmpty()) { saveNotes(all - gone.toSet()); ledger.remove(text) }
    }

    fun putKnowledgeRaw(item: Knowledge) {
        val others = knowledge().filterNot { it.title.equals(item.title, ignoreCase = true) && it.project == item.project }
        saveKnowledge((others + item).takeLast(MemoryRules.MAX_KNOWLEDGE))
        ledger.record(layer(item.project), LedgerRules.knowledgeKey(item.title, item.text), Source.Synced)
    }

    fun removeKnowledgeRaw(title: String, project: String) {
        val all = knowledge()
        val gone = all.filter { it.title.equals(title, ignoreCase = true) && it.project == project }
        if (gone.isNotEmpty()) { saveKnowledge(all - gone.toSet()); gone.forEach { ledger.remove(LedgerRules.knowledgeKey(it.title, it.text)) } }
    }

    /** Replaces the best-matching note, knowledge item or nothing; returns what it was, or null. */
    fun update(query: String, newText: String): String? {
        val note = MemoryRules.find(query, notes(), limit = 1).firstOrNull()
        if (note != null) {
            saveNotes(notes().map { if (it.text == note.text) Note(newText, System.currentTimeMillis(), project = it.project) else it })
            ledger.record(layer(note.project), newText, Source.UserSaid, replaced = note.text)
            return note.text
        }
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        val item = knowledge().firstOrNull { k -> words.isNotEmpty() && words.all { it in k.title.lowercase() || it in k.text.lowercase() } } ?: return null
        saveKnowledge(knowledge().map { if (it.title == item.title) item.copy(text = newText, atMillis = System.currentTimeMillis(), vec = null) else it })
        ledger.record(layer(item.project), LedgerRules.knowledgeKey(item.title, newText), Source.UserSaid, replaced = LedgerRules.knowledgeKey(item.title, item.text))
        return item.title + ": " + item.text
    }

    /** Project names in use with how many items each holds (the general memory is the empty name). */
    fun projects(): Map<String, Int> =
        (notes().map { it.project } + knowledge().map { it.project }).groupingBy { it }.eachCount()

    /** Removes the notes matching [query] (all of them for "all"); returns how many. */
    fun forget(query: String): Int {
        val all = notes()
        val gone = if (query.trim().equals("all", ignoreCase = true)) all else MemoryRules.find(query, all, limit = 1)
        if (gone.isNotEmpty()) { saveNotes(all - gone.toSet()); gone.forEach { ledger.remove(it.text) } }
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
        ledger.record(MemoryLayer.Procedural, routine.name + ": " + routine.steps.joinToString("; "), Source.UserSaid)
    }

    fun deleteRoutine(name: String) = writeRoutines(savedRoutines().filter { MemoryRules.key(it.name) != MemoryRules.key(name) })

    /** Saves meaning-vectors worked out later for notes that had none. */
    fun setNoteVectors(vectors: Map<String, FloatArray>) {
        if (vectors.isEmpty()) return
        saveNotes(notes().map { n -> vectors[n.text]?.let { n.copy(vec = it) } ?: n })
    }

    fun knowledge(): List<Knowledge> = knowledgeCache ?: array(KNOWLEDGE).let { a ->
        (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)?.let { Knowledge(it.optString("title"), it.optString("t"), it.optLong("at"), Semantic.decode(it.optString("v")), it.optString("p")) }
        }
    }.also { knowledgeCache = it }

    /** Saves or replaces the item with the same title. */
    fun addKnowledge(item: Knowledge, source: String = "") {
        val toSave = if (item.project.isEmpty()) item.copy(project = activeProject) else item
        val others = knowledge().filter { it.title.equals(toSave.title, ignoreCase = true).not() }
        val old = knowledge().firstOrNull { it.title.equals(toSave.title, ignoreCase = true) }
        saveKnowledge((others + toSave).takeLast(MemoryRules.MAX_KNOWLEDGE))
        ledger.record(layer(toSave.project), LedgerRules.knowledgeKey(toSave.title, toSave.text), Source.parse(source), replaced = old?.let { LedgerRules.knowledgeKey(it.title, it.text) })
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
        if (gone.isNotEmpty()) { saveKnowledge(all - gone.toSet()); gone.forEach { ledger.remove(LedgerRules.knowledgeKey(it.title, it.text)) } }
        return gone.size
    }

    private fun saveKnowledge(items: List<Knowledge>) {
        prefs.edit().putString(
            KNOWLEDGE,
            JSONArray(items.map { JSONObject().put("title", it.title).put("t", it.text).put("at", it.atMillis).put("p", it.project).apply { it.vec?.let { v -> put("v", Semantic.encode(v)) } } }).toString(),
        ).apply()
        invalidate() // after the write, so a reader in between can't keep the old copy
    }

    fun clearNotes() = saveNotes(emptyList())

    fun savedRoutines() = routines().filter { it !== MemoryRules.GOOD_MORNING }

    private fun saveNotes(notes: List<Note>) {
        prefs.edit().putString(
            NOTES,
            JSONArray(notes.map { JSONObject().put("t", it.text).put("at", it.atMillis).put("p", it.project).apply { it.vec?.let { v -> put("v", Semantic.encode(v)) } } }).toString(),
        ).apply()
        invalidate()
    }

    private fun writeRoutines(routines: List<Routine>) = prefs.edit().putString(
        ROUTINES,
        JSONArray(routines.map { JSONObject().put("name", it.name).put("steps", JSONArray(it.steps)) }).toString(),
    ).apply()

    private fun array(key: String) = runCatching { JSONArray(prefs.getString(key, "[]")) }.getOrDefault(JSONArray())

    companion object {
        @Volatile private var notesCache: List<Note>? = null
        @Volatile private var knowledgeCache: List<Knowledge>? = null

        /** Forgets what was read, so the next lookup reads the stored copy again. Called on every write, and after a restore. */
        fun invalidate() {
            notesCache = null
            knowledgeCache = null
            MemorySearch.clearCache()
        }

        private const val NOTES = "notes"
        private const val ROUTINES = "routines"
        private const val KNOWLEDGE = "knowledge"
    }
}
