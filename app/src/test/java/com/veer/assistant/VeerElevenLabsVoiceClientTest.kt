package com.veer.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VeerElevenLabsVoiceClientTest {
    @Test
    fun acceptsOnlyHttpsServerOrigins() {
        assertEquals(
            "https://veer-ai-assistant-1.onrender.com",
            VeerElevenLabsVoiceClient.normalizeBaseUrl(" https://veer-ai-assistant-1.onrender.com/ ")
        )
        assertThrows(IllegalArgumentException::class.java) {
            VeerElevenLabsVoiceClient.normalizeBaseUrl("http://example.com")
        }
        assertThrows(IllegalArgumentException::class.java) {
            VeerElevenLabsVoiceClient.normalizeBaseUrl("https://user:pass@example.com")
        }
        assertThrows(IllegalArgumentException::class.java) {
            VeerElevenLabsVoiceClient.normalizeBaseUrl("https://example.com/api")
        }
        assertThrows(IllegalArgumentException::class.java) {
            VeerElevenLabsVoiceClient.normalizeBaseUrl("https://example.com?token=secret")
        }
    }

    @Test
    fun validatesBearerTokenWithoutExposingIt() {
        val token = "v".repeat(40)
        assertEquals(token, VeerElevenLabsVoiceClient.validateToken(" $token "))
        assertThrows(IllegalArgumentException::class.java) {
            VeerElevenLabsVoiceClient.validateToken("short")
        }
        assertThrows(IllegalArgumentException::class.java) {
            VeerElevenLabsVoiceClient.validateToken("v".repeat(20) + " " + "w".repeat(20))
        }
    }
}
