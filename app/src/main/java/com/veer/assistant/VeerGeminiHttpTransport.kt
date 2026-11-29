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
        var failureCode = 0
        for (model in VeerModels.geminiChain) {
            val (code, response) = post(apiKey, turn, model)
            if (code in 200..299) {
                if (response.isBlank()) {
                    throw IllegalStateException("Gemini returned an empty response.")
                }
                return response
            }
            failureCode = code
            if (code !in VeerModels.geminiFallbackCodes) break
        }
        throw AgentProviderException(
            VeerProviderErrors.describe("Gemini", failureCode),
            retryable = failureCode == 408 || failureCode == 429 || failureCode in 500..599
        )
    }

    private fun post(apiKey: String, turn: AgentTurn, model: String): Pair<Int, String> {
        val body = VeerGeminiAgentRequest.build(turn, model).toString()
        val endpoint = URL(
            "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        )
        val connection = connectionFactory(endpoint)
        val cancellationRegistration = turn.cancellationToken?.onCancel { connection.disconnect() }
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 25_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            connection.setRequestProperty("x-goog-api-key", apiKey)
            connection.outputStream.use { output ->
                output.write(body.toByteArray(Charsets.UTF_8))
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.use { VeerBoundedHttpBody.readUtf8(it) } ?: ""
            return code to response
        } catch (failure: java.io.IOException) {
            throw AgentProviderException("Gemini network request failed.", retryable = true)
        } finally {
            cancellationRegistration?.close()
            connection.disconnect()
        }
    }
}
