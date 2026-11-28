package com.veer.assistant

import java.net.HttpURLConnection
import java.net.URL

/** Concrete Gemini HTTP transport. API keys are sent only in the request header. */
internal class VeerGeminiHttpTransport(
    private val connectionFactory: (URL) -> HttpURLConnection = {
        it.openConnection() as HttpURLConnection
    }
) : VeerGeminiAgentTransport {
    override fun generate(apiKey: String, turn: AgentTurn): String {
        require(apiKey.isNotBlank()) { "Gemini API key unavailable." }
        val body = VeerGeminiAgentRequest.build(turn).toString()
        val endpoint = URL(
            "https://generativelanguage.googleapis.com/v1beta/models/" +
                "${VeerGeminiAgentRequest.MODEL}:generateContent"
        )
        val connection = connectionFactory(endpoint)
        val cancellationRegistration = turn.cancellationToken?.onCancel { connection.disconnect() }
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 7_000
            connection.readTimeout = 15_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            connection.setRequestProperty("x-goog-api-key", apiKey)
            connection.outputStream.use { output ->
                output.write(body.toByteArray(Charsets.UTF_8))
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.use { VeerBoundedHttpBody.readUtf8(it) } ?: ""
            if (code !in 200..299) {
                throw AgentProviderException(
                    "Gemini request failed (HTTP $code).",
                    retryable = code == 408 || code in 500..599
                )
            }
            if (response.isBlank()) {
                throw IllegalStateException("Gemini returned an empty response.")
            }
            return response
        } catch (failure: java.io.IOException) {
            throw AgentProviderException("Gemini network request failed.", retryable = true)
        } finally {
            cancellationRegistration?.close()
            connection.disconnect()
        }
    }
    override fun generateStreaming(apiKey: String, turn: AgentTurn, onTextDelta: (String) -> Unit): String {
        require(apiKey.isNotBlank()) { "Gemini API key unavailable." }
        val body = VeerGeminiAgentRequest.build(turn).toString()
        val endpoint = URL(
            "https://generativelanguage.googleapis.com/v1beta/models/" +
                "${VeerGeminiAgentRequest.MODEL}:streamGenerateContent?alt=sse"
        )
        val connection = connectionFactory(endpoint)
        val cancellationRegistration = turn.cancellationToken?.onCancel { connection.disconnect() }
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 7_000
            connection.readTimeout = 15_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            connection.setRequestProperty("Accept", "text/event-stream")
            connection.setRequestProperty("x-goog-api-key", apiKey)
            connection.outputStream.use { output -> output.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            if (code !in 200..299) {
                throw AgentProviderException(
                    "Gemini streaming request failed (HTTP $code).",
                    retryable = code == 408 || code in 500..599
                )
            }
            if (!connection.contentType.orEmpty().contains("text/event-stream", ignoreCase = true)) {
                throw AgentProviderException("Gemini did not return a streaming response.", retryable = true)
            }
            val parts = org.json.JSONArray()
            val visibleText = StringBuilder()
            var sawCandidate = false
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                VeerSseEventDecoder.read(reader) { event ->
                    if (turn.cancellationToken?.isCancelled() == true) throw java.io.IOException("Request cancelled.")
                    val payload = event.data.trim()
                    if (payload.isEmpty() || payload == "[DONE]") return@read
                    val root = org.json.JSONObject(payload)
                    val candidates = root.optJSONArray("candidates") ?: return@read
                    val candidate = candidates.optJSONObject(0) ?: return@read
                    val content = candidate.optJSONObject("content") ?: return@read
                    val chunkParts = content.optJSONArray("parts") ?: return@read
                    sawCandidate = true
                    for (index in 0 until chunkParts.length()) {
                        val part = chunkParts.optJSONObject(index) ?: continue
                        val textDelta = part.optString("text").takeIf { part.has("text") && !part.isNull("text") }
                        if (!textDelta.isNullOrEmpty()) {
                            if (visibleText.length + textDelta.length > 128 * 1024) {
                                throw java.io.IOException("Gemini stream response exceeded VEER's limit.")
                            }
                            visibleText.append(textDelta)
                            onTextDelta(textDelta)
                        }
                        // Keep structured parts (including functionCall) for the existing
                        // allowlist/approval parser; never expose them as chat text.
                        parts.put(part)
                    }
                }
            }
            if (!sawCandidate || parts.length() == 0) {
                throw IllegalStateException("Gemini returned an empty streaming response.")
            }
            val content = org.json.JSONObject().put("role", "model").put("parts", parts)
            val candidate = org.json.JSONObject().put("content", content).put("finishReason", "STOP")
            return org.json.JSONObject().put("candidates", org.json.JSONArray().put(candidate)).toString()
        } catch (failure: java.io.IOException) {
            throw AgentProviderException("Gemini streaming network request failed.", retryable = true)
        } finally {
            cancellationRegistration?.close()
            connection.disconnect()
        }
    }

}
