package app.shilex.android.task

import android.content.Context
import androidx.annotation.WorkerThread
import app.shilex.android.BuildConfig
import app.shilex.android.data.KeyVault
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed interface CloudTaskFetchResult {
    data class Success(val task: CloudTaskPresentation) : CloudTaskFetchResult
    data object NotConfigured : CloudTaskFetchResult
    data object Unauthorized : CloudTaskFetchResult
    data object NotFound : CloudTaskFetchResult
    data object Unavailable : CloudTaskFetchResult
    data object InvalidResponse : CloudTaskFetchResult
}

/**
 * Read-only Android client for the authenticated cloud task status endpoint.
 *
 * The API token is stored only in KeyVault (Android Keystore-backed AES-GCM).
 * Configure the server origin with Gradle property VEER_CLOUD_API_BASE_URL.
 * Calls are synchronous and MUST be made off the main thread.
 */
class CloudTaskClient(context: Context) {
    private val vault = KeyVault(context.applicationContext)
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    /** Called only by an explicit credential/pairing flow; never persist in plain preferences. */
    fun saveToken(token: String): Boolean {
        if (!TOKEN.matches(token)) return false
        vault.write(KeyVault.CLOUD_API_TOKEN, token)
        return true
    }

    fun clearToken() = vault.remove(KeyVault.CLOUD_API_TOKEN)

    @WorkerThread
    fun fetchStatus(taskId: String): CloudTaskFetchResult {
        if (!TASK_ID.matches(taskId)) return CloudTaskFetchResult.InvalidResponse
        val base = BuildConfig.CLOUD_API_BASE_URL.toHttpUrlOrNull()
            ?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }
            ?: return CloudTaskFetchResult.NotConfigured
        val token = vault.read(KeyVault.CLOUD_API_TOKEN)
            ?.takeIf { TOKEN.matches(it) }
            ?: return CloudTaskFetchResult.NotConfigured
        val url = base.newBuilder()
            .addPathSegments("api/cloud-task-status")
            .addQueryParameter("taskId", taskId)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .get()
            .build()
        return try {
            http.newCall(request).execute().use { response ->
                when (response.code) {
                    200 -> parse(response.body?.string())
                    401 -> CloudTaskFetchResult.Unauthorized
                    404 -> CloudTaskFetchResult.NotFound
                    in 500..599 -> CloudTaskFetchResult.Unavailable
                    else -> CloudTaskFetchResult.InvalidResponse
                }
            }
        } catch (_: IOException) {
            CloudTaskFetchResult.Unavailable
        } catch (_: RuntimeException) {
            CloudTaskFetchResult.InvalidResponse
        }
    }

    private fun parse(body: String?): CloudTaskFetchResult {
        if (body.isNullOrBlank()) return CloudTaskFetchResult.InvalidResponse
        return runCatching {
            val task = JSONObject(body).getJSONObject("task")
            val progress = task.getJSONObject("progress")
            val percent = if (progress.isNull("percent")) null else progress.getInt("percent")
            val snapshot = CloudTaskStatusSnapshot(
                taskId = task.getString("task_id"),
                operation = task.getString("operation"),
                state = task.getString("state"),
                progressPercent = percent,
                progressLabel = progress.getString("label"),
                terminal = progress.getBoolean("terminal"),
            )
            snapshot.presentation()?.let { CloudTaskFetchResult.Success(it) }
                ?: CloudTaskFetchResult.InvalidResponse
        }.getOrElse { CloudTaskFetchResult.InvalidResponse }
    }

    private companion object {
        val TASK_ID = Regex("^[A-Za-z0-9_-]{16,64}$")
        // Matches the backend's visible-ASCII Bearer token contract and minimum secret length.
        val TOKEN = Regex("^[\\x21-\\x7E]{32,4096}$")
    }
}
