package app.shilex.android.pc

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import app.shilex.android.data.KeyVault
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed interface PcReply {
    data class Text(val text: String) : PcReply
    class File(val name: String, val bytes: ByteArray) : PcReply
}

/** Pure helpers for the phone-to-PC link. */
object PcRules {
    /** The link address cleaned up, or null: it must be an https address without a password in it. */
    fun cleanUrl(raw: String): String? {
        val url = raw.trim().trimEnd('/')
        val rest = url.removePrefix("https://")
        if (rest == url || rest.isBlank() || rest.any { it.isWhitespace() || it == '@' } || rest.startsWith("/")) return null
        return url
    }

    fun parseReplies(json: String): List<PcReply> = runCatching {
        val arr = JSONObject(json).getJSONArray("replies")
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            when (o.optString("type")) {
                "text" -> PcReply.Text(o.optString("text"))
                "file" -> PcReply.File(
                    o.optString("name").replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifEmpty { "file" },
                    java.util.Base64.getDecoder().decode(o.optString("b64")),
                )
                else -> null
            }
        }
    }.getOrDefault(emptyList())

    fun friendlyError(code: Int): String = when (code) {
        401 -> "PC link token galat hai."
        409 -> "PC agent me Telegram pairing abhi baaki hai."
        else -> "PC ne error diya ($code)."
    }
}

/** Sends a command to the VEER PC agent over the user's own Tailscale link. */
object PcLink {
    private val client = OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build()

    class Failed(message: String) : IOException(message)

    fun configured(vault: KeyVault) = credsOrNull(vault) != null

    /** Reads and validates both secrets before any network request; never exposes the token in errors. */
    private fun creds(vault: KeyVault): Pair<String, String> =
        credsOrNull(vault) ?: throw Failed("Settings → My PC me valid HTTPS address aur token set karein.")

    private fun credsOrNull(vault: KeyVault): Pair<String, String>? {
        val url = vault.read(KeyVault.PC_URL)?.let(PcRules::cleanUrl) ?: return null
        val token = vault.read(KeyVault.PC_TOKEN)?.trim()
            ?.takeIf { it.length in 16..512 && it.none(Char::isWhitespace) } ?: return null
        return url to token
    }

    fun ping(vault: KeyVault): Boolean {
        val (url, token) = creds(vault)
        client.newCall(Request.Builder().url("$url/ping").header("Authorization", "Bearer $token").build()).execute().use { return it.isSuccessful }
    }

    fun send(vault: KeyVault, text: String): List<PcReply> {
        val (url, token) = creds(vault)
        val body = JSONObject().put("text", text).toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url("$url/command").header("Authorization", "Bearer $token").post(body).build()
        try {
            client.newCall(request).execute().use { r ->
                if (!r.isSuccessful) throw Failed(PcRules.friendlyError(r.code))
                return PcRules.parseReplies(r.body?.string().orEmpty())
            }
        } catch (e: IOException) {
            if (e is Failed) throw e
            throw Failed("PC tak nahi pahunch paya. PC on hai? Dono me Tailscale chalu hai? PC agent chal raha hai?")
        }
    }

    /** Saves a file the PC sent into Pictures/VEER (images) or Downloads (everything else). Returns where. */
    fun save(context: Context, file: PcReply.File): String {
        val isImage = file.name.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg")
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "pc-" + System.currentTimeMillis() + "-" + file.name)
            if (isImage) {
                put(MediaStore.MediaColumns.MIME_TYPE, "image/" + if (file.name.endsWith("png", true)) "png" else "jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/VEER")
            } else {
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/VEER")
            }
        }
        val collection = if (isImage) MediaStore.Images.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val uri = context.contentResolver.insert(collection, values) ?: throw Failed("File save nahi ho paayi.")
        context.contentResolver.openOutputStream(uri)?.use { it.write(file.bytes) }
        return if (isImage) "Gallery (Pictures/VEER)" else "Downloads/VEER"
    }
}
