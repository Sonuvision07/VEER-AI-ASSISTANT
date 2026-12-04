package app.shilex.android.tools

import app.shilex.android.coding.CodeRules
import app.shilex.android.coding.CodingException
import app.shilex.android.coding.CodingStore
import app.shilex.android.data.KeyVault
import app.shilex.android.telegram.GeminiText
import app.shilex.android.telegram.TelegramException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Jarvis writes small Android apps (one Kotlin file), commits them to the user's own GitHub repo and
 * has GitHub Actions build the APK. Everything is checked with the user first; see Instructions.
 */
object CodingTools {
    fun all(): List<PhoneTool> = listOf(AppCreate, AppChange, AppStatus, AppList)

    private val LONG_CLIENT: OkHttpClient = OkHttpClient.Builder().callTimeout(170, TimeUnit.SECONDS).readTimeout(150, TimeUnit.SECONDS).build()

    private fun notReady(store: CodingStore): JSONObject? = if (store.ready) null else Results.failed(
        "no_github",
        "Coding isn't set up. Tell the user to add a GitHub token and repository in Settings → Coding.",
    )

    private fun fail(e: Exception): JSONObject = Results.failed("coding", e.message ?: "That didn't work.")

    private fun writeAndBuild(store: CodingStore, slug: String, label: String, code: String): String {
        val api = store.api()
        if (api.file(CodeRules.WORKFLOW_PATH) == null) api.put(CodeRules.WORKFLOW_PATH, CodeRules.WORKFLOW, "Add the app build workflow")
        if (api.file("apps/$slug/build.gradle.kts") == null) {
            CodeRules.templateFiles(slug, label).forEach { (path, text) -> api.put(path, text, "Add $slug") }
        }
        api.put(CodeRules.sourcePath(slug), code, "Update $slug")
        api.build(slug)
        return "Saved and started the build. It takes about 5 minutes; ask for the status then."
    }

    private object AppCreate : PhoneTool {
        override val name = "app_create"

        override fun declaration() = Schema.function(
            name,
            "Writes a new small Android app from the user's idea, saves it to their GitHub repo and starts building the APK. " +
                "Only simple one-screen apps. Read the idea back and wait for a yes first.",
            Schema.string("name", "A short app name, e.g. Notes.", required = true),
            Schema.string("idea", "What the app should do, in the user's words.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val store = CodingStore(host.context)
            notReady(store)?.let { return it }
            val name = args.text("name")
            val slug = CodeRules.slug(name) ?: return Results.failed("bad_name", "Ask for a short app name using letters, like Notes.")
            val idea = args.text("idea").take(1500).ifEmpty { return Results.failed("no_idea", "Ask what the app should do.") }
            return try {
                withContext(Dispatchers.IO) {
                    val gemini = GeminiText(KeyVault(host.context), LONG_CLIENT)
                    val pkg = CodeRules.packageName(slug)
                    val code = CodeRules.extractKotlin(gemini.ask(CodeRules.creationPrompt(idea, pkg)))
                        ?: throw CodingException("Gemini didn't write usable code. Try describing the app again.")
                    CodeRules.problem(code, pkg)?.let { throw CodingException(it) }
                    Results.done("App \"$slug\": " + writeAndBuild(store, slug, CodeRules.label(name), code))
                }
            } catch (e: CodingException) {
                fail(e)
            } catch (e: TelegramException) {
                fail(e)
            }
        }
    }

    private object AppChange : PhoneTool {
        override val name = "app_change"

        override fun declaration() = Schema.function(
            name,
            "Changes an app Jarvis made, or fixes its failed build, then builds it again. Read the change back and wait for a yes first.",
            Schema.string("name", "The app's name.", required = true),
            Schema.string("request", "What to change. Leave empty to just fix the last build errors."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val store = CodingStore(host.context)
            notReady(store)?.let { return it }
            val slug = CodeRules.slug(args.text("name")) ?: return Results.failed("bad_name", "Ask which app.")
            val request = args.text("request").take(1500)
            return try {
                withContext(Dispatchers.IO) {
                    val api = store.api()
                    val current = api.file(CodeRules.sourcePath(slug))?.first
                        ?: throw CodingException("There is no app called $slug in the repository.")
                    val errors = api.runs(slug).firstOrNull()?.takeIf { it.conclusion == "failure" }
                        ?.let { CodeRules.buildErrors(api.failureLog(it.id)) }.orEmpty()
                    if (request.isEmpty() && errors.isEmpty()) throw CodingException("Ask what to change; the last build had no errors to fix.")
                    val pkg = CodeRules.packageName(slug)
                    val gemini = GeminiText(KeyVault(host.context), LONG_CLIENT)
                    val code = CodeRules.extractKotlin(gemini.ask(CodeRules.changePrompt(current, request.ifEmpty { "Fix the build errors." }, errors, pkg)))
                        ?: throw CodingException("Gemini didn't write usable code. Try again.")
                    CodeRules.problem(code, pkg)?.let { throw CodingException(it) }
                    api.put(CodeRules.sourcePath(slug), code, "Change $slug")
                    api.build(slug)
                    Results.done("Changed $slug" + (if (errors.isNotEmpty()) " (fixing ${errors.size} build error(s))" else "") + " and started the build. About 5 minutes.")
                }
            } catch (e: CodingException) {
                fail(e)
            } catch (e: TelegramException) {
                fail(e)
            }
        }
    }

    private object AppStatus : PhoneTool {
        override val name = "app_status"

        override fun declaration() = Schema.function(
            name,
            "How the latest build of an app stands, and where to get the APK.",
            Schema.string("name", "The app's name.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val store = CodingStore(host.context)
            notReady(store)?.let { return it }
            val slug = CodeRules.slug(args.text("name")) ?: return Results.failed("bad_name", "Ask which app.")
            return try {
                withContext(Dispatchers.IO) {
                    val api = store.api()
                    val run = api.runs(slug).firstOrNull() ?: return@withContext Results.done("No build of $slug has run yet.")
                    when {
                        run.status != "completed" -> Results.done("The build of $slug is still running. Ask again in a couple of minutes.")
                        run.conclusion == "success" ->
                            Results.done("The build worked. Open this page in the phone's browser, signed in to GitHub, and tap the APK to install: ${api.releasePage(slug) ?: run.url}")
                        else -> {
                            val errors = CodeRules.buildErrors(api.failureLog(run.id))
                            Results.done("The build failed. " + (if (errors.isEmpty()) "No compiler error was found." else "First error: ${errors.first().take(160)}.") + " Offer to fix it with app_change.")
                        }
                    }
                }
            } catch (e: CodingException) {
                fail(e)
            }
        }
    }

    private object AppList : PhoneTool {
        override val name = "app_list"

        override fun declaration() = Schema.function(name, "The apps Jarvis has made for the user.")

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val store = CodingStore(host.context)
            notReady(store)?.let { return it }
            return try {
                val apps = withContext(Dispatchers.IO) { store.api().folders("apps") }
                Results.done(if (apps.isEmpty()) "No apps yet." else "Apps: " + apps.joinToString())
            } catch (e: CodingException) {
                fail(e)
            }
        }
    }
}
