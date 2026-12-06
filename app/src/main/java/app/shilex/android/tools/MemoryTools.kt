package app.shilex.android.tools

import app.shilex.android.Diag
import app.shilex.android.memory.Knowledge
import app.shilex.android.memory.MemoryRules
import app.shilex.android.memory.MemorySearch
import app.shilex.android.memory.MemoryStore
import app.shilex.android.memory.Routine
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Memory ("remember I parked on level 2") and routines ("Good morning"), kept on this phone.
 * Saving or changing either is held for the user's Allow after other people's text was read
 * in the turn (TurnTrust), so a message can't plant a memory or a routine.
 */
object MemoryTools {
    fun all(): List<PhoneTool> = listOf(Remember, Recall, Forget, SaveKnowledge, RoutineSave, RoutineRun)

    private object Remember : PhoneTool {
        override val name = "remember"

        override fun declaration() = Schema.function(
            name,
            "Saves a short note the user asked to remember (where they parked, a size, a name). Never passwords, PINs, OTPs or card numbers.",
            Schema.string("note", "The note in the user's words, short and self-contained.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val note = args.text("note").take(MemoryRules.MAX_LENGTH).ifEmpty { return Results.failed("empty", "Ask what to remember.") }
            if (MemoryRules.looksSecret(note)) {
                return Results.failed("secret", "That looks like a password, PIN, code or card number. Say it isn't kept, for the user's safety.")
            }
            MemoryStore(host.context).addNote(note)
            Diag.i("memory: note saved")
            return Results.done("Remembered on this phone.")
        }
    }

    private object Recall : PhoneTool {
        override val name = "recall"

        override fun declaration() = Schema.function(
            name,
            "Searches everything the user asked to remember (short notes and saved knowledge) by meaning, not just exact words. Finds notes the user asked to remember ('where did I park?', 'what's my shoe size?'). Empty query lists the latest.",
            Schema.string("query", "A few key words, e.g. parked."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val found = MemorySearch.search(host.context, args.text("query"))
            if (found.isEmpty()) return Results.done("Nothing remembered about that.")
            return Results.done(found.joinToString("\n") {
                val day = DAY.format(Instant.ofEpochMilli(it.atMillis).atZone(ZoneId.systemDefault()))
                if (it.title != null) "- [${it.title}] ${it.text} (saved $day)" else "- ${it.text} (saved $day)"
            })
        }
    }

    private object Forget : PhoneTool {
        override val name = "forget"

        override fun declaration() = Schema.function(
            name,
            "Deletes the remembered note that best matches, or every note for 'all'.",
            Schema.string("query", "Key words of the note, or all.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val store = MemoryStore(host.context)
            val gone = store.forget(args.text("query")) + store.forgetKnowledge(args.text("query"))
            return if (gone == 0) Results.done("No note matched; nothing deleted.") else Results.done("Deleted $gone note(s).")
        }
    }

    private object SaveKnowledge : PhoneTool {
        override val name = "save_knowledge"

        override fun declaration() = Schema.function(
            name,
            "Saves a longer item to the user's knowledge base so they can ask about it later: a summary of an article or page " +
                "(after read_page), a how-to, a plan, notes from a document. Write a clear summary, not the raw text. Never secrets.",
            Schema.string("title", "A short title, e.g. 'GST filing steps'.", required = true),
            Schema.string("text", "The summary or content to keep, up to about 2000 characters.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val title = args.text("title").take(80).ifEmpty { return Results.failed("empty", "Give it a title.") }
            val text = args.text("text").take(MemoryRules.MAX_KNOWLEDGE_TEXT).ifEmpty { return Results.failed("empty", "Nothing to save.") }
            if (MemoryRules.looksSecret(title + " " + text)) {
                return Results.failed("secret", "That looks like a password, PIN, code or card number. Say it isn't kept, for the user's safety.")
            }
            MemoryStore(host.context).addKnowledge(Knowledge(title, text, System.currentTimeMillis()))
            return Results.done("Saved to the knowledge base on this phone.")
        }
    }

    private object RoutineSave : PhoneTool {
        override val name = "routine_save"

        override fun declaration() = Schema.function(
            name,
            "Saves a routine: a name and plain-language steps, run later with routine_run. Same name replaces it.",
            Schema.string("name", "e.g. Good night", required = true),
            Schema.strings("steps", "Steps in order, each a short request, e.g. \"Set an alarm for 6:30\"."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val name = args.text("name").take(40).ifEmpty { return Results.failed("no_name", "Ask what to call the routine.") }
            val list = args.optJSONArray("steps")
            val steps = (0 until (list?.length() ?: 0)).map { list!!.optString(it).trim().take(120) }.filter { it.isNotEmpty() }
            if (steps.isEmpty()) return Results.failed("no_steps", "Ask what the routine should do, step by step.")
            if (steps.size > MemoryRules.MAX_STEPS) return Results.failed("too_long", "At most ${MemoryRules.MAX_STEPS} steps.")
            if (steps.any(MemoryRules::looksSecret)) return Results.failed("secret", "Routines can't hold passwords, PINs, codes or card numbers.")
            MemoryStore(host.context).saveRoutine(Routine(name, steps))
            return Results.done("Saved \"$name\" with ${steps.size} steps. Say \"$name\" to run it.")
        }
    }

    private object RoutineRun : PhoneTool {
        override val name = "routine_run"

        override fun declaration() = Schema.function(
            name,
            "Gets a routine's steps to carry out now, in order, with the normal tools (\"good morning\"). Empty name lists them.",
            Schema.string("name", "The routine's name."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val all = MemoryStore(host.context).routines()
            val routine = MemoryRules.routine(args.text("name"), all)
                ?: return Results.done("Routines: " + all.joinToString { it.name } + ". Ask which one, or offer to make a new one.")
            return Results.done(
                "Do these steps of \"${routine.name}\" now, in order, with the tools; risky ones still need the user's OK. " +
                    "Then give one short summary.\n" + routine.steps.mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n"),
            )
        }
    }

    private val DAY = DateTimeFormatter.ofPattern("d MMM")
}
