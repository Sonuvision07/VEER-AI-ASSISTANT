package app.shilex.android.memory

import android.content.Context
import app.shilex.android.data.KeyVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Finds notes and knowledge by meaning when the Gemini key works, and by words otherwise. */
object MemorySearch {
    class Hit(val title: String?, val text: String, val atMillis: Long)

    private val cache = app.shilex.android.speed.TtlCache<String, List<Hit>>(40, 60_000)

    /** Called by [MemoryStore] on every write, so a cached answer is never older than the memory. */
    fun clearCache() = cache.clear()

    suspend fun search(context: Context, query: String, limit: Int = 5): List<Hit> = withContext(Dispatchers.IO) {
        val t0 = System.nanoTime()
        val store = MemoryStore(context)
        val cacheKey = store.activeProject + "|" + limit + "|" + query.trim().lowercase()
        cache.get(cacheKey)?.let { app.shilex.android.speed.Perf.record(app.shilex.android.speed.Op.MemoryRetrieval, (System.nanoTime() - t0) / 1_000_000); return@withContext it }
        // Only the active project's memory plus the general one (empty project) is searched.
        val project = store.activeProject
        val notes = store.notes().filter { it.project.isEmpty() || it.project == project }
        val knowledge = store.knowledge().filter { it.project.isEmpty() || it.project == project }
        var queryVec: FloatArray? = null
        var noteVecs = notes
        var knowVecs = knowledge
        if (query.isNotBlank()) {
            val vault = KeyVault(context)
            val missingNotes = notes.filter { it.vec == null }.take(MAX_NEW)
            val missingKnow = knowledge.filter { it.vec == null }.take(MAX_NEW - missingNotes.size.coerceAtMost(MAX_NEW))
            val texts = listOf(query) + missingNotes.map { it.text } + missingKnow.map { it.title + ". " + it.text }
            val vectors = Embedder.embed(vault, texts)
            if (vectors != null) {
                queryVec = vectors[0]
                val newNotes = missingNotes.mapIndexed { i, n -> n.text to vectors[1 + i] }.toMap()
                val newKnow = missingKnow.mapIndexed { i, k -> k.title to vectors[1 + missingNotes.size + i] }.toMap()
                store.setNoteVectors(newNotes)
                store.setKnowledgeVectors(newKnow)
                noteVecs = notes.map { n -> newNotes[n.text]?.let { n.copy(vec = it) } ?: n }
                knowVecs = knowledge.map { k -> newKnow[k.title]?.let { k.copy(vec = it) } ?: k }
            }
        }
        val items = noteVecs.map { Searchable("n:" + it.text, it.text, it.atMillis, it.vec) } +
            knowVecs.map { Searchable("k:" + it.title, it.title + ": " + it.text, it.atMillis, it.vec) }
        val hits = Semantic.rank(query, queryVec, items, limit).map { s ->
            Hit(if (s.key.startsWith("k:")) s.key.drop(2) else null, if (s.key.startsWith("k:")) s.text.substringAfter(": ") else s.text, s.atMillis)
        }
        // Only a meaning-search answer is worth keeping; a word-only answer may improve once the embedder is reachable.
        if (queryVec != null) cache.put(cacheKey, hits)
        app.shilex.android.speed.Perf.record(app.shilex.android.speed.Op.MemoryRetrieval, (System.nanoTime() - t0) / 1_000_000)
        hits
    }

    private const val MAX_NEW = 30
}
