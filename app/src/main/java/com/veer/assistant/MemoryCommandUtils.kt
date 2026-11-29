package com.veer.assistant

internal sealed interface VeerMemoryCommand {
    data class Save(val note: String) : VeerMemoryCommand
    data class Forget(val note: String) : VeerMemoryCommand
}

private val saveMemoryPattern = Regex(
    "^(?:yaad\\s+rakh(?:o|na|\\s+lo)|remember(?:\\s+that)?|याद\\s*रखो)(?:\\s*[:,-]\\s*|\\s+)(.+)$",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
)
private val forgetMemoryPattern = Regex(
    "^(?:bhool\\s+jao|bhul\\s+jao|forget|भूल\\s*जाओ)(?:\\s*[:,-]\\s*|\\s+)(.+)$",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
)

/** Recognises only explicit "remember"/"forget" commands at the start of a message. */
internal fun parseMemoryCommand(input: String): VeerMemoryCommand? {
    val clean = input.trim()
    fun note(pattern: Regex) = pattern.matchEntire(clean)?.groupValues?.get(1)?.trim()?.take(500)
        ?.takeIf { it.isNotBlank() }
    note(saveMemoryPattern)?.let { return VeerMemoryCommand.Save(it) }
    note(forgetMemoryPattern)?.let { return VeerMemoryCommand.Forget(it) }
    return null
}

/** Returns an exact saved-memory match, ignoring case. Blank targets never match. */
internal fun findMemoryIndex(memories: List<String>, target: String): Int {
    val normalizedTarget = target.trim()
    if (normalizedTarget.isBlank()) return -1
    return memories.indexOfFirst { it.equals(normalizedTarget, ignoreCase = true) }
}
