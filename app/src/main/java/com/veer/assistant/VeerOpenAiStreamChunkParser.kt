package com.veer.assistant

import org.json.JSONObject

/**
 * Extracts only user-visible text from one OpenAI-compatible SSE data payload.
 *
 * Tool-call deltas, role metadata, usage-only chunks and the [DONE] sentinel
 * intentionally produce no text. Tool calls must be assembled and validated
 * separately before they can reach VEER's approval flow.
 */
internal object VeerOpenAiStreamChunkParser {
    fun textDelta(data: String): String? {
        val payload = data.trim()
        if (payload.isEmpty() || payload == "[DONE]") return null

        return try {
            val choices = JSONObject(payload).optJSONArray("choices") ?: return null
            val choice = choices.optJSONObject(0) ?: return null
            val delta = choice.optJSONObject("delta") ?: return null
            delta.opt("content") as? String
        } catch (_: Exception) {
            null
        }
    }

    fun isFinished(data: String): Boolean = data.trim() == "[DONE]" ||
        try {
            val choices = JSONObject(data).optJSONArray("choices")
            val choice = choices?.optJSONObject(0)
            choice != null && choice.has("finish_reason") && !choice.isNull("finish_reason")
        } catch (_: Exception) {
            false
        }
}
