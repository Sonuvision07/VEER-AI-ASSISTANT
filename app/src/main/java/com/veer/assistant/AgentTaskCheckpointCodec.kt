package com.veer.assistant

import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Versioned, bounded serialization for lifecycle-only task checkpoints.
 *
 * The payload intentionally contains no user request, tool arguments, approval
 * token, provider continuation, or credential. The caller must encrypt the
 * encoded value before writing it to persistent storage.
 */
object AgentTaskCheckpointCodec {
    private const val HEADER = "VEER_TASKS_V1"
    private const val MAX_CHECKPOINTS = 50
    private const val MAX_ENCODED_CHARS = 24_000
    private const val MAX_ID_CHARS = 64
    private const val MAX_REASON_CHARS = 160

    fun encode(snapshots: List<AgentTaskSnapshot>): String {
        val safe = snapshots.takeLast(MAX_CHECKPOINTS).filter(::isValid)
        val lines = safe.map { snapshot ->
            listOf(
                encodeText(snapshot.taskId),
                snapshot.status.name,
                snapshot.createdAtMillis.toString(),
                snapshot.updatedAtMillis.toString(),
                encodeText(snapshot.reason.orEmpty())
            ).joinToString("\t")
        }
        return (listOf(HEADER) + lines).joinToString("\n").take(MAX_ENCODED_CHARS)
    }

    fun decode(encoded: String?): List<AgentTaskSnapshot> {
        if (encoded.isNullOrBlank() || encoded.length > MAX_ENCODED_CHARS) return emptyList()
        val lines = encoded.lineSequence().take(MAX_CHECKPOINTS + 1).toList()
        if (lines.firstOrNull() != HEADER) return emptyList()
        val restored = mutableListOf<AgentTaskSnapshot>()
        for (line in lines.drop(1)) {
            val fields = line.split('\t')
            if (fields.size != 5) continue
            val id = decodeText(fields[0], MAX_ID_CHARS) ?: continue
            val status = runCatching { AgentTaskStatus.valueOf(fields[1]) }.getOrNull() ?: continue
            val created = fields[2].toLongOrNull()?.takeIf { it >= 0L } ?: continue
            val updated = fields[3].toLongOrNull()?.takeIf { it >= created } ?: continue
            val reason = decodeText(fields[4], MAX_REASON_CHARS)?.takeIf { it.isNotBlank() }
            val snapshot = AgentTaskSnapshot(id, status, created, updated, reason)
            if (isValid(snapshot) && restored.none { it.taskId == id }) restored += snapshot
        }
        return restored
    }

    private fun isValid(snapshot: AgentTaskSnapshot): Boolean =
        snapshot.taskId.isNotBlank() &&
            snapshot.taskId.length <= MAX_ID_CHARS &&
            snapshot.taskId.none { it.isISOControl() } &&
            snapshot.createdAtMillis >= 0L &&
            snapshot.updatedAtMillis >= snapshot.createdAtMillis &&
            (snapshot.reason?.length ?: 0) <= MAX_REASON_CHARS

    private fun encodeText(value: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(
            value.take(MAX_REASON_CHARS.coerceAtLeast(MAX_ID_CHARS)).toByteArray(StandardCharsets.UTF_8)
        )

    private fun decodeText(value: String, maxChars: Int): String? = runCatching {
        val decoded = String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8)
        decoded.takeIf { it.length <= maxChars && it.none(Char::isISOControl) }
    }.getOrNull()
}
