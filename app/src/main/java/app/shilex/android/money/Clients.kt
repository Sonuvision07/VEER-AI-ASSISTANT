package app.shilex.android.money

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate

data class Client(val name: String, val status: String, val note: String, val updated: LocalDate)

/** The user's client list: who, where it stands, one note. Pure and unit-tested. */
object Clients {
    const val MAX = 300
    val STATUSES = listOf("new", "talking", "working", "paid", "lost")

    fun status(text: String): String? {
        val t = text.trim().lowercase()
        return STATUSES.firstOrNull { it == t } ?: when (t) {
            "lead", "naya" -> "new"
            "baat", "contacted", "negotiating" -> "talking"
            "in progress", "kaam", "active" -> "working"
            "done", "completed", "mil gaya" -> "paid"
            "rejected", "cancelled", "no" -> "lost"
            else -> null
        }
    }

    private fun same(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)

    /** Adds the client, or updates the one with that name (a blank note keeps the old note). */
    fun upsert(list: List<Client>, name: String, status: String?, note: String, today: LocalDate): List<Client>? {
        val clean = name.trim().take(60)
        if (clean.isEmpty()) return null
        val old = list.firstOrNull { same(it.name, clean) }
        if (old == null && list.size >= MAX) return null
        val next = Client(old?.name ?: clean, status ?: old?.status ?: "new", note.trim().take(200).ifEmpty { old?.note.orEmpty() }, today)
        return list.filterNot { same(it.name, clean) } + next
    }

    fun remove(list: List<Client>, name: String): List<Client> = list.filterNot { same(it.name, name) }

    fun find(list: List<Client>, name: String): Client? = list.firstOrNull { same(it.name, name) }
        ?: list.filter { it.name.contains(name.trim(), ignoreCase = true) }.singleOrNull()

    fun encode(list: List<Client>): String = JSONArray().also { a ->
        list.forEach { a.put(JSONObject().put("n", it.name).put("s", it.status).put("o", it.note).put("u", it.updated.toString())) }
    }.toString()

    fun decode(json: String?): List<Client> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val a = JSONArray(json)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("n").ifBlank { return@mapNotNull null }
                Client(name, o.optString("s", "new"), o.optString("o"), runCatching { LocalDate.parse(o.optString("u")) }.getOrDefault(LocalDate.now()))
            }
        } catch (_: JSONException) {
            emptyList()
        }
    }

    /** The list as lines, optionally only one status; paid and lost last. */
    fun describe(list: List<Client>, only: String?): String {
        val shown = list.filter { only == null || it.status == only }
            .sortedWith(compareBy({ STATUSES.indexOf(it.status).let { i -> if (i >= 3) i + 10 else i } }, { it.name.lowercase() }))
        if (shown.isEmpty()) return if (only == null) "No clients yet." else "No clients with status $only."
        return shown.take(25).joinToString("\n") { "- ${it.name} [${it.status}]" + if (it.note.isNotBlank()) ": ${it.note}" else "" } +
            if (shown.size > 25) "\n…and ${shown.size - 25} more" else ""
    }

    /** Clients still open (new, talking, working) with nothing noted for [days] days: time to follow up. */
    fun stale(list: List<Client>, today: LocalDate, days: Long = 3): List<Client> =
        list.filter { it.status in listOf("new", "talking", "working") && it.updated.plusDays(days).isBefore(today.plusDays(1)) }
            .sortedBy { it.updated }
}
