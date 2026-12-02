package com.veer.assistant

/** Explicit memory commands. Normal chat is deliberately not treated as a save request. */
internal sealed class MemoryCommand {
    data class Save(val value: String) : MemoryCommand()
    data class Delete(val value: String) : MemoryCommand()
    data class Search(val query: String) : MemoryCommand()
    object ListAll : MemoryCommand()
}

internal fun parseMemoryCommand(input: String): MemoryCommand? {
    val text = input.trim()
    if (text.equals("show memories", true) ||
        text.equals("list memories", true) ||
        text.equals("meri memories dikhao", true) ||
        text.equals("meri yaadein dikhao", true)) return MemoryCommand.ListAll

    val savePrefixes = listOf("remember:", "save memory:", "yaad rakhna:", "yaad rakho:")
    savePrefixes.firstOrNull { text.startsWith(it, ignoreCase = true) }?.let { prefix ->
        val value = text.substring(prefix.length).trim()
        if (value.isNotBlank() && value.length <= 300) return MemoryCommand.Save(value)
        return null
    }

    val searchPrefixes = listOf("search memory:", "find memory:", "memory mein khojo:", "memory me khojo:")
    searchPrefixes.firstOrNull { text.startsWith(it, ignoreCase = true) }?.let { prefix ->
        val query = text.substring(prefix.length).trim()
        if (query.isNotBlank() && query.length <= 100) return MemoryCommand.Search(query)
        return null
    }

    val deletePrefixes = listOf("forget memory:", "delete memory:", "bhool jao:")
    deletePrefixes.firstOrNull { text.startsWith(it, ignoreCase = true) }?.let { prefix ->
        val value = text.substring(prefix.length).trim()
        if (value.isNotBlank() && value.length <= 300) return MemoryCommand.Delete(value)
    }
    return null
}

/** Case-insensitive substring search; excludes internal assistant-name metadata. */
internal fun searchMemories(memories: List<String>, query: String): List<String> {
    val needle = query.trim()
    if (needle.isBlank()) return emptyList()
    return memories.filterNot { it.startsWith("VEER_ASSISTANT_NAME:") }
        .filter { it.contains(needle, ignoreCase = true) }
}

/** Returns an exact saved-memory match, ignoring case. Blank targets never match. */
internal fun findMemoryIndex(memories: List<String>, target: String): Int {
    val normalizedTarget = target.trim()
    if (normalizedTarget.isBlank()) return -1
    return memories.indexOfFirst { it.equals(normalizedTarget, ignoreCase = true) }
}
