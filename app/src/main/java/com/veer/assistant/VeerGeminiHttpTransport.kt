package com.veer.assistant

import java.net.HttpURLConnection
import java.net.URL
import kotlin.random.Random

/** Concrete Gemini HTTP transport. API keys are sent only in the request header. */
internal class VeerGeminiHttpTransport(
    private val connectionFactory: (URL) -> HttpURLConnection = {
        it.openConnection() as HttpURLConnection
    },
    private val maxRetries: Int = MAX_RETRIES,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
    private val jitter: () -> Double = { Random.nextDouble(0.8, 1.2) }
) : VeerGeminiAgentTransport {
    init {
        require(maxRetries in 0..MAX_RETRIES) { "Gemini retry count is out of range." }
    }

    override fun generate(apiKey: String, turn: AgentTurn): String {
        require(apiKey.isNotBlank()) { "Gemini API key unavailable." }
        val body = VeerGeminiAgentRequest.build(turn).toString()
        val endpoint = URL(
            "https://generativelanguage.googleapis.com/v1beta/models/" +
                "${VeerGeminiAgentRequest.MODEL}:generateContent"
        )
        var attempt = 0
        while (true) {
            try {
                return generateOnce(endpoint, apiKey, body, turn)
            } catch (failure: AgentProviderException) {
                if (!failure.retryable || attempt >= maxRetries || turn.cancellationToken?.isCancelled == true) {
                    throw failure
                }
                waitBeforeRetry(attempt++, turn)
            }
        }
    }

    private fun generateOnce(endpoint: URL, apiKey: String, body: String, turn: AgentTurn): String {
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
            stream?.use { VeerBoundedHttpBody.readUtf8(it) }
            if (code !in 200..299) {
                throw AgentProviderException(
                    "Gemini request failed (HTTP $code).",
                    retryable = code == 408 || code == 429 || code == 500 ||
                        code == 502 || code == 503 || code == 504
                )
            }
            val response = connection.inputStream.use { VeerBoundedHttpBody.readUtf8(it) }
            if (response.isBlank()) {
                throw IllegalStateException("Gemini returned an empty response.")
            }
            return response
        } catch (failure: AgentProviderException) {
            throw failure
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

    private fun waitBeforeRetry(retryIndex: Int, turn: AgentTurn) {
        val baseDelay = 500L * (1L shl retryIndex)
        val factor = jitter().coerceIn(0.8, 1.2)
        val delay = (baseDelay * factor).toLong().coerceIn(1L, 5_000L)
        try {
            if (turn.cancellationToken?.isCancelled == true) {
                throw AgentProviderException("Gemini request cancelled.", retryable = false)
            }
            sleep(delay)
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw AgentProviderException("Gemini retry interrupted.", retryable = false)
        }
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

    private companion object {
        const val MAX_RETRIES = 3
    }
}
