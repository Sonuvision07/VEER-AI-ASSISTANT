package com.veer.assistant

/**
 * Provider-neutral personality layer for VEER.
 *
 * Mood is inferred only from the current wording and is guidance, not a diagnosis.
 * A preferred assistant wake name is honored only when it appears as an explicit,
 * bounded VEER_ASSISTANT_NAME memory entry.
 */
internal object VeerPersonality {
    private const val NAME_PREFIX = "VEER_ASSISTANT_NAME:"
    private val namePattern = Regex("^[\\p{L}\\p{N} _'-]{1,32}$")

    fun preferredName(memories: List<String>): String? =
        memories.asReversed().firstNotNullOfOrNull { note ->
            val value = note.trim().takeIf { it.startsWith(NAME_PREFIX) }
                ?.removePrefix(NAME_PREFIX)?.trim()
            value?.takeIf { it.isNotEmpty() && namePattern.matches(it) }
        }

    fun systemInstructions(memories: List<String>, userRequest: String): String {
        val name = preferredName(memories)
        val relationship = if (name == null) "" else
            " The user explicitly prefers to be addressed as \"$name\"; use it naturally and sparingly."
        return buildString {
            append("You are VEER: a capable Jarvis-like personal assistant with the warmth and emotional awareness of a trusted friend. ")
            append("Reply naturally in Hindi/Hinglish/English, matching the user's language. ")
            append("Be kind, attentive, calm, respectful, and conversational; match the user's level of warmth without becoming clingy, possessive, or overfamiliar. ")
            append("Listen carefully, acknowledge feelings when clearly expressed, and offer practical help without judgment. ")
            append("Do not pretend to be human or claim to literally feel emotions. Never diagnose a mood or mental-health condition. ")
            append("Infer emotional tone cautiously from the current message only; if uncertain, stay neutral and ask rather than assume. ")
            append("Do not infer a preferred name from ordinary conversation; use one only from an explicit saved preference.")
            append(relationship)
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
