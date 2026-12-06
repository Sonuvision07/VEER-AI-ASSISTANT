package app.shilex.android.health

/** Facts about the app's own state, gathered by [SelfCheck]. Never contains a key or what the user said. */
data class Facts(
    val geminiKey: Boolean,
    val geminiWorks: Boolean?, // null = not tested
    val elevenKey: Boolean,
    val backupKey: Boolean,
    val pcLink: Boolean,
    val mic: Boolean,
    val notifications: Boolean,
    val batteryExempt: Boolean,
    val exactAlarms: Boolean,
    val warnings: Int,
    val lastWarning: String,
    val missionsRunning: Int,
)

/** Turns the facts into a plain report with what to fix first. Pure, so it is unit-tested. */
object HealthRules {
    fun report(f: Facts): String {
        val problems = ArrayList<String>()
        if (!f.geminiKey) problems += "Gemini key is missing: add it in Settings, most features need it."
        else if (f.geminiWorks == false) problems += "Gemini key is set but Gemini did not answer: the key may be wrong, out of quota, or there is no internet."
        if (!f.mic) problems += "Microphone permission is off: Jarvis cannot hear you."
        if (!f.notifications) problems += "Notifications are off: briefings, missions and reminders cannot reach you."
        if (!f.batteryExempt) problems += "Battery saver may stop the wake word: set Battery to Unrestricted for Jarvis."
        if (!f.exactAlarms) problems += "Exact alarms are not allowed: reminders can come a little late."
        if (f.warnings >= 5) problems += "The log shows ${f.warnings} recent warnings. Latest: ${f.lastWarning}"
        val ok = ArrayList<String>()
        if (f.geminiKey && f.geminiWorks != false) ok += "Gemini" + if (f.geminiWorks == true) " (answered)" else ""
        if (f.mic) ok += "microphone"
        if (f.notifications) ok += "notifications"
        if (f.elevenKey) ok += "ElevenLabs key"
        if (f.backupKey) ok += "backup AI key"
        if (f.pcLink) ok += "PC link"
        if (f.missionsRunning > 0) ok += "${f.missionsRunning} mission(s) running"
        val head = if (problems.isEmpty()) "Everything checked looks fine." else "${problems.size} thing(s) to fix:"
        return buildString {
            append(head)
            problems.forEachIndexed { i, p -> append("\n${i + 1}. ").append(p) }
            if (ok.isNotEmpty()) append("\nWorking: ").append(ok.joinToString(", ")).append('.')
        }
    }

    /** The newest warnings (lines with " W ") from the diagnostic log text. */
    fun warnings(log: String, take: Int = 20): List<String> =
        log.lineSequence().filter { it.length > 21 && it[19] == 'W' }.toList().takeLast(take).map { it.substring(21).take(120) }
}
