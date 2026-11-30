package com.veer.assistant

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Plain-text client for the private VEER OpenJarvis bridge. No device tools are exposed. */
internal class VeerOpenJarvisClient(
    private val endpointProvider: () -> String?,
    private val tokenProvider: () -> String?,
    private val connectionFactory: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }
) {
    fun isConfigured(): Boolean = try {
        val endpoint = endpointProvider()?.trim().orEmpty()
        val token = tokenProvider()?.trim().orEmpty()
        endpoint.startsWith("https://") && endpoint.removeSuffix("/").endsWith("/run") && token.length >= 32
    } catch (_: Exception) { false }

    fun ask(prompt: String, cancellationToken: AgentCancellationToken? = null): String {
        val endpoint = endpointProvider()?.trim()?.takeIf { it.startsWith("https://") && it.removeSuffix("/").endsWith("/run") }
            ?: throw IllegalStateException("OpenJarvis bridge URL is not configured (HTTPS /run endpoint required).")
        val token = tokenProvider()?.trim()?.takeIf { it.length >= 32 }
            ?: throw IllegalStateException("OpenJarvis bridge token is not configured.")
        require(prompt.isNotBlank() && prompt.length <= 8000) { "Prompt is empty or too long." }
        val connection = connectionFactory(URL(endpoint))
        val cancellation = cancellationToken?.onCancel { connection.disconnect() }
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 8_000
            connection.readTimeout = 60_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.outputStream.use { it.write(JSONObject().put("prompt", prompt).toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.use { VeerBoundedHttpBody.readUtf8(it) }.orEmpty()
            if (code !in 200..299) throw AgentProviderException(
                when (code) { 401 -> "OpenJarvis bridge authentication failed."; 429 -> "OpenJarvis bridge rate limit reached."; in 500..599 -> "OpenJarvis bridge is temporarily unavailable."; else -> "OpenJarvis bridge rejected the request (HTTP $code)." },
                retryable = code == 408 || code == 429 || code in 500..599
            )
            val answer = JSONObject(raw).optString("result").trim()
            if (answer.isBlank()) throw IOException("OpenJarvis bridge returned an empty response.")
            return answer
        } catch (error: AgentProviderException) { throw error }
        catch (_: IOException) { throw AgentProviderException("OpenJarvis bridge network request failed.", retryable = true) }
        finally { cancellation?.close(); connection.disconnect() }
    }
}
