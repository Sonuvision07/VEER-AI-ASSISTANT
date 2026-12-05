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
    fun dailyReminder(enabled: Boolean): String? = if (enabled) "Reminder: a Telegram post is queued. Nothing was sent or copied. Open Settings → Telegram and tap Post next now to review and publish it." else null

    data class Member(val chat: Long, val name: String)
    data class Link(val chat: Long, val message: Long, val sender: Long)
    data class Question(val chat: Long, val message: Long, val text: String)

    private fun messages(updates: JSONArray, groups: Set<Long>): List<JSONObject> =
        (0 until updates.length()).mapNotNull { updates.optJSONObject(it)?.optJSONObject("message") }
            .filter { (it.optJSONObject("chat")?.optLong("id") ?: 0L) in groups }

    /** People (not bots) who just joined one of [groups]. */
    fun newMembers(updates: JSONArray, groups: Set<Long>): List<Member> = messages(updates, groups).flatMap { m ->
        val joined = m.optJSONArray("new_chat_members") ?: return@flatMap emptyList()
        (0 until joined.length()).mapNotNull { joined.optJSONObject(it) }
            .filter { !it.optBoolean("is_bot") }
            .map { Member(m.getJSONObject("chat").optLong("id"), it.optString("first_name").ifBlank { "friend" }) }
    }

    fun hasLink(message: JSONObject): Boolean {
        val text = message.optString("text").ifEmpty { message.optString("caption") }
        if (Regex("(https?://|t\\.me/|www\\.)", RegexOption.IGNORE_CASE).containsMatchIn(text)) return true
        val entities = message.optJSONArray("entities") ?: message.optJSONArray("caption_entities") ?: return false
        return (0 until entities.length()).any { (entities.optJSONObject(it)?.optString("type") ?: "") in setOf("url", "text_link") }
    }

    /** Messages with links from people; whether the sender is an admin is checked on the phone afterwards. */
    fun links(updates: JSONArray, groups: Set<Long>): List<Link> = messages(updates, groups)
        .filter { hasLink(it) && it.optJSONObject("from")?.optBoolean("is_bot") != true }
        .map { Link(it.getJSONObject("chat").optLong("id"), it.optLong("message_id"), it.optJSONObject("from")?.optLong("id") ?: 0) }

    /** Messages that talk to the bot: "@bot ..." or a reply to one of its messages. */
    fun questions(updates: JSONArray, groups: Set<Long>, botName: String): List<Question> = messages(updates, groups).mapNotNull { m ->
        if (m.optJSONObject("from")?.optBoolean("is_bot") == true) return@mapNotNull null
        val text = m.optString("text").trim()
        val mention = "@" + botName
        val addressed = text.contains(mention, ignoreCase = true) ||
            m.optJSONObject("reply_to_message")?.optJSONObject("from")?.optString("username").equals(botName, ignoreCase = true)
        if (!addressed) return@mapNotNull null
        val clean = text.replace(mention, "", ignoreCase = true).trim()
        if (clean.isEmpty()) null else Question(m.getJSONObject("chat").optLong("id"), m.optLong("message_id"), clean.take(500))
    }

    fun welcome(template: String, name: String): String =
        template.ifBlank { "Welcome, {name}!" }.replace("{name}", name).take(MAX_TEXT)

    /** The model's answer split into separate posts ("---" lines), empty pieces and numbering removed. */
    fun splitPosts(text: String): List<String> =
        text.split(Regex("(?m)^\\s*-{3,}\\s*$")).map { it.trim() }.filter { it.length > 5 }.map { it.take(MAX_TEXT) }

    fun contentPrompt(topic: String, language: String, count: Int, recent: List<String>): String = buildString {
        append("You write posts for a Telegram group about: ").append(topic.ifBlank { "general useful tips" }).append(".\n")
        append("Language: ").append(language.ifBlank { "Hinglish" }).append(". Write ").append(count)
        append(" different, original posts. Each is 2-5 short lines, friendly, useful, with at most 2 emojis, no hashtags spam, ")
        append("no false claims, no medical, legal or money-making promises, no links.\n")
        append("Separate posts with a line containing only ---. Output only the posts.\n")
        if (recent.isNotEmpty()) append("Do not repeat these recent posts:\n").append(recent.takeLast(5).joinToString("\n") { "- " + it.take(80) })
    }

    fun faqPrompt(faq: String, question: String): String =
        "You answer questions in a Telegram group using ONLY this information:\n$faq\n\n" +
            "Question: $question\n" +
            "If the information does not answer it, reply exactly: NO_ANSWER. Otherwise answer in 1-3 short lines in the language of the question."
}
