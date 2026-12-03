package app.shilex.android.lists

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Named lists (grocery, to-do...). Pure, so it is unit-tested. */
object Lists {
    const val MAX_ITEMS = 200
    const val MAX_LISTS = 30

    /** Lowercase, trimmed name so "Grocery" and "grocery " are one list. */
    fun key(name: String): String = name.trim().lowercase(Locale.ROOT).ifEmpty { "to-do" }

    fun encode(lists: Map<String, List<String>>): String = JSONObject().also { o ->
        lists.forEach { (name, items) -> o.put(name, JSONArray(items)) }
    }.toString()

    fun decode(json: String?): Map<String, List<String>> {
        if (json.isNullOrBlank()) return emptyMap()
        return try {
            val o = JSONObject(json)
            o.keys().asSequence().associateWith { k ->
                o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty()
            }
        } catch (e: org.json.JSONException) {
            emptyMap()
        }
    }

    /** Adds [items] (trimmed, no duplicates ignoring case) to the list called [name]. */
    fun add(lists: Map<String, List<String>>, name: String, items: List<String>): Map<String, List<String>> {
        val k = key(name)
        if (k !in lists && lists.size >= MAX_LISTS) return lists
        val current = lists[k].orEmpty().toMutableList()
        items.map { it.trim() }.filter { it.isNotEmpty() }.forEach { item ->
            if (current.none { it.equals(item, ignoreCase = true) } && current.size < MAX_ITEMS) current += item
        }
        return lists + (k to current)
    }

    /**
     * Removes every item that equals or contains a given word of [items] (ignoring case). Returns the new
     * lists and how many items went. An emptied list disappears.
     */
    fun remove(lists: Map<String, List<String>>, name: String, items: List<String>): Pair<Map<String, List<String>>, Int> {
        val k = key(name)
        val current = lists[k] ?: return lists to 0
        val wanted = items.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }
        val kept = current.filter { item -> wanted.none { it in item.lowercase(Locale.ROOT) } }
        val next = if (kept.isEmpty()) lists - k else lists + (k to kept)
        return next to (current.size - kept.size)
    }

    fun clear(lists: Map<String, List<String>>, name: String): Map<String, List<String>> = lists - key(name)

    fun format(name: String, items: List<String>): String =
        if (items.isEmpty()) "${key(name)}: empty" else "${key(name)} (${items.size}):\n" + items.joinToString("\n") { "• $it" }
}
