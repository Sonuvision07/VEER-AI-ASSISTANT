package app.shilex.android.memory

import android.content.Context
import app.shilex.android.data.KeyVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Finds notes and knowledge by meaning when the Gemini key works, and by words otherwise. */
object MemorySearch {
    class Hit(val title: String?, val text: String, val atMillis: Long)

    suspend fun search(context: Context, query: String, limit: Int = 5): List<Hit> = withContext(Dispatchers.IO) {
        val store = MemoryStore(context)
        val notes = store.notes()
        val knowledge = store.knowledge()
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
        Semantic.rank(query, queryVec, items, limit).map { s ->
            Hit(if (s.key.startsWith("k:")) s.key.drop(2) else null, if (s.key.startsWith("k:")) s.text.substringAfter(": ") else s.text, s.atMillis)
        }
    }

    private const val MAX_NEW = 30
}
