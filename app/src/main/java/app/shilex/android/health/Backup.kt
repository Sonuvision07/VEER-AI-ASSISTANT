package app.shilex.android.health

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * An encrypted backup of what Jarvis keeps on the phone (notes, knowledge, profile, money, lists), protected by a passphrase the
 * user chooses. API keys and tokens are NEVER included. The crypto is plain JVM code, so it is unit-tested.
 */
object Backup {
    private val MAGIC = "VEERBK1".toByteArray()
    private const val ITERATIONS = 120_000
    val FILES = listOf("memory", "profile", "money", "skills", "lists", "reminders", "briefing")

    fun encrypt(plain: ByteArray, passphrase: CharArray): ByteArray {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(passphrase, salt), GCMParameterSpec(128, iv)) }
        return MAGIC + salt + iv + cipher.doFinal(plain)
    }

    /** Null when the passphrase is wrong or the file is not a backup. */
    fun decrypt(data: ByteArray, passphrase: CharArray): ByteArray? {
        if (data.size < MAGIC.size + 28 || !data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) return null
        val salt = data.copyOfRange(MAGIC.size, MAGIC.size + 16)
        val iv = data.copyOfRange(MAGIC.size + 16, MAGIC.size + 28)
        return runCatching {
            Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(passphrase, salt), GCMParameterSpec(128, iv)) }
                .doFinal(data, MAGIC.size + 28, data.size - MAGIC.size - 28)
        }.getOrNull()
    }

    private fun key(passphrase: CharArray, salt: ByteArray): SecretKeySpec =
        SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(passphrase, salt, ITERATIONS, 256)).encoded, "AES")

    /** One JSON text from several preference files: {file:{key:{t:type, v:value}}}. */
    fun toJson(files: Map<String, Map<String, Any?>>): String {
        val out = JSONObject()
        files.forEach { (name, map) ->
            val o = JSONObject()
            map.forEach { (k, v) ->
                val t = when (v) { is String -> "s"; is Boolean -> "b"; is Int -> "i"; is Long -> "l"; is Float -> "f"; else -> null }
                if (t != null) o.put(k, JSONObject().put("t", t).put("v", v))
            }
            out.put(name, o)
        }
        return out.toString()
    }

    fun fromJson(json: String, allowed: List<String> = FILES): Map<String, Map<String, Any>>? = runCatching {
        val root = JSONObject(json)
        root.keys().asSequence().filter { it in allowed }.associateWith { name ->
            val o = root.getJSONObject(name)
            o.keys().asSequence().associateWith { k ->
                val e = o.getJSONObject(k)
                when (e.getString("t")) {
                    "s" -> e.getString("v"); "b" -> e.getBoolean("v"); "i" -> e.getInt("v")
                    "l" -> e.getLong("v"); "f" -> e.getDouble("v").toFloat(); else -> throw IllegalArgumentException()
                } as Any
            }
        }
    }.getOrNull()

    /** The encrypted backup as bytes (same as the file), for the cloud copy. */
    fun snapshot(context: Context, passphrase: CharArray): ByteArray = encrypt(plainJson(context).toByteArray(), passphrase)

    internal fun plainJson(context: Context): String {
        val vault = app.shilex.android.data.KeyVault(context)
        // Personal files are encrypted with this phone's key, so the backup holds the plain text (then it is encrypted with the passphrase).
        val data: Map<String, Map<String, Any?>> = FILES.associateWith { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).all.mapNotNull { (k, v) ->
                if (v is String) {
                    app.shilex.android.data.Sealed.open(v) { s -> vault.open(s) }?.let { plain -> Pair<String, Any?>(k, plain) }
                } else {
                    Pair<String, Any?>(k, v)
                }
            }.toMap()
        }
        return toJson(data)
    }

    /** Writes the backup into Downloads/VEER; returns the file name. */
    fun export(context: Context, passphrase: CharArray): String {
        val bytes = snapshot(context, passphrase)
        val name = "veer-backup-" + java.time.LocalDate.now() + ".vbk"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/VEER")
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("no storage")
        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        return name
    }

    /** Restores from a backup file's bytes. Returns how many preference files came back, or null for a wrong passphrase / file. */
    fun restore(context: Context, bytes: ByteArray, passphrase: CharArray): Int? {
        val files = fromJson(String(decrypt(bytes, passphrase) ?: return null)) ?: return null
        return applyFiles(context, files)
    }

    /** Puts parsed backup groups back into the personal preference files (only those in [FILES]). */
    internal fun applyFiles(context: Context, files: Map<String, Map<String, Any>>): Int {
        files.forEach { (name, map) ->
            val edit = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
            map.forEach { (k, v) ->
                when (v) {
                    is String -> edit.putString(k, v); is Boolean -> edit.putBoolean(k, v); is Int -> edit.putInt(k, v)
                    is Long -> edit.putLong(k, v); is Float -> edit.putFloat(k, v)
                }
            }
            edit.apply()
        }
        app.shilex.android.data.Sealed.migrate(context)
        app.shilex.android.memory.MemoryStore.invalidate()
        return files.size
    }
}
