package app.shilex.android.brain

import app.shilex.android.data.KeyVault
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** A second AI provider (Groq, OpenRouter or OpenAI, with the user's own key) used when Gemini fails. */
object BackupAi {
    private val client = OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build()

    fun configured(vault: KeyVault): Boolean =
        vault.read(KeyVault.BACKUP_KEY) != null && BrainRules.preset(vault.read(KeyVault.BACKUP_PRESET)) != null

    /** Null when not set up or when it fails too. */
    fun ask(vault: KeyVault, prompt: String): String? {
        val key = vault.read(KeyVault.BACKUP_KEY) ?: return null
        val preset = BrainRules.preset(vault.read(KeyVault.BACKUP_PRESET)) ?: return null
        return runCatching {
            val request = Request.Builder().url("${preset.base}/chat/completions")
                .header("Authorization", "Bearer $key")
                .post(BrainRules.chatBody(preset.model, prompt).toRequestBody("application/json".toMediaType())).build()
            client.newCall(request).execute().use { r ->
                if (r.isSuccessful) BrainRules.chatText(r.body?.string().orEmpty()) else null
            }
        }.getOrNull()
    }
}
