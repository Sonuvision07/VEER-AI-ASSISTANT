package app.shilex.android.coding

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit

class CodingException(message: String) : Exception(message)

data class RunInfo(val id: Long, val title: String, val status: String, val conclusion: String, val url: String)

/** The few GitHub calls Jarvis needs, with the user's own restricted token, on one repo. */
class GitHubApi(private val token: String, private val repo: String, private val client: OkHttpClient = CLIENT) {
    private fun request(path: String) = Request.Builder().url("https://api.github.com/repos/$repo$path")
        .header("Authorization", "Bearer $token").header("Accept", "application/vnd.github+json").header("X-GitHub-Api-Version", "2022-11-28")

    private fun <T> call(req: Request.Builder, okCodes: Set<Int> = setOf(200, 201, 204), handle: (Int, String) -> T): T = try {
        client.newCall(req.build()).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (r.code !in okCodes) {
                throw CodingException(
                    when (r.code) {
                        401 -> "GitHub refused the token. It may have expired."
                        403, 404 -> "GitHub says no access to $repo. Check the token's repository and permissions."
                        422 -> "GitHub rejected that (maybe the file changed). Try again."
                        else -> "GitHub answered ${r.code}"
                    },
                )
            }
            handle(r.code, body)
        }
    } catch (e: IOException) {
        throw CodingException("No connection to GitHub")
    }

    private fun json(body: String): JSONObject = try { JSONObject(body) } catch (_: JSONException) { JSONObject() }

    fun defaultBranch(): String = call(request("")) { _, b -> json(b).optString("default_branch", "main") }

    /** The file's text and sha, or null when it doesn't exist. */
    fun file(path: String): Pair<String, String>? = call(request("/contents/$path"), setOf(200, 404)) { code, b ->
        if (code == 404) null else json(b).let { o ->
            String(Base64.getMimeDecoder().decode(o.optString("content")), Charsets.UTF_8) to o.optString("sha")
        }
    }

    fun put(path: String, text: String, message: String) {
        val sha = file(path)?.second
        val body = JSONObject().put("message", message).put("content", Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8)))
            .also { if (sha != null) it.put("sha", sha) }
        call(request("/contents/$path").put(body.toString().toRequestBody(JSON))) { _, _ -> Unit }
    }

    fun folders(path: String): List<String> = call(request("/contents/$path"), setOf(200, 404)) { code, b ->
        if (code == 404) emptyList() else {
            val a = try { JSONArray(b) } catch (_: JSONException) { JSONArray() }
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("type") == "dir" }.map { it.optString("name") }
        }
    }

    fun build(project: String) {
        val body = JSONObject().put("ref", defaultBranch()).put("inputs", JSONObject().put("project", project))
        call(request("/actions/workflows/build-app.yml/dispatches").post(body.toString().toRequestBody(JSON))) { _, _ -> Unit }
    }

    fun runs(project: String): List<RunInfo> = call(request("/actions/runs?event=workflow_dispatch&per_page=15")) { _, b ->
        val a = json(b).optJSONArray("workflow_runs") ?: JSONArray()
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            .map { RunInfo(it.optLong("id"), it.optString("display_title"), it.optString("status"), it.optString("conclusion"), it.optString("html_url")) }
            .filter { it.title.endsWith(" $project") }
    }

    /** The log text of the first failed job of a run. */
    fun failureLog(runId: Long): String {
        val jobs = call(request("/actions/runs/$runId/jobs")) { _, b -> json(b).optJSONArray("jobs") ?: JSONArray() }
        val failed = (0 until jobs.length()).mapNotNull { jobs.optJSONObject(it) }.firstOrNull { it.optString("conclusion") == "failure" } ?: return ""
        return call(request("/actions/jobs/${failed.optLong("id")}/logs")) { _, b -> b.takeLast(200_000) }
    }

    /** The release page of the newest build of [project], or null. */
    fun releasePage(project: String): String? = call(request("/releases?per_page=20")) { _, b ->
        val a = try { JSONArray(b) } catch (_: JSONException) { JSONArray() }
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.firstOrNull { it.optString("tag_name").startsWith("$project-v") }?.optString("html_url")
    }

    companion object {
        private val JSON = "application/json".toMediaType()
        val CLIENT: OkHttpClient = OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build()
    }
}
