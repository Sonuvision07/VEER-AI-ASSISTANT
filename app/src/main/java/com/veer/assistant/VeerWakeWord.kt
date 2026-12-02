package com.veer.assistant

/** Extracts a spoken command only after an explicit VEER or user-configured wake name. */
internal object VeerWakeWord {
    private val basePatterns = listOf(
        Regex("(?i)\\bhey\\s*veer\\b"),
        Regex("(?i)\\bheyveer\\b"),
        Regex("हे\\s*वीर"),
        Regex("हेवीर")
    )

    private fun patterns(aliases: List<String>): List<Regex> =
        basePatterns + aliases.mapNotNull { alias ->
            val clean = alias.trim()
            if (clean.isEmpty() || clean.length > 32) null
            else Regex("(?i)(?<![\\p{L}\\p{N}_])" + Regex.escape(clean) + "(?![\\p{L}\\p{N}_])")
        }

    /**
     * Returns null when the wake phrase is absent, an empty string when
     * only the wake phrase was spoken, or the remaining command otherwise.
     */
    fun extractCommand(transcript: String, aliases: List<String> = emptyList()): String? {
        val wakePatterns = patterns(aliases)
        val match = wakePatterns.asSequence()
            .mapNotNull { it.find(transcript) }
            .minByOrNull { it.range.first }
            ?: return null

        fun clean(value: String): String =
            value.replace(Regex("\\s+"), " ")
                .trim { it.isWhitespace() || it in ",.!?:;—-" || it == '।' }

        var command = clean(transcript.substring(match.range.last + 1))
        while (command.isNotEmpty()) {
            val repeatedWake = wakePatterns.asSequence()
                .mapNotNull { it.find(command)?.takeIf { found -> found.range.first == 0 } }
                .maxByOrNull { it.range.last - it.range.first }
                ?: break
            command = clean(command.substring(repeatedWake.range.last + 1))
        }
        return command
    }

    /** Prefer an alternative containing an actual command over a wake-only match. */
    fun selectCandidate(phrases: List<String>, aliases: List<String> = emptyList()): Pair<String, String>? {
        val matches = phrases.mapNotNull { phrase ->
            extractCommand(phrase, aliases)?.let { command -> phrase to command }
        }
        return matches.firstOrNull { it.second.isNotBlank() } ?: matches.firstOrNull()
    }
}
