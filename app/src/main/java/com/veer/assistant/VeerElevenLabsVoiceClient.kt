package com.veer.assistant

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import org.json.JSONObject

/** Authenticated Android client for VEER's server-side ElevenLabs proxy. */
internal class VeerElevenLabsVoiceClient(
    baseUrl: String,
    token: String,
    private val connectionFactory: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }
) {
    private val endpoint = normalizeBaseUrl(baseUrl)
    private val bearerToken = validateToken(token)

    fun synthesize(text: String): ByteArray {
        val spokenText = text.trim()
        require(spokenText.isNotEmpty() && spokenText.length <= MAX_TEXT_LENGTH) {
            "Voice text must contain 1–5,000 characters."
        }
        val connection = connectionFactory(URL("$endpoint/api/voice/tts"))
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $bearerToken")
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Accept", "audio/mpeg, application/json")
            connection.outputStream.use {
                it.write(JSONObject().put("text", spokenText).toString().toByteArray(Charsets.UTF_8))
            }
            val status = connection.responseCode
            if (status !in 200..299) {
                val error = connection.errorStream?.use { readBounded(it, MAX_ERROR_BYTES) }
                val message = try { JSONObject(String(error ?: ByteArray(0), Charsets.UTF_8)).optString("error") }
                    catch (_: Exception) { "" }
                throw IOException(message.ifBlank {
                    when (status) {
                        401 -> "VEER voice authentication failed."
                        429 -> "ElevenLabs voice quota or rate limit reached."
                        503 -> "ElevenLabs voice is not configured on the VEER server."
                        else -> "VEER voice service returned HTTP $status."
                    }
                })
            }
            val type = connection.contentType.orEmpty().lowercase()
            if (!type.startsWith("audio/mpeg")) throw IOException("VEER voice service did not return MP3 audio.")
            val audio = connection.inputStream.use { readBounded(it, MAX_AUDIO_BYTES) }
            if (audio.isEmpty()) throw IOException("VEER voice service returned empty audio.")
            return audio
        } finally {
            connection.disconnect()
        }
    }

    private fun readBounded(input: java.io.InputStream, limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > limit) throw IOException("VEER voice response exceeded the size limit.")
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 50_000
        private const val MAX_TEXT_LENGTH = 5_000
        private const val MAX_AUDIO_BYTES = 10 * 1024 * 1024
        private const val MAX_ERROR_BYTES = 8 * 1024

        fun normalizeBaseUrl(raw: String): String {
            val value = raw.trim().trimEnd('/')
            val uri = try { URI(value) } catch (_: Exception) {
                throw IllegalArgumentException("Enter a valid VEER HTTPS server address.")
            }
            require(uri.scheme?.equals("https", true) == true && !uri.host.isNullOrBlank() && uri.rawUserInfo == null) {
                "VEER voice connection must use HTTPS without embedded credentials."
            }
            require(uri.rawQuery == null && uri.rawFragment == null &&
                (uri.rawPath.isNullOrEmpty() || uri.rawPath == "/")) {
                "Enter the VEER server host only, without a path, query or fragment."
            }
            return "https://" + uri.rawAuthority
        }

        fun validateToken(raw: String): String {
            val value = raw.trim()
            require(value.length >= 32 && value.none { it.isWhitespace() || it.isISOControl() }) {
                "The VEER cloud bearer token must be at least 32 characters with no spaces."
            }
            return value
        }
    }
}
