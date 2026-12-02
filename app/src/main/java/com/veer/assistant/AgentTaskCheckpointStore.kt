package com.veer.assistant

import android.content.SharedPreferences

/**
 * Persists only encrypted lifecycle snapshots. Prompts, tool arguments,
 * approvals, continuations and provider credentials are never checkpointed.
 */
class AgentTaskCheckpointStore(
    private val preferences: SharedPreferences,
    private val encrypt: (String) -> String?,
    private val decrypt: (String) -> String?
) {
    fun load(): List<AgentTaskSnapshot> {
        val stored = preferences.getString(STORAGE_KEY, null) ?: return emptyList()
        if (!stored.startsWith(ENCRYPTED_PREFIX)) return emptyList()
        val plaintext = decrypt(stored.removePrefix(ENCRYPTED_PREFIX)) ?: return emptyList()
        return AgentTaskCheckpointCodec.decode(plaintext)
    }

    fun save(snapshots: List<AgentTaskSnapshot>): Boolean {
        val encoded = AgentTaskCheckpointCodec.encode(snapshots)
        val ciphertext = encrypt(encoded) ?: return false
        return preferences.edit()
            .putString(STORAGE_KEY, ENCRYPTED_PREFIX + ciphertext)
            .commit()
    }

    fun clear(): Boolean = preferences.edit().remove(STORAGE_KEY).commit()

    companion object {
        const val STORAGE_KEY = "veer_task_checkpoints"
        private const val ENCRYPTED_PREFIX = "enc:v1:"
    }
}
