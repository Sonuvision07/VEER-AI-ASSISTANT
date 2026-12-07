package app.shilex.android.docs

/** Pure helpers for the document tools: file names, formats, line wrapping and pages. */
object DocRules {
    const val FOLDER = "Documents/VEER"
    const val MAX_CHARS = 20000
    const val LINES_PER_PAGE = 46
    const val CHARS_PER_LINE = 80

    private val FORMATS = mapOf("pdf" to "application/pdf", "txt" to "text/plain", "md" to "text/markdown")

    fun format(raw: String): String = raw.trim().lowercase().removePrefix(".").let { if (it in FORMATS) it else "pdf" }

    fun mime(format: String): String = FORMATS[format] ?: "application/pdf"

    /** A safe file name from a title: letters, digits, spaces, dot, dash and underscore only. */
    fun fileName(title: String, format: String): String {
        val base = title.map { if (it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_') it else ' ' }
            .joinToString("").trim().replace(Regex("\\s+"), " ").take(50).trim().ifEmpty { "Document" }
        return "$base.${format(format)}"
    }

    fun wrap(text: String, width: Int = CHARS_PER_LINE): List<String> {
        val lines = mutableListOf<String>()
        for (paragraph in text.replace("\r", "").split("\n")) {
            if (paragraph.isBlank()) { lines += ""; continue }
            var line = ""
            for (word in paragraph.trim().split(Regex("\\s+"))) {
                val piece = word.chunked(width)
                for (p in piece) {
                    if (line.isEmpty()) line = p
                    else if (line.length + 1 + p.length <= width) line += " $p"
                    else { lines += line; line = p }
                }
            }
            if (line.isNotEmpty()) lines += line
        }
        return lines
    }

    fun pages(lines: List<String>, perPage: Int = LINES_PER_PAGE): List<List<String>> =
        lines.chunked(perPage).ifEmpty { listOf(emptyList()) }

    fun clip(text: String): String = text.take(MAX_CHARS)
}
