package com.veer.assistant

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Bounded codec for task lifecycle checkpoints.
 *
 * The encoded value is plaintext JSON and must only be persisted inside the
 * encrypted envelope managed by AgentTaskCheckpointRepository.
 */
internal object AgentTaskCheckpointCodec {
    private const val VERSION = 1
    private const val MAX_ENTRIES = AgentTaskHistory.MAX_ALLOWED_ENTRIES
    private const val MAX_TASK_ID_CHARS = 64
    private const val MAX_REASON_CHARS = 160
    private const val MAX_PAYLOAD_CHARS = 64 * 1024

    fun encode(snapshots: List<AgentTaskSnapshot>): String {
        require(snapshots.size <= MAX_ENTRIES) { "Too many task checkpoints." }
        val entries = JSONArray()
        snapshots.forEach { snapshot ->
            require(isValid(snapshot)) { "Invalid task checkpoint." }
            val item = JSONObject()
                .put("taskId", snapshot.taskId)
                .put("status", snapshot.status.name)
                .put("createdAtMillis", snapshot.createdAtMillis)
                .put("updatedAtMillis", snapshot.updatedAtMillis)
            snapshot.reason?.let { item.put("reason", sanitizeReason(it)) }
            entries.put(item)
        }
        val encoded = JSONObject()
            .put("version", VERSION)
            .put("entries", entries)
            .toString()
        require(encoded.length <= MAX_PAYLOAD_CHARS) { "Task checkpoint payload is too large." }
        return encoded
    }

    fun decode(encoded: String): List<AgentTaskSnapshot> {
        if (encoded.isBlank() || encoded.length > MAX_PAYLOAD_CHARS) return emptyList()
        return try {
            val root = JSONObject(encoded)
            if (root.optInt("version", -1) != VERSION) return emptyList()
            val entries = root.optJSONArray("entries") ?: return emptyList()
            if (entries.length() > MAX_ENTRIES) return emptyList()

            val decoded = ArrayList<AgentTaskSnapshot>(entries.length())
            val seenIds = HashSet<String>()
            for (index in 0 until entries.length()) {
                val item = entries.optJSONObject(index) ?: return emptyList()
                val taskId = item.optString("taskId", "")
                val statusName = item.optString("status", "")
                val status = runCatching { AgentTaskStatus.valueOf(statusName) }.getOrNull()
                    ?: return emptyList()
                if (taskId.isBlank() || taskId.length > MAX_TASK_ID_CHARS ||
                    taskId.any { it.isISOControl() } || !seenIds.add(taskId)
                ) return emptyList()

                val createdAt = item.optLong("createdAtMillis", -1L)
                val updatedAt = item.optLong("updatedAtMillis", -1L)
                if (createdAt < 0L || updatedAt < createdAt) return emptyList()

                val reason = if (item.has("reason") && !item.isNull("reason")) {
                    if (!item.opt("reason").let { it is String }) return emptyList()
                    sanitizeReason(item.optString("reason"))
                } else null

                decoded += AgentTaskSnapshot(taskId, status, createdAt, updatedAt, reason)
            }
            decoded
        } catch (_: JSONException) {
            emptyList()
        } catch (_: RuntimeException) {
            emptyList()
        }
    }

    private fun isValid(snapshot: AgentTaskSnapshot): Boolean =
        snapshot.taskId.isNotBlank() &&
            snapshot.taskId.length <= MAX_TASK_ID_CHARS &&
            snapshot.taskId.none { it.isISOControl() } &&
            snapshot.createdAtMillis >= 0L &&
            snapshot.updatedAtMillis >= snapshot.createdAtMillis &&
            (snapshot.reason == null || snapshot.reason.length <= MAX_REASON_CHARS)

    private fun sanitizeReason(value: String): String? =
        value.replace(Regex("[\\\\p{Cc}]+"), " ")
            .replace(Regex("\\\\s+"), " ")
            .trim()
            .take(MAX_REASON_CHARS)
            .takeIf { it.isNotEmpty() }
}
