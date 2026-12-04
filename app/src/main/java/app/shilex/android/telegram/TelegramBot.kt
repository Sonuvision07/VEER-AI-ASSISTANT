package app.shilex.android.telegram

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class TelegramException(message: String) : Exception(message)

/** The Telegram Bot API, called straight from this phone with the user's own bot token. */
class TelegramBot(private val token: String, private val client: OkHttpClient = CLIENT) {
    private fun url(method: String) = "https://api.telegram.org/bot$token/$method"

    private fun run(request: Request): JSONObject = try {
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            val json = try { JSONObject(body) } catch (_: JSONException) { throw TelegramException("Telegram answered ${response.code}") }
            if (!json.optBoolean("ok")) throw TelegramException(json.optString("description", "Telegram refused (${response.code})"))
            json
        }
    } catch (e: IOException) {
        throw TelegramException("No connection to Telegram")
    }

    private fun form(method: String, vararg pairs: Pair<String, String>): JSONObject {
        val body = FormBody.Builder().also { b -> pairs.forEach { b.add(it.first, it.second) } }.build()
        return run(Request.Builder().url(url(method)).post(body).build())
    }

    /** The bot's own @name; proves the token works. */
    fun me(): String = run(Request.Builder().url(url("getMe")).build()).optJSONObject("result")?.optString("username").orEmpty()

    fun sendMessage(chat: Long, text: String) {
        form("sendMessage", "chat_id" to chat.toString(), "text" to text.take(TelegramRules.MAX_TEXT))
    }

    fun reply(chat: Long, to: Long, text: String) {
        form("sendMessage", "chat_id" to chat.toString(), "text" to text.take(TelegramRules.MAX_TEXT), "reply_to_message_id" to to.toString())
    }

    fun delete(chat: Long, message: Long) {
        form("deleteMessage", "chat_id" to chat.toString(), "message_id" to message.toString())
    }

    fun isAdmin(chat: Long, user: Long): Boolean {
        val status = form("getChatMember", "chat_id" to chat.toString(), "user_id" to user.toString()).optJSONObject("result")?.optString("status")
        return status == "creator" || status == "administrator"
    }

    fun copyMessage(to: Long, from: Long, messageId: Long) {
        form("copyMessage", "chat_id" to to.toString(), "from_chat_id" to from.toString(), "message_id" to messageId.toString())
    }

    /** Pending updates. [offset] confirms everything before it; null leaves them waiting. */
    fun updates(offset: Long?): JSONArray {
        val extra = if (offset != null) "?offset=$offset" else ""
        return run(Request.Builder().url(url("getUpdates") + extra).build()).optJSONArray("result") ?: JSONArray()
    }

    fun sendVideo(chat: Long, caption: String, uri: Uri, resolver: ContentResolver) {
        val size = resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else -1L } ?: -1L
        if (size > TelegramRules.MAX_VIDEO_BYTES) throw TelegramException("The video is over 50 MB, which Telegram bots can't send")
        val video = object : RequestBody() {
            override fun contentType() = "video/mp4".toMediaType()
            override fun contentLength() = size
            override fun writeTo(sink: BufferedSink) {
                val input = resolver.openInputStream(uri) ?: throw IOException("Can't open the video")
                input.source().use { sink.writeAll(it) }
            }
        }
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("chat_id", chat.toString())
            .addFormDataPart("caption", TelegramRules.caption(caption))
            .addFormDataPart("supports_streaming", "true")
            .addFormDataPart("video", "video.mp4", video)
            .build()
        run(Request.Builder().url(url("sendVideo")).post(body).build())
    }

    companion object {
        val CLIENT: OkHttpClient = OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.MINUTES).readTimeout(60, TimeUnit.SECONDS).writeTimeout(120, TimeUnit.SECONDS).build()
    }
}
