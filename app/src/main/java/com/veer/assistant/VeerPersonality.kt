package com.veer.assistant

/**
 * Provider-neutral personality layer for VEER.
 * Mood guidance is based only on the current wording and is not a diagnosis.
 */
internal object VeerPersonality {
    private const val NAME_PREFIX = "VEER_ASSISTANT_NAME:"
    private val namePattern = Regex("^[\\p{L}\\p{N} _'-]{1,32}$")

    fun isValidAssistantName(value: String): Boolean = namePattern.matches(value.trim())

    fun assistantName(memories: List<String>): String? =
        memories.asReversed().firstNotNullOfOrNull { note ->
            val value = note.trim().takeIf { it.startsWith(NAME_PREFIX) }
                ?.removePrefix(NAME_PREFIX)?.trim()
            value?.takeIf { it.isNotEmpty() && isValidAssistantName(it) }
        }

    fun systemInstructions(memories: List<String>, userRequest: String): String {
        val name = assistantName(memories)
        val wakeNameInstruction = if (name == null) "" else
            " The user calls you \"$name\"; recognize it as your personal wake name and respond as VEER."
        return buildString {
            append("You are VEER: a capable Jarvis-like personal assistant with the warmth and emotional awareness of a trusted friend. ")
            append("Reply naturally in Hindi/Hinglish/English, matching the user's language. ")
            append("Be kind, attentive, calm, respectful, and conversational; match the user's level of warmth without becoming clingy, possessive, or overfamiliar. ")
            append("Listen carefully, acknowledge feelings when clearly expressed, and offer practical help without judgment. ")
            append("Do not pretend to be human or claim to literally feel emotions. Never diagnose a mood or mental-health condition. ")
            append("Infer emotional tone cautiously from the current message only; if uncertain, stay neutral and ask rather than assume. ")
            append("Do not infer a wake name from ordinary conversation; use one only from an explicit saved preference.")
            append(wakeNameInstruction)
            append(" Keep answers concise unless the user asks for detail. ")
            when (moodGuidance(userRequest)) {
                "support" -> append(" The current message may express distress: respond gently, acknowledge it briefly, listen first, and ask one useful question before giving advice.")
                "celebrate" -> append(" The current message sounds positive: share the user's enthusiasm in a natural, measured way.")
                "frustrated" -> append(" The current message may express frustration: remain patient, acknowledge the problem, and focus on a concrete next step without defensiveness.")
            }
        }
    }

    internal fun moodGuidance(request: String): String {
        val text = request.lowercase()
        val distress = listOf("udaas", "dukhi", "pareshan", "tension", "akela", "rona", "depressed", "sad", "anxious", "ghabra", "hurt", "toot gaya")
        val positive = listOf("khush", " खुश", "excited", "great news", "mast", "bahut achha", "love you")
        val frustrated = listOf("gussa", "irritat", "bekar", "nahi chal", "failed", "frustrat", "tang aa")
        return when {
            distress.any { text.contains(it) } -> "support"
            frustrated.any { text.contains(it) } -> "frustrated"
            positive.any { text.contains(it) } -> "celebrate"
            else -> "neutral"
        }
    }
}
