package app.shilex.android.memory

/** Something the user asked JARVIS to remember. */
data class Note(val text: String, val atMillis: Long, val vec: FloatArray? = null, val project: String = "")

/** A longer saved item (a summary of a page, a document) the user wants to ask about later. */
data class Knowledge(val title: String, val text: String, val atMillis: Long, val vec: FloatArray? = null, val project: String = "")

/** A named list of plain-language steps ("Good morning"), run with the normal tools and approvals. */
data class Routine(val name: String, val steps: List<String>)

/**
 * What may be remembered and how notes are found again. Pure, so it is unit-tested.
 * Secrets are never stored: a note that looks like a password, PIN, OTP or card number is
 * refused, because notes are sent to Gemini when recalled.
 */
object MemoryRules {
    private val SECRET_WORDS = Regex(
        """\b(password|passcode|pass word|pin|otp|cvv|upi pin|atm pin|secret|private key|seed phrase|login code)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val CARD = Regex("""\b(?:\d[ -]?){13,19}\b""")
    private val STOP = setOf(
        "the", "a", "an", "my", "i", "is", "was", "where", "what", "did", "do", "to", "of", "in", "on", "at",
        "that", "this", "me", "remember", "about", "kya", "kaha", "kahan", "hai", "tha", "mera", "meri", "ka", "ki", "ke",
    )

    const val MAX_NOTES = 200
    const val MAX_LENGTH = 300
    const val MAX_ROUTINES = 20
    const val MAX_STEPS = 10

    fun looksSecret(text: String) = SECRET_WORDS.containsMatchIn(text) || CARD.containsMatchIn(text)

    /** Notes that share words with [query], best first; all notes (newest first) for an empty query. */
    fun find(query: String, notes: List<Note>, limit: Int = 5): List<Note> {
        val wanted = words(query)
        if (wanted.isEmpty()) return notes.sortedByDescending { it.atMillis }.take(limit)
        return notes
            .map { note -> note to words(note.text).count { w -> wanted.any { q -> w.startsWith(q) || q.startsWith(w) } } }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<Note, Int>> { it.second }.thenByDescending { it.first.atMillis })
            .take(limit)
            .map { it.first }
    }

    /** How many words of [query] appear (as prefixes either way) in [text]. */
    fun overlap(query: String, text: String): Int {
        val wanted = words(query)
        return words(text).count { w -> wanted.any { q -> w.startsWith(q) || q.startsWith(w) } }
    }

    const val MAX_KNOWLEDGE = 60
    const val MAX_KNOWLEDGE_TEXT = 2000

    /** "Good Morning!" and "good morning" are the same routine. */
    fun key(name: String) = name.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    /** The routine called [name], or the one whose name contains it. */
    fun routine(name: String, all: List<Routine>): Routine? {
        val k = key(name)
        if (k.isEmpty()) return null
        return all.firstOrNull { key(it.name) == k } ?: all.firstOrNull { key(it.name).contains(k) || k.contains(key(it.name)) }
    }

    /** Built in until the user saves their own with the same name. */
    val GOOD_MORNING = Routine(
        "Good morning",
        listOf("Say the date and time", "Today's weather", "What I missed (messages, calls, emails)", "Today's calendar"),
    )

    /** Share of the shorter text's words that the other text also has, 0..1. */
    fun similarity(a: String, b: String): Double {
        val x = words(a).toSet(); val y = words(b).toSet()
        if (x.isEmpty() || y.isEmpty()) return 0.0
        return x.count { w -> y.any { it.startsWith(w) || w.startsWith(it) } }.toDouble() / minOf(x.size, y.size)
    }

    /** A new note about the same thing as an old one ("parked on level 3" vs "parked on level 2") replaces it. */
    const val SAME_THING = 0.75

    fun sameThing(old: String, new: String) = similarity(old, new) >= SAME_THING

    /** Project names are short plain words; empty means the general memory. */
    fun projectName(raw: String): String = raw.trim().lowercase().replace(Regex("[^\\p{L}\\p{N} ]+"), "").replace(Regex("\\s+"), " ").take(30)

    /**
     * A fact only counts as the user's own if most of its words really appeared in what they said.
     * This is what stops a guess or a made-up detail from being saved as true.
     */
    fun supported(fact: String, userLines: List<String>): Boolean {
        val said = words(userLines.joinToString(" ")).toSet()
        val mine = words(fact).filter { it.length >= 3 }
        if (mine.isEmpty()) return false
        return mine.count { w -> said.any { it.startsWith(w) || w.startsWith(it) } }.toDouble() / mine.size >= 0.6
    }

    private fun words(text: String) = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.length >= 2 && it !in STOP }
}
