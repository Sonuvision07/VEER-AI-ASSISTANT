package app.shilex.android.crash

/** Pure parts of the opt-in crash report, unit-tested. It never contains messages, only where it broke. */
object CrashRules {
    const val MAX_FRAMES = 25
    const val MAX_CHAUSES = 4
    const val MAX_TEXT = 3500
    const val DIAG_LINES = 12

    private val KEYS = Regex("AIza[0-9A-Za-z_-]{10,}|\\d{5,}:[A-Za-z0-9_-]{30,}|sk_[0-9A-Za-z]{16,}")

    /** The exception class names and the code places (no message text, which can hold what the user said). */
    fun stack(error: Throwable): String = buildString {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < MAX_CHAUSES) {
            append(if (depth == 0) "" else "Caused by ").append(current.javaClass.name).append('\n')
            current.stackTrace.take(MAX_FRAMES).forEach { append("  at ").append(it).append('\n') }
            current = current.cause?.takeIf { it !== current }
            depth++
        }
    }.trimEnd()

    /** Diagnostic lines hold states and timings only; this still blanks anything key-shaped. */
    fun diagTail(log: String, lines: Int = DIAG_LINES): String =
        log.lineSequence().filter { it.isNotBlank() }.toList().takeLast(lines).joinToString("\n") { KEYS.replace(it, "[key]") }

    fun report(build: Int, android: Int, device: String, thread: String, error: Throwable, diag: String): String =
        ("VEER Jarvis crash\nBuild $build, Android $android, $device\nThread: $thread\n\n${stack(error)}" +
            (if (diag.isBlank()) "" else "\n\nLast log lines:\n${diagTail(diag)}"))
            .let { KEYS.replace(it, "[key]") }
            .take(MAX_TEXT)
}
