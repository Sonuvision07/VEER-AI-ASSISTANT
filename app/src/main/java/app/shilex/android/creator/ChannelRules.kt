package app.shilex.android.creator

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/** The pure rules behind a story channel: the series tracker, the pre-upload check and the upload calendar. Unit-tested. */
object ChannelRules {
    enum class Level { Fail, Warn, Note }
    data class Finding(val level: Level, val text: String)

    // ---- the series: one line per story, from idea to uploaded ----
    val STATUSES = listOf("idea", "scripted", "video", "uploaded")
    const val MAX_STORIES = 60
    const val MAX_SCRIPT = 8000

    data class Story(val id: Int, val title: String, val status: String, val script: String, val at: Long)

    fun encode(stories: List<Story>): String = JSONArray().also { a ->
        stories.forEach { a.put(JSONObject().put("id", it.id).put("title", it.title).put("status", it.status).put("script", it.script).put("at", it.at)) }
    }.toString()

    fun decode(json: String?): List<Story> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val a = JSONArray(json)
            (0 until a.length()).map { a.getJSONObject(it) }.map {
                Story(it.getInt("id"), it.optString("title"), it.optString("status", "idea"), it.optString("script"), it.optLong("at"))
            }
        } catch (e: org.json.JSONException) {
            emptyList()
        }
    }

    fun add(stories: List<Story>, title: String, script: String, now: Long): Pair<List<Story>, String> {
        val t = title.trim().take(120)
        if (t.isEmpty()) return stories to "Give the story a title."
        if (stories.size >= MAX_STORIES) return stories to "The series is full ($MAX_STORIES stories). Remove an old one first."
        if (stories.any { it.title.equals(t, ignoreCase = true) }) return stories to "A story called \"$t\" is already in the series."
        val id = (stories.maxOfOrNull { it.id } ?: 0) + 1
        val s = script.trim().take(MAX_SCRIPT)
        return stories + Story(id, t, if (s.isEmpty()) "idea" else "scripted", s, now) to "Added story #$id \"$t\" (${if (s.isEmpty()) "idea" else "scripted"})."
    }

    fun setStatus(stories: List<Story>, id: Int, status: String): Pair<List<Story>, String> {
        val st = status.trim().lowercase(Locale.ROOT)
        if (st !in STATUSES) return stories to "Status must be one of: ${STATUSES.joinToString(", ")}."
        if (stories.none { it.id == id }) return stories to "There is no story #$id."
        return stories.map { if (it.id == id) it.copy(status = st) else it } to "Story #$id is now \"$st\"."
    }

    fun setScript(stories: List<Story>, id: Int, script: String): Pair<List<Story>, String> {
        if (stories.none { it.id == id }) return stories to "There is no story #$id."
        val s = script.trim().take(MAX_SCRIPT)
        if (s.isEmpty()) return stories to "The script is empty."
        return stories.map { if (it.id == id) it.copy(script = s, status = if (it.status == "idea") "scripted" else it.status) else it } to "Saved the script for story #$id."
    }

    fun remove(stories: List<Story>, id: Int): Pair<List<Story>, String> =
        if (stories.any { it.id == id }) stories.filter { it.id != id } to "Removed story #$id." else stories to "There is no story #$id."

    fun summary(stories: List<Story>): String {
        if (stories.isEmpty()) return "No stories yet."
        val counts = STATUSES.joinToString(", ") { s -> "${stories.count { it.status == s }} $s" }
        return "$counts.\n" + stories.joinToString("\n") { "#${it.id} [${it.status}] ${it.title} (${words(it.script)} words)" }
    }

    /** The next story to work on: the first one that is not uploaded yet. */
    fun next(stories: List<Story>): Story? = stories.firstOrNull { it.status != "uploaded" }

    // ---- the pre-upload check ----
    const val WORDS_PER_MINUTE = 150
    private val RISKY = listOf("suicide", "self-harm", "self harm", "kill yourself", "rape", "child abuse", "molest")

    fun words(text: String): Int = text.trim().split(Regex("\\s+")).count { it.isNotEmpty() }

    private fun shingles(text: String, n: Int = 3): Set<String> {
        val w = text.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}']+")).filter { it.isNotEmpty() }
        return if (w.size < n) emptySet() else (0..w.size - n).map { w.subList(it, it + n).joinToString(" ") }.toSet()
    }

    /** 0..1 share of three-word phrases two scripts have in common. */
    fun similarity(a: String, b: String): Double {
        val x = shingles(a)
        val y = shingles(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        return x.intersect(y).size.toDouble() / minOf(x.size, y.size)
    }

    fun check(title: String, description: String, tags: String, script: String, minutes: Int, others: List<Pair<String, String>>): List<Finding> {
        val out = mutableListOf<Finding>()
        val t = title.trim()
        when {
            t.isEmpty() -> out += Finding(Level.Fail, "There is no title.")
            t.length > 100 -> out += Finding(Level.Fail, "The title is ${t.length} characters; YouTube allows 100.")
            t.length > 70 -> out += Finding(Level.Warn, "The title is ${t.length} characters; anything past about 70 is cut off in search and on phones.")
        }
        if (t.count { it == '!' } > 1 || (t.length > 8 && t == t.uppercase(Locale.ROOT) && t.any { it.isLetter() })) {
            out += Finding(Level.Warn, "The title shouts (all capitals or many '!'). It can lower trust; keep one strong word.")
        }
        val d = description.trim()
        if (d.length > 5000) out += Finding(Level.Fail, "The description is ${d.length} characters; YouTube allows 5000.")
        else if (d.length < 100) out += Finding(Level.Warn, "The description is short (${d.length}). Write 2 to 3 lines about the story with a few natural keywords.")
        val tagLen = tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }.sumOf { it.length + 1 }
        if (tagLen > 500) out += Finding(Level.Fail, "The tags are $tagLen characters; YouTube allows 500 in total.")
        val w = words(script)
        if (script.isNotBlank() && minutes > 0) {
            val target = minutes * WORDS_PER_MINUTE
            if (w < target * 0.7) out += Finding(Level.Warn, "The script has $w words, about ${w / WORDS_PER_MINUTE} minutes read aloud, not $minutes. Add about ${target - w} words.")
            else if (w > target * 1.3) out += Finding(Level.Warn, "The script has $w words, about ${w / WORDS_PER_MINUTE} minutes read aloud, longer than $minutes. Cut about ${w - target} words.")
        }
        val first = script.trim().split(Regex("(?<=[.!?])\\s+")).firstOrNull().orEmpty()
        if (script.isNotBlank() && words(first) > 25) out += Finding(Level.Warn, "The first sentence has ${words(first)} words. Open with a short hook, under 25 words, in the first 10 seconds.")
        others.map { it to similarity(script, it.second) }.filter { it.second >= 0.3 }.forEach { (o, s) ->
            out += Finding(Level.Warn, "This script shares ${(s * 100).toInt()}% of its phrases with \"${o.first}\". YouTube demotes repetitive, mass-produced videos; change the plot, the setting and the ending, not just the names.")
        }
        val text = "$title $description $script".lowercase(Locale.ROOT)
        RISKY.filter { it in text }.takeIf { it.isNotEmpty() }?.let {
            out += Finding(Level.Warn, "It mentions ${it.joinToString(", ")}. Keep it non-graphic and not instructional, or YouTube may age-restrict or remove it.")
        }
        out += Finding(Level.Note, "In YouTube Studio, under 'Altered content', say yes if a realistic-looking scene or voice is made by AI. Clearly unreal horror art usually needs no label, but when unsure, label it.")
        return out.sortedBy { it.level.ordinal }
    }

    fun report(findings: List<Finding>): String {
        val bad = findings.count { it.level == Level.Fail }
        val warn = findings.count { it.level == Level.Warn }
        val head = when {
            bad > 0 -> "NOT READY: $bad must-fix, $warn to look at."
            warn > 0 -> "Nearly ready: $warn thing(s) to look at."
            else -> "Looks ready."
        }
        return head + "\n" + findings.joinToString("\n") { "${it.level.name.uppercase(Locale.ROOT)}: ${it.text}" }
    }

    // ---- the upload calendar for a US audience, shown in Indian time ----
    private val US = ZoneId.of("America/New_York")
    private val IST = ZoneId.of("Asia/Kolkata")

    /** Evening slots when many US viewers watch; horror does best late on Friday and Saturday. */
    fun days(perWeek: Int): List<DayOfWeek> = when (perWeek.coerceIn(1, 7)) {
        1 -> listOf(DayOfWeek.FRIDAY)
        2 -> listOf(DayOfWeek.FRIDAY, DayOfWeek.SUNDAY)
        3 -> listOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY, DayOfWeek.SATURDAY)
        4 -> listOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SUNDAY)
        5 -> listOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)
        6 -> DayOfWeek.values().filter { it != DayOfWeek.MONDAY }
        else -> DayOfWeek.values().toList()
    }

    fun slot(date: LocalDate, hourEt: Int = 19): ZonedDateTime = date.atTime(hourEt.coerceIn(0, 23), 0).atZone(US)

    fun calendar(start: LocalDate, perWeek: Int, weeks: Int, hourEt: Int = 19): List<ZonedDateTime> {
        val wanted = days(perWeek).toSet()
        return (0 until weeks.coerceIn(1, 12) * 7).map { start.plusDays(it.toLong()) }.filter { it.dayOfWeek in wanted }.map { slot(it, hourEt) }
    }

    fun calendarText(slots: List<ZonedDateTime>): String = slots.mapIndexed { i, z ->
        val ist = z.withZoneSameInstant(IST)
        "${i + 1}. ${z.dayOfWeek.name.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase() }} ${z.toLocalDate()} " +
            "${"%02d:%02d".format(z.hour, z.minute)} US Eastern = ${ist.toLocalDate()} ${"%02d:%02d".format(ist.hour, ist.minute)} India"
    }.joinToString("\n")

    fun identityPrompt(niche: String, audience: String): String =
        "Help name and shape a YouTube channel. Niche: $niche. Audience: ${audience.ifEmpty { "USA, English" }}. Give: 10 channel name ideas (short, easy to say and spell, " +
            "no famous brand names; mark the 3 best and why), a one-line tagline for each of the 3 best, the channel's promise in one sentence, a 3-sentence 'About' text, " +
            "a profile picture idea and a banner idea described so an image tool can draw them, a consistent look (colours, fonts, mood), and the voice of the narrator. " +
            "Tell the user to search each name on YouTube and Google first to check it is free. Keep it under 450 words."
}
