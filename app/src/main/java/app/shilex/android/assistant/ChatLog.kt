package app.shilex.android.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One thing said in an earlier session. */
data class Said(val fromUser: Boolean, val text: String, val time: Long)

/** The kept record of past chats and how it is shown to Gemini. Pure, so it is unit-tested. */
object ChatLog {
    const val MAX_LINES = 2000
    const val MAX_LINE = 300
    const val MAX_BLOCK = 6000

    private val WHEN = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH)

    fun encode(lines: List<Said>): String = JSONArray().also { a ->
        lines.forEach { a.put(JSONObject().put("u", it.fromUser).put("t", it.text).put("at", it.time)) }
    }.toString()

    /** Lines from [json]; unreadable storage is an empty history, never a crash. */
    fun decode(json: String?): List<Said> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val a = JSONArray(json)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val text = o.optString("t").trim()
                if (text.isEmpty()) null else Said(o.optBoolean("u"), text.take(MAX_LINE), o.optLong("at"))
            }
        } catch (e: org.json.JSONException) {
            emptyList()
        }
    }

    /** [old] plus [added] (blank lines dropped, long ones cut), keeping the newest [MAX_LINES]. */
    fun append(old: List<Said>, added: List<Said>): List<Said> =
        (old + added.mapNotNull { s -> s.text.trim().takeIf { it.isNotEmpty() }?.let { s.copy(text = it.take(MAX_LINE)) } })
            .takeLast(MAX_LINES)

    /** What goes into Gemini's instructions: newest lines that fit [MAX_BLOCK], oldest first. Empty if none. */
    fun block(lines: List<Said>, zone: ZoneId): String {
        val shown = ArrayDeque<String>()
        var size = 0
        for (s in lines.asReversed()) {
            val at = if (s.time > 0) "[${WHEN.format(Instant.ofEpochMilli(s.time).atZone(zone))}] " else ""
            val line = "$at${if (s.fromUser) "User" else "You"}: ${s.text}"
            if (size + line.length + 1 > MAX_BLOCK) break
            size += line.length + 1
            shown.addFirst(line)
        }
        return shown.joinToString("\n")
    }
}

/** Searching the kept chats. Pure, so it is unit-tested. */
object ChatSearch {
    /** Lines whose words overlap [query] most, with the line before for context, newest first. */
    fun find(lines: List<Said>, query: String, limit: Int = 6): List<Said> {
        if (query.isBlank()) return lines.takeLast(limit).reversed()
        return lines.withIndex()
            .map { (i, s) -> Triple(i, s, app.shilex.android.memory.MemoryRules.overlap(query, s.text)) }
            .filter { it.third > 0 }
            .sortedWith(compareByDescending<Triple<Int, Said, Int>> { it.third }.thenByDescending { it.first })
            .take(limit)
            .map { it.second }
    }
}
