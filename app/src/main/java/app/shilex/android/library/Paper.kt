package app.shilex.android.library

class PaperAnalysis(
    val sections: List<String>,
    val sampleSizes: List<Int>,
    val pValues: List<String>,
    val hasInterval: Boolean,
    val flags: List<String>,
) {
    fun summary(): String = buildString {
        append("Sections found: ").append(if (sections.isEmpty()) "none (it may not be a structured paper)" else sections.joinToString(", ")).append('\n')
        append("Sample sizes mentioned: ").append(if (sampleSizes.isEmpty()) "none found" else sampleSizes.take(6).joinToString(", ")).append('\n')
        append("Statistics: ").append(if (pValues.isEmpty() && !hasInterval) "no p-values or confidence intervals found" else (pValues.take(5) + if (hasInterval) listOf("confidence interval") else emptyList()).joinToString(", ")).append('\n')
        append(if (flags.isEmpty()) "Nothing in the checklist stands out." else "Check before trusting:\n" + flags.joinToString("\n") { "- $it" })
    }
}

/** A reading aid for a paper's text. It finds structure and warning signs by pattern; it does not judge whether the science is right. */
object PaperRules {
    private val HEADING = Regex("(?im)^\\s*(?:\\d+\\.?\\s*)?(abstract|introduction|background|related work|methods?|methodology|materials and methods|results|discussion|conclusions?|limitations|references|acknowledg\\w+)\\s*:?\\s*$")

    fun analyze(text: String): PaperAnalysis {
        val sections = HEADING.findAll(text).map { it.groupValues[1].lowercase().replaceFirstChar { c -> c.uppercase() } }.distinct().toList()
        val ns = (Regex("\\b[nN]\\s*=\\s*(\\d[\\d,]*)").findAll(text).map { it.groupValues[1] } +
            Regex("\\b(\\d[\\d,]*)\\s+(?:participants|patients|subjects|respondents|samples|people|adults|students|children)\\b").findAll(text).map { it.groupValues[1] })
            .mapNotNull { it.replace(",", "").toIntOrNull() }.distinct().toList()
        val ps = Regex("\\bp\\s*[<=>≤]\\s*0?\\.\\d+", RegexOption.IGNORE_CASE).findAll(text).map { it.value.replace(" ", "") }.distinct().toList()
        val ci = Regex("(?i)\\b(95\\s?%\\s*(ci|confidence)|confidence interval)\\b").containsMatchIn(text)
        val lower = text.lowercase()
        val flags = ArrayList<String>()
        if (Regex("(?i)\\b(arxiv|medrxiv|biorxiv|preprint|not peer.reviewed|ssrn)\\b").containsMatchIn(text)) flags += "It looks like a preprint: not peer reviewed yet."
        if (ns.isNotEmpty() && ns.max() < 30) flags += "The largest sample mentioned is ${ns.max()}: very small, results may not hold."
        if (ns.isEmpty() && sections.any { it == "Methods" || it == "Methodology" || it == "Materials and methods" }) flags += "No sample size found in the text."
        if (Regex("(?i)\\bsignificant(ly)?\\b").containsMatchIn(text) && ps.isEmpty() && !ci) flags += "It says 'significant' but shows no p-value or confidence interval."
        if (sections.isNotEmpty() && "Limitations" !in sections && "limitation" !in lower) flags += "No limitations are discussed."
        if (Regex("(?i)\\b(funded by|funding|sponsored by|conflicts? of interest|competing interests?)\\b").containsMatchIn(text).not()) flags += "No funding or conflict-of-interest statement found."
        if (Regex("(?i)\\b(proves?|proven|cures?|guarantees?|definitive(ly)?)\\b").containsMatchIn(text)) flags += "Strong words (proves, cures, guarantees): check that the data supports them."
        if (Regex("(?i)\\bcorrelat\\w*\\b").containsMatchIn(text) && Regex("(?i)\\b(causes?|caused by|leads? to)\\b").containsMatchIn(text)) flags += "Mentions correlation and causes together: check whether causation is actually shown."
        return PaperAnalysis(sections, ns, ps, ci, flags)
    }
}
