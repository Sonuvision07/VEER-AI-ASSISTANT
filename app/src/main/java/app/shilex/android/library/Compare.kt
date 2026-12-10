package app.shilex.android.library

/** A sentence that states something checkable: it carries numbers. */
class Claim(val text: String, val numbers: List<Double>, val keys: Set<String>)

object Compare {
    private val NUM = Regex("(?<![\\p{L}\\p{N}.])-?\\d[\\d,]*(?:\\.\\d+)?\\s*(?:%|lakh|crore|million|billion|thousand|k\\b)?", RegexOption.IGNORE_CASE)

    fun numbers(s: String): List<Double> = NUM.findAll(s).mapNotNull { m ->
        val t = m.value.trim().lowercase()
        val digits = Regex("-?\\d[\\d,]*(?:\\.\\d+)?").find(t)?.value?.replace(",", "")?.toDoubleOrNull() ?: return@mapNotNull null
        val mult = when {
            t.endsWith("lakh") -> 1e5
            t.endsWith("crore") -> 1e7
            t.endsWith("million") -> 1e6
            t.endsWith("billion") -> 1e9
            t.endsWith("thousand") || t.endsWith("k") -> 1e3
            else -> 1.0
        }
        digits * mult
    }.toList()

    private fun sentences(t: String) = t.split(Regex("(?<=[.!?।])\\s+|\\n+")).map { it.trim() }.filter { it.length > 15 }

    /** Words of a sentence without numbers, used to decide whether two sentences are about the same thing. */
    fun keys(s: String): Set<String> = LibraryRules.tokens(s.replace(NUM, " ")).filter { it.none { c -> c.isDigit() } }.toSet()

    fun claims(text: String): List<Claim> = sentences(text).mapNotNull { s ->
        val n = numbers(s)
        if (n.isEmpty()) null else Claim(s, n, keys(s))
    }

    fun jaccard(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        return a.intersect(b).size.toDouble() / a.union(b).size
    }

    private fun same(x: Double, y: Double) = x == y || Math.abs(x - y) <= Math.max(Math.abs(x), Math.abs(y)) * 0.01

    /** True when every number of [a] shows up in [b] (within 1%); false when none does; null when only some do. */
    fun numbersAgree(a: List<Double>, b: List<Double>): Boolean? {
        val hit = a.count { x -> b.any { y -> same(x, y) } }
        return when (hit) { a.size -> true; 0 -> false; else -> null }
    }

    class Finding(val agree: Boolean, val a: String, val b: String)

    /** Pairs up sentences of two sources that are about the same thing and says whether their numbers agree. */
    fun compare(a: String, b: String, minOverlap: Double = 0.5): List<Finding> {
        val bc = claims(b)
        val out = ArrayList<Finding>()
        for (c in claims(a)) {
            val best = bc.maxByOrNull { jaccard(c.keys, it.keys) } ?: continue
            if (jaccard(c.keys, best.keys) < minOverlap) continue
            val agree = numbersAgree(c.numbers, best.numbers) ?: continue
            out += Finding(agree, c.text, best.text)
        }
        return out
    }
}

enum class Outcome(val label: String) {
    Supported("SUPPORTED by 2 or more sources"),
    OnlyOne("ONLY ONE source says this (not enough to call it verified)"),
    Contradicted("CONTRADICTED by the saved sources"),
    Mixed("MIXED: saved sources disagree"),
    NotFound("NOT FOUND in the saved library"),
}

class Evidence(val source: Source, val sentence: String, val agrees: Boolean)
class Check(val outcome: Outcome, val evidence: List<Evidence>)

/** Checks a claim against what is saved, offline. A word-and-number match, so it finds support or conflict but cannot understand meaning. */
object Verify {
    fun against(claim: String, sources: List<Source>, minOverlap: Double = 0.4): Check {
        val keys = Compare.keys(claim)
        if (keys.size < 2) return Check(Outcome.NotFound, emptyList())
        val nums = Compare.numbers(claim)
        val claimNeg = negated(claim)
        val evidence = ArrayList<Evidence>()
        for (s in sources) {
            val best = s.text.split(Regex("(?<=[.!?।])\\s+|\\n+")).map { it.trim() }.filter { it.length > 15 }
                .map { it to Compare.jaccard(keys, Compare.keys(it)) }.filter { it.second >= minOverlap }.maxByOrNull { it.second } ?: continue
            val sent = best.first
            val agrees = if (nums.isNotEmpty()) {
                val sn = Compare.numbers(sent)
                if (sn.isEmpty()) continue else Compare.numbersAgree(nums, sn) ?: continue
            } else {
                negated(sent) == claimNeg
            }
            evidence += Evidence(s, sent, agrees)
        }
        if (evidence.isEmpty()) return Check(Outcome.NotFound, evidence)
        val yes = evidence.filter { it.agrees }
        val no = evidence.filter { !it.agrees }
        val outcome = when {
            no.isEmpty() -> if (yes.map { it.source.id }.distinct().size >= 2) Outcome.Supported else Outcome.OnlyOne
            yes.isEmpty() -> Outcome.Contradicted
            else -> Outcome.Mixed
        }
        return Check(outcome, evidence.sortedByDescending { it.source.trust })
    }

    /** Looks at the raw words: the word search drops "not", which is exactly what matters here. */
    private fun negated(s: String) = Regex("[\\p{L}']+").findAll(s.lowercase()).any { it.value in NEG || it.value.endsWith("n't") }

    private val NEG = setOf("not", "no", "never", "nahi", "nahin", "false", "fake", "myth", "incorrect", "untrue", "wrong", "denied", "cannot")
}
