package com.veer.assistant

import android.content.SharedPreferences

/**
 * Persists only lifecycle metadata. Encryption is delegated to the app's
 * Android-Keystore helpers so this repository never handles key material.
 */
class AgentTaskCheckpointRepository(
    private val preferences: SharedPreferences,
    private val encrypt: (String) -> String?,
    private val decrypt: (String) -> String?,
    private val storageKey: String = DEFAULT_STORAGE_KEY
) {
    fun load(): List<AgentTaskSnapshot> {
        val stored = preferences.getString(storageKey, null) ?: return emptyList()
        if (!stored.startsWith(ENCRYPTED_PREFIX)) return emptyList()
        val plaintext = decrypt(stored.removePrefix(ENCRYPTED_PREFIX)) ?: return emptyList()
        return AgentTaskCheckpointCodec.decode(plaintext)
    }

    fun save(snapshots: List<AgentTaskSnapshot>): Boolean {
        val plaintext = AgentTaskCheckpointCodec.encode(snapshots)
        val ciphertext = encrypt(plaintext) ?: return false
        return preferences.edit()
            .putString(storageKey, ENCRYPTED_PREFIX + ciphertext)
            .commit()
    }

    fun clear(): Boolean = preferences.edit().remove(storageKey).commit()

    companion object {
        const val DEFAULT_STORAGE_KEY = "veer_task_checkpoints"
        private const val ENCRYPTED_PREFIX = "enc:v1:"
    }
}
