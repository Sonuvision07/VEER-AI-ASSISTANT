package app.shilex.android.tools

import app.shilex.android.decision.DecisionRules
import app.shilex.android.task.Capabilities
import org.json.JSONObject

/** The decision card for a request: which way, which model, which tools, what order, how much effort, when to stop, when to ask. */
object DecisionTools {
    fun all(): List<PhoneTool> = listOf(Decide)

    private object Decide : PhoneTool {
        override val name = "decide"

        override fun declaration() = Schema.function(
            name,
            "Use for a big, unclear or many-part request BEFORE acting. Returns the plan: whether to answer, use a tool or run a mission, which model strength, the order of the parts, " +
                "how much effort, whether the user must agree first, and when to stop. Follow it. Simple one-step requests don't need it.",
            Schema.string("request", "The user's request in their words.", required = true),
            Schema.boolean("has_media", "true if a photo, file or video is part of it."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val request = args.text("request").trim().ifEmpty { return Results.failed("no_request", "Ask what they want.") }
            val d = DecisionRules.decide(request, args.optBoolean("has_media")) { Capabilities.of(it)?.risk }
            return Results.done(DecisionRules.render(d))
        }
    }
}
