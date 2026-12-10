package app.shilex.android.library

/** People, places, organisations and terms found in the library, and which ones appear together. */
class KnowledgeGraph(val mentions: Map<String, Set<String>>, val edges: Map<String, Map<String, Int>>, val titles: Map<String, String>)

object GraphRules {
    private val COMMON = setOf(
        "The", "A", "An", "In", "On", "At", "It", "This", "That", "These", "Those", "He", "She", "They", "We", "I", "You", "Our", "Their", "His", "Her", "For", "From", "With", "And", "But", "Or", "If",
        "When", "Where", "While", "As", "By", "Of", "To", "Is", "Are", "Was", "Were", "There", "Here", "However", "Also", "After", "Before", "During", "According", "Abstract", "Introduction",
        "Results", "Methods", "Conclusion", "Discussion", "References", "Table", "Figure", "Page", "Home", "Menu", "Search", "Login", "Share", "Read", "More", "Mr", "Mrs", "Dr", "Not", "No", "Yes", "What", "Why", "How", "Who",
        "January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday",
    )

    /** Capitalised names (one or more words) and ALL-CAPS short names, found by shape. Works for Latin script; it does not understand meaning. */
    fun entities(text: String): Set<String> {
        val out = LinkedHashSet<String>()
        for (sentence in text.split(Regex("(?<=[.!?])\\s+|\\n+"))) {
            val words = sentence.trim().split(Regex("\\s+"))
            var run = ArrayList<String>()
            fun flush() {
                if (run.isNotEmpty()) {
                    val name = run.joinToString(" ")
                    if (name.length > 2 && name !in COMMON) out += name
                    run = ArrayList()
                }
            }
            words.forEachIndexed { i, raw ->
                val w = raw.trim(',', ';', ':', '"', '\'', '(', ')', '[', ']', '.', '!', '?')
                val cap = w.length > 1 && w[0].isUpperCase() && w.drop(1).any { it.isLowerCase() } || (w.length in 2..6 && w.all { it.isUpperCase() || it.isDigit() } && w.any { it.isUpperCase() })
                val first = i == 0 && w in COMMON
                if (cap && !first && w !in COMMON) run.add(w) else flush()
                if (raw.endsWith(",") || raw.endsWith(";") || raw.endsWith(":")) flush()
            }
            flush()
        }
        return out
    }

    fun build(sources: List<Source>): KnowledgeGraph {
        val mentions = HashMap<String, MutableSet<String>>()
        val edges = HashMap<String, HashMap<String, Int>>()
        for (s in sources) {
            for (sentence in s.text.split(Regex("(?<=[.!?])\\s+|\\n+"))) {
                val ents = entities(sentence).toList()
                ents.forEach { mentions.getOrPut(it) { HashSet() }.add(s.id) }
                for (i in ents.indices) for (j in i + 1 until ents.size) {
                    edges.getOrPut(ents[i]) { HashMap() }.merge(ents[j], 1, Int::plus)
                    edges.getOrPut(ents[j]) { HashMap() }.merge(ents[i], 1, Int::plus)
                }
            }
        }
        return KnowledgeGraph(mentions, edges, sources.associate { it.id to it.title })
    }

    fun find(g: KnowledgeGraph, name: String): String? {
        val n = name.trim().lowercase()
        return g.mentions.keys.firstOrNull { it.lowercase() == n } ?: g.mentions.keys.filter { it.lowercase().contains(n) }.minByOrNull { it.length }
    }

    fun related(g: KnowledgeGraph, entity: String, limit: Int = 8): List<Pair<String, Int>> =
        g.edges[entity].orEmpty().entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(limit).map { it.key to it.value }

    /** Shortest chain of things that appear together, or null. */
    fun path(g: KnowledgeGraph, from: String, to: String, maxHops: Int = 4): List<String>? {
        if (from == to) return listOf(from)
        val prev = HashMap<String, String>()
        var frontier = listOf(from)
        val seen = hashSetOf(from)
        repeat(maxHops) {
            val next = ArrayList<String>()
            for (n in frontier) for (m in g.edges[n].orEmpty().keys.sorted()) {
                if (!seen.add(m)) continue
                prev[m] = n
                if (m == to) return generateSequence(to) { prev[it] }.toList().reversed()
                next += m
            }
            frontier = next
        }
        return null
    }
}
