package app.shilex.android.tools

import app.shilex.android.agent.MissionRules
import app.shilex.android.agent.MissionRunner
import org.json.JSONObject

/** Big goals handed to the assistant to work on in the background, step by step. */
object AgentTools {
    fun all(): List<PhoneTool> = listOf(Start, Status, Cancel)

    private object Start : PhoneTool {
        override val name = "mission_start"

        override fun declaration() = Schema.function(
            name,
            "Starts a long background mission: the assistant plans it, then researches and writes step by step on its own for several " +
                "minutes and sends the result as a notification. Use for big goals that need research and writing " +
                "(a business plan, a content calendar, a market study, a launch plan, a learning plan), not for quick answers. " +
                "It cannot send, pay or log in. Tell the user it has started and that the result comes as a notification.",
            Schema.string("goal", "The goal in the user's words, with the detail they gave (topic, audience, budget, language).", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val goal = args.text("goal").trim()
            if (goal.length < 8) return Results.failed("too_short", "Ask what the goal is, in a sentence or two.")
            val runner = MissionRunner(host.context)
            if (runner.all().count { it.active } >= 2) return Results.failed("busy", "Two missions are already running. Wait for one to finish or cancel one.")
            runner.start(goal)
            return Results.done("Mission started in the background. It may take about 5 to 10 minutes; the result comes as a notification.")
        }
    }

    private object Status : PhoneTool {
        override val name = "mission_status"

        override fun declaration() = Schema.function(
            name,
            "Shows the user's background missions: progress, or the final result of a finished one. Query picks one by words from its goal.",
            Schema.string("query", "Words from the goal; empty for the latest."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val missions = MissionRunner(host.context).all()
            if (missions.isEmpty()) return Results.done("No missions yet.")
            val m = MissionRules.pick(missions, args.text("query")) ?: return Results.done("No mission matches that.")
            val body = if (m.summary.isNotEmpty()) "\n" + m.summary else "\n" + m.steps.joinToString("\n") { (if (it.result != null) "[done] " else "[todo] ") + it.text }
            return Results.done("Mission: ${m.goal}\nStatus: ${MissionRules.progress(m)}$body")
        }
    }

    private object Cancel : PhoneTool {
        override val name = "mission_cancel"

        override fun declaration() = Schema.function(
            name,
            "Stops a running background mission. Query picks it by words from its goal; empty for the latest running one.",
            Schema.string("query", "Words from the goal."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val runner = MissionRunner(host.context)
            val m = MissionRules.pick(runner.all().filter { it.active }, args.text("query")) ?: return Results.done("No running mission to stop.")
            runner.cancel(m.id)
            return Results.done("Stopped: ${m.goal}")
        }
    }
}
