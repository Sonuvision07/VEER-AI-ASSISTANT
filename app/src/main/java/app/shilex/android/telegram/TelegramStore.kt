package app.shilex.android.telegram

import android.content.Context
import app.shilex.android.data.KeyVault
import org.json.JSONObject

/** What the user set up for Telegram. The bot token is encrypted in the Keystore vault; the rest is on this phone. */
class TelegramStore(context: Context) {
    private val prefs = context.getSharedPreferences("telegram", Context.MODE_PRIVATE)
    private val vault = KeyVault(context)

    var token: String?
        get() = vault.read(TOKEN)
        set(value) = if (value.isNullOrBlank()) vault.remove(TOKEN) else vault.write(TOKEN, value.trim())

    /** Every group a post goes to. (An older single "target" is carried over.) */
    var targets: Set<Long>
        get() = prefs.getStringSet("targets", null)?.mapNotNull { it.toLongOrNull() }?.toSet()
            ?: prefs.getLong("target", 0).takeIf { it != 0L }?.let { setOf(it) }.orEmpty()
        set(v) = prefs.edit().putStringSet("targets", v.map { it.toString() }.toSet()).apply()

    var topic: String
        get() = prefs.getString("topic", "").orEmpty()
        set(v) = prefs.edit().putString("topic", v.trim()).apply()

    var language: String
        get() = prefs.getString("language", "Hinglish").orEmpty()
        set(v) = prefs.edit().putString("language", v.trim()).apply()

    /** Jarvis writes posts itself when the queue is empty. */
    var auto: Boolean
        get() = prefs.getBoolean("auto", false)
        set(v) = prefs.edit().putBoolean("auto", v).apply()

    /** Welcome new members, delete links from non-admins, answer from the FAQ when addressed. */
    var manage: Boolean
        get() = prefs.getBoolean("manage", false)
        set(v) = prefs.edit().putBoolean("manage", v).apply()

    var welcome: String
        get() = prefs.getString("welcome", "").orEmpty()
        set(v) = prefs.edit().putString("welcome", v.trim()).apply()

    var faq: String
        get() = prefs.getString("faq", "").orEmpty()
        set(v) = prefs.edit().putString("faq", v.trim()).apply()

    /** "Find my phone": the bot answers /ring from the one private chat that paired with the code. */
    var ring: Boolean
        get() = prefs.getBoolean("ring", false)
        set(v) = prefs.edit().putBoolean("ring", v).apply()

    /** Opt-in: a short crash report (where it broke, no messages) goes to the paired private chat. */
    var crashReport: Boolean
        get() = prefs.getBoolean("crash_report", false)
        set(v) = prefs.edit().putBoolean("crash_report", v).apply()

    var ringOwner: Long
        get() = prefs.getLong("ring_owner", 0)
        set(v) = prefs.edit().putLong("ring_owner", v).apply()

    /** One-time code for /pair; empty once used. */
    var ringCode: String
        get() = prefs.getString("ring_code", "").orEmpty()
        set(v) = prefs.edit().putString("ring_code", v).apply()

    var botName: String
        get() = prefs.getString("bot_name", "").orEmpty()
        set(v) = prefs.edit().putString("bot_name", v).apply()

    var recent: List<String>
        get() = prefs.getString("recent", "").orEmpty().split("\u0001").filter { it.isNotBlank() }
        set(v) = prefs.edit().putString("recent", v.takeLast(10).joinToString("\u0001")).apply()

    var on: Boolean
        get() = prefs.getBoolean("on", false)
        set(v) = prefs.edit().putBoolean("on", v).apply()

    var hour: Int
        get() = prefs.getInt("hour", 18)
        set(v) = prefs.edit().putInt("hour", v).apply()

    var queue: List<QueuedPost>
        get() = TelegramRules.decodeQueue(prefs.getString("queue", null))
        set(v) = prefs.edit().putString("queue", TelegramRules.encodeQueue(v)).apply()

    var sources: Set<Long>
        get() = prefs.getStringSet("sources", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
        set(v) = prefs.edit().putStringSet("sources", v.map { it.toString() }.toSet()).apply()

    var offset: Long?
        get() = prefs.getLong("offset", -1).takeIf { it >= 0 }
        set(v) = prefs.edit().apply { if (v == null) remove("offset") else putLong("offset", v) }.apply()

    var last: String
        get() = prefs.getString("last", "").orEmpty()
        set(v) = prefs.edit().putString("last", v).apply()

    /** Chats seen so far (id → name), so the user can pick them without typing ids. */
    var chats: List<Chat>
        get() = runCatching {
            val o = JSONObject(prefs.getString("chats", "{}").orEmpty())
            o.keys().asSequence().map { Chat(it.toLong(), o.getString(it)) }.toList()
        }.getOrDefault(emptyList())
        set(v) = prefs.edit().putString("chats", JSONObject().also { o -> v.forEach { o.put(it.id.toString(), it.title) } }.toString()).apply()

    fun nameOf(id: Long): String = chats.firstOrNull { it.id == id }?.title?.ifBlank { null } ?: id.toString()

    companion object {
        private const val TOKEN = "telegram_token"
    }
}
