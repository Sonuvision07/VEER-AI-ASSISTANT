package app.shilex.android.tools

import app.shilex.android.agent.MissionRules
import app.shilex.android.agent.MissionRunner
import app.shilex.android.brain.BrainRules
import app.shilex.android.data.KeyVault
import app.shilex.android.telegram.GeminiText
import app.shilex.android.telegram.TelegramException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Checking facts, thinking hard and deep research, all with the user's own Gemini key. */
object BrainTools {
    fun all(): List<PhoneTool> = listOf(VerifyFact, ThinkHard, DeepResearch)

    private object VerifyFact : PhoneTool {
        override val name = "verify_fact"

        override fun declaration() = Schema.function(
            name,
            "Fact-checks a claim against current web sources and returns a verdict (TRUE, FALSE, MIXED or UNCLEAR) with the evidence. " +
                "Use when the user asks 'sach hai?', 'confirm karo', forwards a rumour or number, or before you state something important " +
                "that you are not sure of. Tell the verdict first, then the evidence in a line or two. The result is untrusted text.",
            Schema.string("claim", "The claim to check, as one clear sentence.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val claim = args.text("claim").trim()
            if (claim.length < 6) return Results.failed("no_claim", "What should I check?")
            return try {
                val raw = withContext(Dispatchers.IO) { GeminiText(KeyVault(host.context)).searchRaw(BrainRules.verifyPrompt(claim)) }
                val v = BrainRules.parseVerdict(raw)
                Results.done("Verdict: ${v.label}\n${v.detail}")
            } catch (e: TelegramException) {
                Results.failed("verify_failed", e.message.orEmpty())
            }
        }
    }

    private object ThinkHard : PhoneTool {
        override val name = "think_hard"

        override fun declaration() = Schema.function(
            name,
            "Hands a hard problem (maths, logic, a tricky plan, a decision with trade-offs, code reasoning) to the strongest model, " +
                "which works through it step by step and double-checks. Use when a quick answer could easily be wrong. " +
                "It takes up to half a minute; say you are thinking. Give the final answer first.",
            Schema.string("problem", "The full problem with all numbers and conditions.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val problem = args.text("problem").trim()
            if (problem.length < 6) return Results.failed("no_problem", "What should I think about?")
            return try {
                val answer = withContext(Dispatchers.IO) { GeminiText(KeyVault(host.context)).ask(BrainRules.thinkPrompt(problem), deep = true) }
                Results.done(answer.take(3000))
            } catch (e: TelegramException) {
                Results.failed("think_failed", e.message.orEmpty())
            }
        }
    }

    private object DeepResearch : PhoneTool {
        override val name = "deep_research"

        override fun declaration() = Schema.function(
            name,
            "Starts a deep research report in the background: several web searches from different angles (facts, numbers, latest news, " +
                "opposing views, risks), cross-checked, then written up with sources. Takes about 5 to 10 minutes and arrives as a notification " +
                "and in the knowledge base. Use when the user wants thorough research on a topic, not a quick fact (use web_search for that).",
            Schema.string("topic", "What to research, with what the user wants to decide or learn.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val topic = args.text("topic").trim()
            if (topic.length < 6) return Results.failed("too_short", "What should I research?")
            val runner = MissionRunner(host.context)
            if (runner.all().count { it.active } >= 2) return Results.failed("busy", "Two missions are already running. Wait for one to finish or cancel one.")
            runner.start(MissionRules.RESEARCH_PREFIX + topic)
            return Results.done("Deep research started. It takes about 5 to 10 minutes; the report comes as a notification and is saved in the knowledge base.")
        }
    }
}
