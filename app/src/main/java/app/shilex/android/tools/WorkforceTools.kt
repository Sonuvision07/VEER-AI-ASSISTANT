package app.shilex.android.tools

import app.shilex.android.agent.MissionRunner
import app.shilex.android.workforce.AgentLog
import app.shilex.android.workforce.AgentScope
import app.shilex.android.workforce.WorkforceRules
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The team of specialist agents: who they are, what each may use, their history, and a way to put a goal to the whole team. */
object WorkforceTools {
    fun all(): List<PhoneTool> = listOf(Team, Focus)

    private val DAY = DateTimeFormatter.ofPattern("d MMM, HH:mm")

    private object Team : PhoneTool {
        override val name = "agent_team"

        override fun declaration() = Schema.function(
            name,
            "The VEER team of specialist agents (research, coding, business, finance, content, personal, security, learning, system, quality) led by the Mission Controller. " +
                "list: the agents and what each does. show: one agent's duty, tools, what counts as a finished job and its history. assign: which agents a goal would need, without starting. " +
                "history: an agent's recent tasks. start: the team works on a goal in the background (plan, specialists in turn, Quality agent tests the result); it cannot send, pay or log in.",
            Schema.string("action", "list, show, assign, history or start.", required = true),
            Schema.string("agent", "Agent name for show and history, e.g. finance."),
            Schema.string("goal", "The goal for assign or start."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val log = AgentLog(host.context)
            return when (args.text("action").lowercase()) {
                "list" -> Results.done(WorkforceRules.agents.joinToString("\n") { "- ${it.title}: ${it.duty}" } + "\nThe Mission Controller coordinates them and no agent has unrestricted access.")
                "show" -> {
                    val a = WorkforceRules.find(args.text("agent")) ?: return Results.failed("no_agent", "Name one: " + WorkforceRules.agents.joinToString { it.role.id })
                    Results.done(WorkforceRules.describe(a, WorkforceRules.stats(log.all(), a.role)) + "\nTools: " + a.tools.sorted().joinToString())
                }
                "history" -> {
                    val a = WorkforceRules.find(args.text("agent")) ?: return Results.failed("no_agent", "Name one: " + WorkforceRules.agents.joinToString { it.role.id })
                    val rows = log.forRole(a.role).takeLast(8)
                    if (rows.isEmpty()) Results.done("${a.title} has no tasks yet.") else Results.done(
                        "${a.title}, latest tasks:\n" + rows.joinToString("\n") {
                            "- ${DAY.format(Instant.ofEpochMilli(it.at).atZone(ZoneId.systemDefault()))}: ${it.step.take(70)} (${if (it.ok) "met its check" else "did not fully meet its check"}, ${it.tries} attempt(s))"
                        },
                    )
                }
                "assign" -> {
                    val goal = args.text("goal").ifBlank { return Results.failed("no_goal", "Ask for the goal.") }
                    Results.done("The Mission Controller would use: " + WorkforceRules.assign(goal).joinToString(" -> ") { WorkforceRules.agent(it)?.title ?: it.id })
                }
                "start" -> {
                    val goal = args.text("goal").trim()
                    if (goal.length < 8) return Results.failed("too_short", "Ask what the goal is, in a sentence or two.")
                    val runner = MissionRunner(host.context)
                    if (runner.all().count { it.active } >= 2) return Results.failed("busy", "Two missions are already running. Wait for one to finish or cancel one.")
                    runner.start(WorkforceRules.TEAM_PREFIX + goal)
                    Results.done("The team has started: " + WorkforceRules.assign(goal).joinToString(" -> ") { WorkforceRules.agent(it)?.title ?: it.id } + ". The result comes as a notification in about 5 to 10 minutes.")
                }
                else -> Results.failed("bad_action", "Use list, show, assign, history or start.")
            }
        }
    }

    private object Focus : PhoneTool {
        override val name = "agent_focus"

        override fun declaration() = Schema.function(
            name,
            "Works as ONE agent for the next ${WorkforceRules.SCOPE_MINUTES} minutes: only that agent's tools (and the common ones) can be used, everything else is refused. " +
                "Use when the user says 'finance agent mode' or wants a narrower, safer assistant. agent none (or 'normal mode') switches it off.",
            Schema.string("agent", "research, coding, business, finance, creator, personal, security, learning, system, quality, or none.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val who = args.text("agent").trim()
            if (who.equals("none", true) || who.equals("normal", true) || who.isEmpty()) {
                AgentScope.set(null)
                return Results.done("Back to the normal assistant with all its tools.")
            }
            val a = WorkforceRules.find(who) ?: return Results.failed("no_agent", "Name one: " + WorkforceRules.agents.joinToString { it.role.id } + ", or none.")
            AgentScope.set(a.role)
            return Results.done("Working as the ${a.title} for ${WorkforceRules.SCOPE_MINUTES} minutes: only its ${a.tools.size} tools and the common ones. Say 'normal mode' to lift it.")
        }
    }
}
