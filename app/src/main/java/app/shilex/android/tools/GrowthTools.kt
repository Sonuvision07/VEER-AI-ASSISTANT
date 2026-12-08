package app.shilex.android.tools

import app.shilex.android.DiagFile
import app.shilex.android.brain.BrainRules
import app.shilex.android.data.KeyVault
import app.shilex.android.health.HealthRules
import app.shilex.android.health.MistakeLog
import app.shilex.android.health.MistakeRules
import app.shilex.android.health.ModelWatch
import app.shilex.android.memory.Knowledge
import app.shilex.android.memory.MemoryStore
import app.shilex.android.telegram.GeminiText
import app.shilex.android.telegram.TelegramException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** The assistant looking at itself: its failures, the models available, and proposals for the next version. Proposals only. */
object GrowthTools {
    fun all(): List<PhoneTool> = listOf(MyMistakes, CheckModels, TestModels, Ideas)

    private object MyMistakes : PhoneTool {
        override val name = "my_mistakes"

        override fun declaration() = Schema.function(
            name,
            "Shows how each tool has performed (success rate) and, for the ones that fail, the usual reason and what to try. " +
                "Counted on this phone from real tool results; no conversation text is stored. Read it out plainly, including bad news.",
            Schema.boolean("reset", "true only if the user asks to clear the record."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            if (args.optBoolean("reset")) { MistakeLog.clear(host.context.filesDir); return Results.done("The record is cleared.") }
            return Results.done(MistakeRules.report(MistakeLog.load(host.context.filesDir)))
        }
    }

    private object CheckModels : PhoneTool {
        override val name = "check_new_models"

        override fun declaration() = Schema.function(
            name, "Asks Google which Gemini models the user's key can use and says which are the newest stable ones and which are previews. Only reports; changes nothing.",
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject = try {
            val json = withContext(Dispatchers.IO) { GeminiText(KeyVault(host.context)).modelList() }
            Results.done(ModelWatch.summary(ModelWatch.textModels(json), BrainRules.TEXT_MODELS))
        } catch (e: TelegramException) {
            Results.failed("ai_failed", e.message.orEmpty())
        }
    }

    private object TestModels : PhoneTool {
        override val name = "test_models"

        override fun declaration() = Schema.function(
            name,
            "Actually tries the Gemini models (the ones the app uses plus the newest stable flash, flash-lite and pro) with one small question each and " +
                "reports which answered correctly and how fast. Uses a few tiny requests on the user's key. Reports only; changes nothing.",
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject = try {
            val ai = GeminiText(KeyVault(host.context))
            val results = withContext(Dispatchers.IO) {
                val all = ModelWatch.textModels(ai.modelList())
                ModelWatch.candidates(all, BrainRules.TEXT_MODELS).map { it to ai.probe(it) }
            }
            Results.done(ModelWatch.probeReport(results))
        } catch (e: TelegramException) {
            Results.failed("ai_failed", e.message.orEmpty())
        }
    }

    private object Ideas : PhoneTool {
        override val name = "improvement_ideas"

        override fun declaration() = Schema.function(
            name,
            "Writes 3 to 5 concrete proposals for the next version of this app, from the real failure counts and log warnings. " +
                "Saved to the knowledge base as proposals. It never changes anything itself; the user decides.",
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val stats = MistakeLog.load(host.context.filesDir)
            val warnings = runCatching {
                File(host.context.filesDir, DiagFile.NAME).takeIf { it.exists() }?.readText().orEmpty()
            }.getOrDefault("").let { HealthRules.warnings(it, 8) }
            val prompt = "You are the product engineer of a personal voice assistant app. Real data from the user's phone:\n" +
                MistakeRules.report(stats) + "\nRecent warnings (class names only): " + warnings.joinToString(" | ").ifEmpty { "none" } +
                "\n\nPropose 3 to 5 concrete improvements for the next version, most useful first. For each: the problem seen in the data, the change, " +
                "and how to test it. If the data is too thin to show a problem, say so and propose better measuring instead of guessing. Plain text, max 1500 characters."
            return try {
                val text = withContext(Dispatchers.IO) { GeminiText(KeyVault(host.context)).ask(prompt, deep = true) }.take(2500)
                runCatching { MemoryStore(host.context).addKnowledge(Knowledge("Improvement proposals " + java.time.LocalDate.now(), text.take(2000), System.currentTimeMillis())) }
                Results.done(text)
            } catch (e: TelegramException) {
                Results.failed("ai_failed", e.message.orEmpty())
            }
        }
    }
}
