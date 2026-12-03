package app.shilex.android.tools

import android.content.Context
import app.shilex.android.lists.Lists
import org.json.JSONObject

object ListTools {
    fun all(): List<PhoneTool> = listOf(ListsTool)

    private object ListsTool : PhoneTool {
        override val name = "lists"

        override fun declaration() = Schema.function(
            name,
            "The user's lists on the phone (grocery, to-do, packing...). action=add puts items on a list, remove takes " +
                "items off (matches by words), show reads one list (or all list names when no name is given), clear empties a list. " +
                "Default list name is \"to-do\". Keep the user's language for names and items.",
            Schema.string("action", "add, remove, show or clear.", required = true, choices = listOf("add", "remove", "show", "clear")),
            Schema.string("list", "List name, e.g. grocery."),
            Schema.strings("items", "Items, for add and remove."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val prefs = host.context.getSharedPreferences("lists", Context.MODE_PRIVATE)
            val lists = Lists.decode(prefs.getString("all", null))
            val name = args.text("list")
            val items = args.optJSONArray("items")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
            fun save(next: Map<String, List<String>>) = prefs.edit().putString("all", Lists.encode(next)).apply()
            return when (args.text("action")) {
                "add" -> {
                    if (items.none { it.isNotBlank() }) return Results.failed("no_items", "Ask what to put on the list.")
                    val next = Lists.add(lists, name, items)
                    if (next === lists) return Results.failed("too_many_lists", "There are too many lists. Remove one first.")
                    save(next)
                    Results.done(Lists.format(name, next[Lists.key(name)].orEmpty()))
                }
                "remove" -> {
                    val (next, removed) = Lists.remove(lists, name, items)
                    save(next)
                    Results.done(
                        if (removed == 0) "Nothing matched on ${Lists.key(name)}." else "Removed $removed. " + Lists.format(name, next[Lists.key(name)].orEmpty()),
                    )
                }
                "clear" -> {
                    save(Lists.clear(lists, name))
                    Results.done("${Lists.key(name)} is cleared.")
                }
                "show" -> {
                    if (name.isBlank()) {
                        Results.done(if (lists.isEmpty()) "No lists yet." else lists.entries.joinToString("\n") { "${it.key}: ${it.value.size} items" })
                    } else {
                        Results.done(Lists.format(name, lists[Lists.key(name)].orEmpty()))
                    }
                }
                else -> Results.failed("bad_action", "Use add, remove, show or clear.")
            }
        }
    }
}
