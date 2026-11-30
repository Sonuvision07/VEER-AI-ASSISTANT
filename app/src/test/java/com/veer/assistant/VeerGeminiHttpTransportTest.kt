package com.veer.assistant

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VeerGeminiHttpTransportTest {
    @Test fun postsBoundedRequestWithApiKeyHeaderAndReturnsResponse() {
        val connection = FakeConnection(
            URL("https://generativelanguage.googleapis.com/test"),
            200,
            """{"candidates":[{"content":{"parts":[{"text":"Namaste"}]}}]}"""
        )
        val transport = VeerGeminiHttpTransport { connection }

        val response = transport.generate("private-key", AgentTurn("Hello", emptyList(), emptyList()))

        assertTrue(response.contains("Namaste"))
        assertEquals("POST", connection.requestMethod)
        assertEquals("application/json; charset=UTF-8", connection.getRequestProperty("Content-Type"))
        assertEquals("private-key", connection.getRequestProperty("x-goog-api-key"))
        assertTrue(connection.sentBody.toString(Charsets.UTF_8.name()).contains("Hello"))
        assertTrue(connection.disconnected)
    }

    @Test fun cancelledTaskDisconnectsProviderConnectionImmediately() {
        val connection = DisconnectAwareConnection(URL("https://generativelanguage.googleapis.com/test"))
        val token = AgentCancellationToken()
        token.cancel()

        try {
            VeerGeminiHttpTransport { connection }.generate(
                "key",
                AgentTurn("Hello", emptyList(), emptyList(), cancellationToken = token)
            )
            throw AssertionError("Expected disconnected request to fail")
        } catch (_: AgentProviderException) {
            // Expected: the cancellation callback disconnects before request I/O.
        }

        assertTrue(connection.disconnected)
        assertTrue(connection.outputRequested)
    }

    private class DisconnectAwareConnection(url: URL) : HttpURLConnection(url) {
        var disconnected = false
        var outputRequested = false
        override fun connect() { connected = true }
        override fun disconnect() { disconnected = true }
        override fun usingProxy(): Boolean = false
        override fun getOutputStream(): OutputStream {
            outputRequested = true
            if (disconnected) throw java.io.IOException("cancelled")
            return ByteArrayOutputStream()
        }
        override fun getResponseCode(): Int = 200
    }

    @Test fun rejectsHttpFailureWithoutReturningProviderErrorBody() {
        val connection = FakeConnection(
            URL("https://generativelanguage.googleapis.com/test"),
            403,
            """{"error":{"message":"private provider detail"}}"""
        )
        try {
            VeerGeminiHttpTransport { connection }.generate("key", AgentTurn("Hello", emptyList(), emptyList()))
            throw AssertionError("Expected HTTP error")
        } catch (error: IllegalStateException) {
            assertTrue(error.message.orEmpty().contains("403"))
            assertFalse(error.message.orEmpty().contains("private provider detail"))
            assertFalse((error as? AgentProviderException)?.retryable ?: true)
        }
        assertTrue(connection.disconnected)
    }

    @Test fun reportsSafeActionableHintsForCommonGeminiHttpFailures() {
        val cases = listOf(
            401 to "API key invalid/expired",
            403 to "permission",
            404 to "model/API endpoint",
            429 to "Quota/rate limit"
        )
        cases.forEach { (status, expectedHint) ->
            val connection = FakeConnection(
                URL("https://generativelanguage.googleapis.com/test"), status,
                "{\\"error\\":{\\"message\\":\\"private provider detail\\"}}"
            )
            try {
                VeerGeminiHttpTransport { connection }.generate("key", AgentTurn("Hello", emptyList(), emptyList()))
                throw AssertionError("Expected HTTP error $status")
            } catch (error: AgentProviderException) {
                assertTrue(error.message.orEmpty().contains(expectedHint, ignoreCase = true))
                assertFalse(error.message.orEmpty().contains("private provider detail"))
                assertTrue(error.message.orEmpty().contains("HTTP $status"))
            }
        }
    }

    @Test fun marksRateLimitAndServerErrorsAsRetryableButAuthAsPermanent() {
        val rateLimited = FakeConnection(
            URL("https://generativelanguage.googleapis.com/test"), 429, "{}"
        )
        try {
            VeerGeminiHttpTransport { rateLimited }.generate("key", AgentTurn("Hello", emptyList(), emptyList()))
            throw AssertionError("Expected rate limit")
        } catch (error: AgentProviderException) {
            assertTrue(error.retryable)
        }

        val serverError = FakeConnection(
            URL("https://generativelanguage.googleapis.com/test"), 503, "{}"
        )
        try {
            VeerGeminiHttpTransport { serverError }.generate("key", AgentTurn("Hello", emptyList(), emptyList()))
            throw AssertionError("Expected server error")
        } catch (error: AgentProviderException) {
            assertTrue(error.retryable)
        }

        val unauthorized = FakeConnection(
            URL("https://generativelanguage.googleapis.com/test"), 401, "{}"
        )
        try {
            VeerGeminiHttpTransport { unauthorized }.generate("key", AgentTurn("Hello", emptyList(), emptyList()))
            throw AssertionError("Expected auth error")
        } catch (error: AgentProviderException) {
            assertFalse(error.retryable)
        }
    }

    @Test fun retries503WithBoundedExponentialBackoffAndSucceeds() {
        var calls = 0
        val delays = mutableListOf<Long>()
        val transport = VeerGeminiHttpTransport(
            connectionFactory = { url ->
                calls++
                if (calls < 3) FakeConnection(url, 503, "{}")
                else FakeConnection(
                    url, 200,
                    """{"candidates":[{"content":{"parts":[{"text":"Recovered"}]}}]}"""
                )
            },
            sleep = { delays.add(it) },
            jitter = { 0.8 }
        )

        val response = transport.generate("key", AgentTurn("Hello", emptyList(), emptyList()))

        assertTrue(response.contains("Recovered"))
        assertEquals(3, calls)
        assertEquals(listOf(400L, 800L), delays)
    }

    @Test fun stopsAfterThreeRetriesWhen503Persists() {
        var calls = 0
        val delays = mutableListOf<Long>()
        val transport = VeerGeminiHttpTransport(
            connectionFactory = { url ->
                calls++
                FakeConnection(url, 503, "{}")
            },
            sleep = { delays.add(it) },
            jitter = { 1.0 }
        )

        try {
            transport.generate("key", AgentTurn("Hello", emptyList(), emptyList()))
            throw AssertionError("Expected exhausted retries")
        } catch (error: AgentProviderException) {
            assertTrue(error.message.orEmpty().contains("503"))
            assertTrue(error.retryable)
        }

        assertEquals(4, calls)
        assertEquals(listOf(500L, 1_000L, 2_000L), delays)
    }

    @Test fun networkFailureNamesCauseWithoutExposingExceptionDetail() {
        try {
            VeerGeminiHttpTransport {
                object : HttpURLConnection(it) {
                    override fun connect() {}
                    override fun disconnect() {}
                    override fun usingProxy(): Boolean = false
                    override fun getOutputStream(): OutputStream =
                        throw java.net.UnknownHostException("private detail")
                }
            }.generate("key", AgentTurn("Hello", emptyList(), emptyList()))
            throw AssertionError("Expected network failure")
        } catch (error: AgentProviderException) {
            assertTrue(error.retryable)
            assertTrue(error.message.orEmpty().contains("UnknownHostException"))
            assertFalse(error.message.orEmpty().contains("private detail"))
        }
    }

    @Test fun rejectsBlankApiKeyBeforeOpeningConnection() {
        var opened = false
        try {
            VeerGeminiHttpTransport {
                opened = true
                FakeConnection(it, 200, "{}")
            }.generate(" ", AgentTurn("Hello", emptyList(), emptyList()))
            throw AssertionError("Expected blank key to be rejected")
        } catch (_: IllegalArgumentException) {
        }
        assertFalse(opened)
    }

    private class FakeConnection(
        url: URL,
        private val status: Int,
        private val response: String
    ) : HttpURLConnection(url) {
        val sentBody = ByteArrayOutputStream()
        var disconnected = false
        override fun connect() { connected = true }
        override fun disconnect() { disconnected = true }
        override fun usingProxy(): Boolean = false
        override fun getOutputStream(): OutputStream = sentBody
        override fun getResponseCode(): Int = status
        override fun getInputStream(): InputStream {
            if (status !in 200..299) throw java.io.IOException("HTTP error")
            return ByteArrayInputStream(response.toByteArray(Charsets.UTF_8))
        }
        override fun getErrorStream(): InputStream? =
            if (status !in 200..299) ByteArrayInputStream(response.toByteArray(Charsets.UTF_8)) else null
    }
}
