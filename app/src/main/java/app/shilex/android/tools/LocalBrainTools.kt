package app.shilex.android.tools

import app.shilex.android.brain.local.BrainConfig
import app.shilex.android.brain.local.BrainMode
import app.shilex.android.brain.local.Layer
import app.shilex.android.brain.local.LocalBrain
import app.shilex.android.brain.local.LocalBrainException
import app.shilex.android.brain.local.LocalRules
import app.shilex.android.brain.router.BrainRouter
import app.shilex.android.data.KeyVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The independent brain: ask one of its five layers by name, and check that the server is up. */
object LocalBrainTools {
    fun all(): List<PhoneTool> = listOf(Ask, Status, Route)

    private object Ask : PhoneTool {
        override val name = "brain_ask"

        override fun declaration() = Schema.function(
            name,
            "Asks one layer of the user's own local brain (no external AI company): fast (short questions), reasoning (hard problems), memory (what the user told before), " +
                "knowledge (answers only from the user's saved knowledge, with citations, or says it isn't there), planning (steps for a multi-step job). Needs the local brain set up in Settings.",
            Schema.string("layer", "fast, reasoning, memory, knowledge or planning.", required = true),
            Schema.string("question", "The question or goal.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val layer = Layer.parse(args.text("layer")) ?: return Results.failed("bad_layer", "Use fast, reasoning, memory, knowledge or planning.")
            val question = args.text("question").trim().ifEmpty { return Results.failed("no_question", "Ask what to ask.") }
            val vault = KeyVault(host.context)
            if (!LocalBrain.configured(vault)) return Results.failed("no_local_brain", "The local brain isn't set up. Tell the user to open Settings, AI Brain.")
            return try {
                Results.done("Answer from the local brain (${layer.name.lowercase()}):\n" + withContext(Dispatchers.IO) { LocalBrain.layer(host.context, vault, layer, question) }.take(3500))
            } catch (e: LocalBrainException) {
                Results.failed("local_brain_failed", e.message.orEmpty())
            }
        }
    }

    private object Route : PhoneTool {
        override val name = "brain_route"

        override fun declaration() = Schema.function(
            name,
            "Shows which engine would handle a request (calculator, reminder engine, memory, small chat model, coding model, research agent, planning or reasoning) without running it.",
            Schema.string("request", "The request to classify.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val r = BrainRouter.route(args.text("request").ifBlank { return Results.failed("no_request", "Give the request.") })
            return Results.done("${r.name}: ${r.engine}" + if (r.needsModel) "" else ". Answered locally with no AI model.")
        }
    }

    private object Status : PhoneTool {
        override val name = "brain_status"

        override fun declaration() = Schema.function(
            name,
            "Says which brain mode is on (offline, hybrid or own cloud server), whether the local server answers, and whether the chosen models are installed on it.",
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val v = KeyVault(host.context)
            val mode = BrainConfig.mode(v)
            val modeText = when (mode) {
                BrainMode.Offline -> "Offline: only your own server and the phone's commands, no external AI."
                BrainMode.Hybrid -> "Hybrid: your own server first, an external AI only when needed."
                BrainMode.Cloud -> "Own cloud server: your server over HTTPS, no external AI."
            }
            val client = LocalBrain.client(v) ?: return Results.done("$modeText\nNo local server is set up yet (Settings, AI Brain), so the external AI is used as before.")
            return try {
                val models = withContext(Dispatchers.IO) { client.models() }
                val wanted = listOf("fast" to BrainConfig.fastModel(v), "reasoning" to BrainConfig.reasonModel(v), "coding" to BrainConfig.codeModel(v), "embeddings" to BrainConfig.embedModel(v))
                Results.done("$modeText\nThe server answers. Models: " + wanted.joinToString("; ") { (what, m) -> "$what $m ${if (LocalRules.installed(m, models)) "installed" else "NOT installed"}" })
            } catch (e: LocalBrainException) {
                Results.done("$modeText\nThe server does not answer: ${e.message}.")
            }
        }
    }
}
