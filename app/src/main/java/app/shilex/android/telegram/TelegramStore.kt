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

    var target: Long
        get() = prefs.getLong("target", 0)
        set(v) = prefs.edit().putLong("target", v).apply()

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
