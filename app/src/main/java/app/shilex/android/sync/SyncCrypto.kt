package app.shilex.android.sync

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject

/** AES-256-GCM with a key from the user's passphrase. Same format as the PC agent (see cloud/vectors.json). The server never has the key. */
object SyncCrypto {
    const val ITERATIONS = 200_000
    const val TASK_AAD = "task"
    const val RESULT_AAD = "result"

    fun deriveKey(passphrase: CharArray, account: String): SecretKeySpec {
        val salt = MessageDigest.getInstance("SHA-256").digest(("veer-sync-v1|$account").toByteArray())
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(passphrase, salt, ITERATIONS, 256)).encoded
        return SecretKeySpec(bytes, "AES")
    }

    /** base64(nonce 12 bytes + ciphertext + tag); the id and kind are authenticated, so a blob can't be moved to another item. */
    fun seal(key: SecretKeySpec, id: String, kind: String, payload: JSONObject, nonce: ByteArray = ByteArray(12).also { SecureRandom().nextBytes(it) }): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce)); updateAAD("$id|$kind".toByteArray()) }
        return Base64.getEncoder().encodeToString(nonce + c.doFinal(payload.toString().toByteArray(Charsets.UTF_8)))
    }

    fun open(key: SecretKeySpec, id: String, kind: String, blob: String): JSONObject? = runCatching {
        val raw = Base64.getDecoder().decode(blob)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, raw, 0, 12)); updateAAD("$id|$kind".toByteArray()) }
        JSONObject(String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8))
    }.getOrNull()
}
