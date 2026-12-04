package app.shilex.android.tools

import app.shilex.android.money.Clients
import app.shilex.android.money.Entry
import app.shilex.android.money.Ledger
import app.shilex.android.money.MoneyStore
import app.shilex.android.reminders.Reminders
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime

/** Income and expenses, the client list and follow-ups. Everything stays on this phone. */
object MoneyTools {
    fun all(): List<PhoneTool> = listOf(MoneyAdd, MoneyReport, MoneyUndo, ClientSet, ClientList, ClientFollowUp)

    private object MoneyAdd : PhoneTool {
        override val name = "money_add"

        override fun declaration() = Schema.function(
            name,
            "Notes money the user earned or spent, in rupees. \"aaj Rahul se 2000 mile\" → income, who Rahul. " +
                "\"chai pe 50 kharch\" → expense.",
            Schema.number("amount", "Rupees, a positive number.", required = true),
            Schema.boolean("income", "true if earned (default), false if spent."),
            Schema.string("who", "Who paid or was paid, if said."),
            Schema.string("note", "What it was for, if said."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val paise = Ledger.toPaise(args.optDouble("amount", Double.NaN))
                ?: return Results.failed("bad_amount", "Ask for the amount in rupees, like 2000.")
            val income = if (args.has("income")) args.optBoolean("income", true) else true
            val store = MoneyStore(host.context)
            val now = LocalDateTime.now()
            val next = Ledger.add(store.entries, Entry(System.currentTimeMillis(), now, paise, income, args.text("who").take(60), args.text("note").take(100)))
                ?: return Results.failed("full", "The money list is full.")
            store.entries = next
            val today = Ledger.totals(next, now.toLocalDate(), now.toLocalDate())
            return Results.done("Noted ${if (income) "income" else "expense"} ${Ledger.money(paise)}. Today: earned ${Ledger.money(today.earned)}, spent ${Ledger.money(today.spent)}.")
        }
    }

    private object MoneyReport : PhoneTool {
        override val name = "money_report"

        override fun declaration() = Schema.function(name, "The user's income and expenses: today, this week, this month, and the top payer.")

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject =
            Results.done(Ledger.report(MoneyStore(host.context).entries, LocalDate.now()))
    }

    private object MoneyUndo : PhoneTool {
        override val name = "money_undo"

        override fun declaration() = Schema.function(name, "Removes the last money entry, when the user says it was a mistake.")

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val store = MoneyStore(host.context)
            val (rest, gone) = Ledger.removeLast(store.entries)
            if (gone == null) return Results.failed("empty", "There is nothing to remove.")
            store.entries = rest
            return Results.done("Removed ${Ledger.money(gone.paise)} ${if (gone.who.isNotBlank()) "(${gone.who}) " else ""}.".replace(" .", "."))
        }
    }

    private object ClientSet : PhoneTool {
        override val name = "client_set"

        override fun declaration() = Schema.function(
            name,
            "Adds a client or updates one. Status: new, talking, working, paid or lost.",
            Schema.string("name", "The client's name.", required = true),
            Schema.string("status", "new, talking, working, paid or lost."),
            Schema.string("note", "One short note, e.g. what they want or the price."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val status = args.text("status").takeIf { it.isNotEmpty() }?.let { Clients.status(it) ?: return Results.failed("bad_status", "Status must be new, talking, working, paid or lost.") }
            val store = MoneyStore(host.context)
            val next = Clients.upsert(store.clients, args.text("name"), status, args.text("note"), LocalDate.now())
                ?: return Results.failed("bad_client", "Ask for the client's name, or the list is full.")
            store.clients = next
            val c = Clients.find(next, args.text("name"))
            return Results.done("Saved ${c?.name}: ${c?.status}.")
        }
    }

    private object ClientList : PhoneTool {
        override val name = "client_list"

        override fun declaration() = Schema.function(
            name,
            "The client list, and who needs a follow-up.",
            Schema.string("status", "Only this status; default all."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val store = MoneyStore(host.context)
            val only = args.text("status").takeIf { it.isNotEmpty() }?.let { Clients.status(it) }
            val stale = Clients.stale(store.clients, LocalDate.now()).take(5)
            return Results.done(
                Clients.describe(store.clients, only) +
                    if (only == null && stale.isNotEmpty()) "\nNeeds a follow-up: " + stale.joinToString { it.name } else "",
            )
        }
    }

    private object ClientFollowUp : PhoneTool {
        override val name = "client_followup"

        override fun declaration() = Schema.function(
            name,
            "Sets a reminder at 10 AM, some days from now, to follow up with a client.",
            Schema.string("name", "The client's name.", required = true),
            Schema.integer("days", "How many days from now, 1 to 60 (default 2).", required = false),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val name = args.text("name").ifEmpty { return Results.failed("no_name", "Ask which client.") }
            val days = (if (args.has("days")) args.optInt("days", 2) else 2).coerceIn(1, 60)
            val at = LocalDateTime.now().plusDays(days.toLong()).withHour(10).withMinute(0).withSecond(0).withNano(0)
            Reminders(host.context).add("Follow up with $name", at)
            return Results.done("I'll remind you to follow up with $name on %s.".format(app.shilex.android.reminders.ReminderRules.spoken(at)))
        }
    }
}
