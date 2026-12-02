package app.shilex.android.task

/**
 * Safe lifecycle projection returned by /api/cloud-task-status.
 *
 * The server's plan is informational: it is not evidence that an individual step ran.
 * Only [state] is mapped to the task lifecycle; never mark plan entries complete from
 * the coarse lifecycle percentage.
 */
data class CloudTaskStatusSnapshot(
    val taskId: String,
    val operation: String,
    val state: String,
    val progressPercent: Int?,
    val progressLabel: String,
    val terminal: Boolean,
) {
    fun presentation(): CloudTaskPresentation? {
        if (!TASK_ID.matches(taskId) || operation !in OPERATIONS) return null
        val mapped = when (state) {
            "pending_approval" -> TaskState.AwaitingConfirmation
            "queued" -> TaskState.Planning
            "running" -> TaskState.Executing
            "completed" -> TaskState.Completed
            "failed", "cancelled", "expired" -> TaskState.Failed
            else -> return null
        }
        val expected = when (state) {
            "pending_approval" -> 0
            "queued" -> 10
            "running" -> 50
            "completed" -> 100
            else -> null
        }
        if (progressPercent != expected || progressLabel != LABELS[state] || terminal != (state in TERMINAL)) return null
        return CloudTaskPresentation(
            taskId = taskId,
            operation = operation,
            state = mapped,
            progressPercent = progressPercent,
            progressLabel = progressLabel,
            terminal = terminal,
        )
    }

    companion object {
        private val TASK_ID = Regex("^[A-Za-z0-9_-]{16,64}$")
        private val OPERATIONS = setOf("health", "list_workspace", "create_text_file", "open_url")
        private val TERMINAL = setOf("completed", "failed", "cancelled", "expired")
        private val LABELS = mapOf(
            "pending_approval" to "Waiting for approval",
            "queued" to "Queued",
            "running" to "Executing",
            "completed" to "Completed",
            "failed" to "Failed",
            "cancelled" to "Cancelled",
            "expired" to "Expired",
        )
    }
}

/** UI-safe remote lifecycle; no payload, result, error text, or approval hash is retained. */
data class CloudTaskPresentation(
    val taskId: String,
    val operation: String,
    val state: TaskState,
    val progressPercent: Int?,
    val progressLabel: String,
    val terminal: Boolean,
)
