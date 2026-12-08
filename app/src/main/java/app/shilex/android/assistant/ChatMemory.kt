package app.shilex.android.assistant

import android.content.Context
import app.shilex.android.control.LockedUse
import java.io.File
import java.time.ZoneId

/** The past chats, kept in a private file on this phone only. */
class ChatMemory private constructor(context: Context) {
    private val app = context.applicationContext
    private val file = File(app.filesDir, "chat_history.json")

    @Synchronized
    private fun read(): List<Said> = runCatching { ChatLog.decode(app.shilex.android.data.Sealed.readFile(app, file.takeIf { it.exists() }?.readText())) }.getOrDefault(emptyList())

    @Synchronized
    fun append(added: List<Said>) {
        runCatching { file.writeText(app.shilex.android.data.Sealed.writeFile(app, ChatLog.encode(ChatLog.append(read(), added)))) }
    }

    @Synchronized
    fun clear() {
        runCatching { file.delete() }
    }

    /** Past chat lines about [query], for the search_chats tool; nothing while the phone is locked. */
    fun search(query: String): List<Said> = if (LockedUse.locked(app)) emptyList() else ChatSearch.find(read(), query)

    fun count(): Int = read().size

    /** The text for Gemini's instructions; nothing while the phone is locked (a stranger mustn't read it). */
    fun recentUnlessLocked(): String = if (LockedUse.locked(app)) "" else ChatLog.block(read(), ZoneId.systemDefault())

    companion object {
        @Volatile private var instance: ChatMemory? = null
        fun get(context: Context): ChatMemory =
            instance ?: synchronized(this) { instance ?: ChatMemory(context).also { instance = it } }
    }
}
