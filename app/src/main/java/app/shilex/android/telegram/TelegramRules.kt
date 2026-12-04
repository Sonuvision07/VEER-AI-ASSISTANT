package app.shilex.android.telegram

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class Chat(val id: Long, val title: String)

/** One thing waiting to be posted: a caption or message, and optionally a video the user picked. */
data class QueuedPost(val text: String, val video: String? = null)

/** Pure parts of the Telegram helper (reading updates, the queue's storage format). Unit-tested. */
object TelegramRules {
    const val MAX_QUEUE = 100
    const val MAX_TEXT = 4000
    const val MAX_CAPTION = 1000
    const val MAX_VIDEO_BYTES = 50L * 1024 * 1024

    private val KINDS = listOf("message", "channel_post", "my_chat_member", "edited_message")

    private fun chatOf(update: JSONObject): JSONObject? =
        KINDS.firstNotNullOfOrNull { update.optJSONObject(it)?.optJSONObject("chat") }

    private fun titleOf(chat: JSONObject): String =
        chat.optString("title").ifBlank { chat.optString("username").ifBlank { chat.optString("first_name") } }.trim()

    /** Group and channel chats seen in a getUpdates reply (private chats are left out). */
    fun chats(updates: JSONArray): List<Chat> {
        val found = linkedMapOf<Long, String>()
        for (i in 0 until updates.length()) {
            val chat = chatOf(updates.optJSONObject(i) ?: continue) ?: continue
            if (chat.optString("type") == "private") continue
            found[chat.optLong("id")] = titleOf(chat)
        }
        return found.map { Chat(it.key, it.value) }
    }

    fun lastUpdateId(updates: JSONArray): Long? =
        (0 until updates.length()).maxOfOrNull { updates.optJSONObject(it)?.optLong("update_id", -1) ?: -1 }?.takeIf { it >= 0 }

    /** (chat, message) pairs of ordinary posts from [sources], to be copied on. */
    fun toRelay(updates: JSONArray, sources: Set<Long>): List<Pair<Long, Long>> {
        val out = mutableListOf<Pair<Long, Long>>()
        for (i in 0 until updates.length()) {
            val update = updates.optJSONObject(i) ?: continue
            val message = update.optJSONObject("message") ?: update.optJSONObject("channel_post") ?: continue
            val chat = message.optJSONObject("chat") ?: continue
            if (chat.optLong("id") !in sources) continue
            if (message.optJSONObject("from")?.optBoolean("is_bot") == true) continue
            if (message.has("new_chat_members") || message.has("left_chat_member") || message.has("pinned_message")) continue
            out += chat.optLong("id") to message.optLong("message_id")
        }
        return out
    }

    fun encodeQueue(items: List<QueuedPost>): String = JSONArray().also { a ->
        items.forEach { a.put(JSONObject().put("t", it.text).also { o -> if (it.video != null) o.put("v", it.video) }) }
    }.toString()

    fun decodeQueue(json: String?): List<QueuedPost> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val a = JSONArray(json)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                QueuedPost(o.optString("t"), o.optString("v").ifBlank { null })
            }
        } catch (_: JSONException) {
            emptyList()
        }
    }

    fun push(queue: List<QueuedPost>, post: QueuedPost): List<QueuedPost>? =
        if (queue.size >= MAX_QUEUE || (post.text.isBlank() && post.video == null)) null else queue + post

    /** A token looks like 123456789:AA... ; keeps typos and pasted noise out. */
    fun validToken(token: String): Boolean = Regex("^\\d{5,}:[A-Za-z0-9_-]{30,}$").matches(token.trim())

    fun caption(text: String): String = text.take(MAX_CAPTION)

    /** Background alarms may remind, but never publish without a fresh foreground tap. */
    fun dailyReminder(enabled: Boolean): String? = if (enabled) "Reminder: a Telegram post is queued. Nothing was sent. Open Settings → Telegram and tap Post next now to review and publish it." else null
}
