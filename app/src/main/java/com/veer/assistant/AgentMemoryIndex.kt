package com.veer.assistant

/**
 * Bounded, provider-neutral memory index.
 *
 * This class stores only explicitly supplied memory entries; it does not
 * silently promote arbitrary model output into facts. The Android app owns
 * encrypted persistence and decides when a user-approved fact is added.
 */
data class AgentMemoryEntry(
    val id: String,
    val text: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val category: String = "general"
)

class AgentMemoryIndex(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val maxEntryChars: Int = DEFAULT_MAX_ENTRY_CHARS,
    private val clockMillis: () -> Long = System::currentTimeMillis
) {
    private val entries = LinkedHashMap<String, AgentMemoryEntry>()

    init {
        require(maxEntries in 1..MAX_ALLOWED_ENTRIES)
        require(maxEntryChars in 1..MAX_ALLOWED_ENTRY_CHARS)
    }

    @Synchronized
    fun upsert(id: String, text: String, category: String = "general"): AgentMemoryEntry? {
        val safeId = sanitize(id, MAX_ID_CHARS)
        val safeText = sanitize(text, maxEntryChars)
        val safeCategory = sanitize(category, MAX_CATEGORY_CHARS).ifBlank { "general" }
        if (safeId.isBlank() || safeText.isBlank()) return null

        val now = clockMillis().coerceAtLeast(0L)
        val previous = entries[safeId]
        val entry = AgentMemoryEntry(
            id = safeId,
            text = safeText,
            createdAtMillis = previous?.createdAtMillis ?: now,
            updatedAtMillis = maxOf(now, previous?.updatedAtMillis ?: 0L),
            category = safeCategory
        )
        entries.remove(safeId)
        entries[safeId] = entry
        while (entries.size > maxEntries) entries.remove(entries.keys.first())
        return entry
    }

    /** Search is deterministic and returns the most relevant recent entries first. */
    @Synchronized
    fun search(query: String, limit: Int = DEFAULT_SEARCH_LIMIT): List<AgentMemoryEntry> {
        require(limit in 1..MAX_ALLOWED_ENTRIES)
        val terms = tokenize(query)
        if (terms.isEmpty()) return emptyList()
        return entries.values.mapNotNull { entry ->
            val haystack = tokenize(entry.text + " " + entry.category)
            val overlap = terms.count { it in haystack }
            if (overlap == 0) null else entry to overlap
        }.sortedWith(
            compareByDescending<Pair<AgentMemoryEntry, Int>> { it.second }
                .thenByDescending { it.first.updatedAtMillis }
        ).take(limit).map { it.first.copy() }
    }

    @Synchronized
    fun snapshot(): List<AgentMemoryEntry> = entries.values.map { it.copy() }

    @Synchronized
    fun remove(id: String): Boolean = entries.remove(sanitize(id, MAX_ID_CHARS)) != null

    @Synchronized
    fun clear() = entries.clear()

    private fun tokenize(value: String): Set<String> =
        sanitize(value, MAX_QUERY_CHARS).lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 }
            .toSet()

    private fun sanitize(value: String, maxChars: Int): String =
        value.replace(Regex("[\\p{Cc}]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(maxChars)

    companion object {
        const val DEFAULT_MAX_ENTRIES = 100
        const val DEFAULT_MAX_ENTRY_CHARS = 500
        const val DEFAULT_SEARCH_LIMIT = 8
        const val MAX_ALLOWED_ENTRIES = 500
        const val MAX_ALLOWED_ENTRY_CHARS = 2_000
        private const val MAX_ID_CHARS = 80
        private const val MAX_CATEGORY_CHARS = 40
        private const val MAX_QUERY_CHARS = 500
    }
}
