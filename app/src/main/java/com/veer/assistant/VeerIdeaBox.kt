package com.veer.assistant

/** A request about the user's saved ideas. */
internal sealed interface VeerIdeaCommand {
    data class Add(val text: String) : VeerIdeaCommand
    data object Show : VeerIdeaCommand
    data class Delete(val number: Int) : VeerIdeaCommand
}

internal data class VeerIdeaResult(val ideas: List<String>, val reply: String)

/**
 * Offline idea box. Only explicit commands match, so questions such as
 * "naya idea do" still go to the AI.
 */
internal object VeerIdeaBox {
    const val MAX_IDEAS = 100
    const val MAX_IDEA_CHARS = 500

    private val wakePrefix = Regex("^(hey veer|veer)[ ,]+", RegexOption.IGNORE_CASE)
    private val add = Regex(
        "^(?:(?:idea|आइडिया)\\s*:|(?:idea save karo|save idea|आइडिया सेव करो)(?=$|[\\s:])\\s*:?)(.*)$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val showPhrases = setOf(
        "mere ideas dikhao", "meri ideas dikhao", "mere idea dikhao", "ideas dikhao",
        "idea list", "ideas list", "show my ideas", "show ideas", "my ideas",
        "मेरे आइडिया दिखाओ", "आइडिया दिखाओ"
    )
    private val delete = Regex(
        "^(?:(?:delete idea|idea delete) (\\d+)|" +
            "(?:idea|आइडिया) (\\d+) (?:delete karo|delete|hatao|डिलीट करो|हटाओ))$",
        RegexOption.IGNORE_CASE
    )

    fun parse(command: String): VeerIdeaCommand? {
        val text = command.trim().replace(wakePrefix, "")
        add.matchEntire(text)?.let { return VeerIdeaCommand.Add(it.groupValues[1].trim()) }

        val phrase = text.trimEnd('.', '?', '!', '।').trim().replace(Regex("\\s+"), " ")
        if (phrase.lowercase(java.util.Locale.ROOT) in showPhrases) return VeerIdeaCommand.Show
        val match = delete.matchEntire(phrase) ?: return null
        val digits = match.groupValues[1].ifEmpty { match.groupValues[2] }
        // A number too large for Int cannot name a saved idea.
        return VeerIdeaCommand.Delete(digits.toIntOrNull() ?: 0)
    }

    /** Returns the new list and the reply. The list is unchanged when nothing was done. */
    fun apply(ideas: List<String>, command: VeerIdeaCommand): VeerIdeaResult = when (command) {
        is VeerIdeaCommand.Add -> when {
            command.text.isEmpty() -> VeerIdeaResult(ideas, "Boss, idea bhi likhiye. Jaise: idea: naya video topic")
            command.text.length > MAX_IDEA_CHARS ->
                VeerIdeaResult(ideas, "Boss, idea $MAX_IDEA_CHARS characters se chhota rakhiye.")
            ideas.any { it.equals(command.text, ignoreCase = true) } ->
                VeerIdeaResult(ideas, "Boss, ye idea pehle se saved hai.")
            ideas.size >= MAX_IDEAS ->
                VeerIdeaResult(ideas, "Boss, idea box full hai ($MAX_IDEAS). Pehle koi purana idea delete karein.")
            else -> VeerIdeaResult(
                ideas + command.text,
                "Boss, idea ${ideas.size + 1} save ho gaya: ${command.text}"
            )
        }
        VeerIdeaCommand.Show -> VeerIdeaResult(
            ideas,
            if (ideas.isEmpty()) "Boss, abhi koi idea saved nahi hai."
            else "Boss, aapke ideas:\n" +
                ideas.mapIndexed { index, idea -> "${index + 1}. $idea" }.joinToString("\n")
        )
        is VeerIdeaCommand.Delete -> {
            val index = command.number - 1
            if (index !in ideas.indices) {
                VeerIdeaResult(ideas, "Boss, is number ka koi idea nahi hai. \"mere ideas dikhao\" se list dekhein.")
            } else {
                VeerIdeaResult(
                    ideas.filterIndexed { i, _ -> i != index },
                    "Boss, ye idea delete ho gaya: ${ideas[index]}"
                )
            }
        }
    }
}
