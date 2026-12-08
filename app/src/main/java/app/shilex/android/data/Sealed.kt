package app.shilex.android.data

import android.content.Context

/**
 * Personal data kept in app preferences is stored encrypted with the Keystore key (the same one that protects the API keys).
 * Old plain values are still read and are encrypted on the next start. The pure part takes the cipher as a function, so it is unit-tested.
 */
object Sealed {
    const val MARK = "enc1:"
    val FILES = listOf("memory", "profile", "money", "skills")

    fun isSealed(stored: String) = stored.startsWith(MARK)

    /** Encrypts [plain]. If encryption fails the plain text is kept: losing the data is worse. */
    fun seal(plain: String, encrypt: (String) -> String): String =
        if (isSealed(plain)) plain else runCatching { MARK + encrypt(plain) }.getOrDefault(plain)

    /** The plain text of [stored]; a value that was never encrypted is returned as it is; null if it can't be decrypted. */
    fun open(stored: String, decrypt: (String) -> String): String? =
        if (!isSealed(stored)) stored else runCatching { decrypt(stored.removePrefix(MARK)) }.getOrNull()

    /** Encrypts every plain string value in the personal preference files. Safe to run again and again. */
    fun migrate(context: Context) {
        val vault = KeyVault(context)
        for (name in FILES) {
            val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val plain = prefs.all.filter { (_, v) -> v is String && v.isNotEmpty() && !isSealed(v) }
            if (plain.isEmpty()) continue
            val edit = prefs.edit()
            plain.forEach { (k, v) -> edit.putString(k, seal(v as String) { vault.seal(it) }) }
            edit.apply()
        }
    }

    fun readFile(context: Context, text: String?): String? = text?.let { t -> open(t) { KeyVault(context).open(it) } }

    fun writeFile(context: Context, plain: String): String = seal(plain) { KeyVault(context).seal(it) }
}

/** SharedPreferences that encrypt every string value. Same calls as the plain ones the stores already use. */
class SealedPrefs(context: Context, name: String) {
    private val raw = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val vault = KeyVault(context)

    fun getString(key: String, default: String?): String? {
        val stored = raw.getString(key, null) ?: return default
        return Sealed.open(stored) { vault.open(it) } ?: default
    }

    fun getInt(key: String, default: Int): Int = raw.getInt(key, default)

    fun edit() = Editor(raw.edit())

    inner class Editor(private val e: android.content.SharedPreferences.Editor) {
        fun putString(key: String, value: String?): Editor {
            e.putString(key, value?.let { v -> Sealed.seal(v) { vault.seal(it) } })
            return this
        }

        fun putInt(key: String, value: Int): Editor { e.putInt(key, value); return this }

        fun clear(): Editor { e.clear(); return this }

        fun apply() = e.apply()
    }
}
