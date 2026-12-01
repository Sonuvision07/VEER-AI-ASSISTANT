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
            connection.connectTimeout = 10_000
            connection.readTimeout = 45_000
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
                    "Gemini request failed (HTTP $code). " + explainStatus(code),
                    retryable = code == 408 || code == 429 || code in 500..599
                )
            }
            if (response.isBlank()) {
                throw IllegalStateException("Gemini returned an empty response.")
            }
            return response
        } catch (failure: java.io.IOException) {
            throw AgentProviderException(
                "Gemini network request failed. " + describe(failure),
                retryable = true
            )
        } finally {
            cancellationRegistration?.close()
            connection.disconnect()
        }
    }

    /** Fixed advice per status code; the provider's error body is never shown. */
    private fun explainStatus(code: Int): String = when (code) {
        400 -> "Request reject hui: Settings mein Gemini API key dobara check karke SAVE karein."
        401, 403 -> "API key ko access nahi hai: Google AI Studio se nayi key banakar SAVE karein."
        404 -> "AI model nahi mila: app update chahiye."
        429 -> "Free limit khatam ya bahut zyada requests: thodi der baad try karein."
        in 500..599 -> "Google server abhi busy hai: thodi der baad try karein."
        else -> "Dobara try karein."
    }

    /** Names the failure type without exposing the request, response or API key. */
    private fun describe(failure: java.io.IOException): String {
        val hint = when (failure) {
            is java.net.UnknownHostException ->
                "Server ka address nahi mila: internet, Private DNS ya VPN check karein."
            is java.net.SocketTimeoutException ->
                "Time out ho gaya: network slow hai ya jawab der se aaya."
            is javax.net.ssl.SSLException ->
                "Secure connection fail hua: phone ki date/time, VPN ya ad blocker check karein."
            is java.net.ConnectException ->
                "Server se connection nahi bana: dusra network try karein."
            else -> "Connection beech mein toot gaya."
        }
        return "$hint [${failure.javaClass.simpleName}]"
    }
}
