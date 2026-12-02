package app.shilex.android.task

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CloudTaskStatusTest {
    private fun snapshot(
        state: String,
        percent: Int?,
        label: String,
        terminal: Boolean = false,
        operation: String = "health",
        taskId: String = "12345678-1234-1234",
    ) = CloudTaskStatusSnapshot(taskId, operation, state, percent, label, terminal)

    @Test fun mapsOnlyKnownLifecycleStates() {
        assertEquals(TaskState.AwaitingConfirmation, snapshot("pending_approval", 0, "Waiting for approval").presentation()!!.state)
        assertEquals(TaskState.Planning, snapshot("queued", 10, "Queued").presentation()!!.state)
        assertEquals(TaskState.Executing, snapshot("running", 50, "Executing").presentation()!!.state)
        assertEquals(TaskState.Completed, snapshot("completed", 100, "Completed", true).presentation()!!.state)
        listOf("failed" to "Failed", "cancelled" to "Cancelled", "expired" to "Expired").forEach { (state, label) ->
            assertEquals(TaskState.Failed, snapshot(state, null, label, true).presentation()!!.state)
        }
    }

    @Test fun rejectsUnknownOrInconsistentServerValues() {
        assertNull(snapshot("unknown", null, "Unknown").presentation())
        assertNull(snapshot("running", 90, "Executing").presentation())
        assertNull(snapshot("running", 50, "Executing", terminal = true).presentation())
        assertNull(snapshot("running", 50, "Executing", operation = "delete_everything").presentation())
        assertNull(snapshot("running", 50, "Executing", taskId = "short").presentation())
    }

    @Test fun keepsCoarseProgressSeparateFromStepCompletion() {
        val result = snapshot("running", 50, "Executing").presentation()!!
        assertEquals(50, result.progressPercent)
        assertEquals("Executing", result.progressLabel)
        assertEquals(TaskState.Executing, result.state)
        // This projection intentionally contains no per-step done flags.
    }
}
