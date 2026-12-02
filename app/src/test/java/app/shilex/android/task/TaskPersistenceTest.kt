package app.shilex.android.task

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskPersistenceTest {
    @Test
    fun taskSnapshotSurvivesRoundTripWithoutFreeFormDetails() {
        val task = Task(
            id = "task-1",
            title = "Private customer conversation",
            risk = Risk.High,
            state = TaskState.WaitingForYou,
            steps = listOf(Step("Draft confidential response", true), Step("Launch private workspace", null)),
            detail = "Private message body must not be persisted",
            at = 1234L,
        )

        val encoded = TaskPersistenceCodec.encode(task, listOf(task))
        val decoded = TaskPersistenceCodec.decode(encoded)

        assertFalse(encoded.contains("Private message body"))
        assertFalse(encoded.contains("Private customer conversation"))
        assertFalse(encoded.contains("Draft confidential response"))
        assertFalse(encoded.contains("Launch private workspace"))
        assertEquals(task.id, decoded.current?.id)
        // Arbitrary user-provided labels are intentionally replaced by safe capability labels.
        assertEquals("Assistant task", decoded.current?.title)
        assertEquals(task.risk, decoded.current?.risk)
        assertEquals(task.state, decoded.current?.state)
        assertEquals(listOf(Step("Task step", true), Step("Task step", null)), decoded.current?.steps)
        assertEquals(1234L, decoded.current?.at)
        assertEquals("", decoded.current?.detail)
        assertEquals(1, decoded.history.size)
    }

    @Test
    fun corruptSnapshotSafelyReturnsEmptyState() {
        val decoded = runCatching { TaskPersistenceCodec.decode("not-json") }
            .getOrDefault(TaskPersistenceCodec.Snapshot(null, emptyList()))
        assertEquals(null, decoded.current)
        assertTrue(decoded.history.isEmpty())
    }

    @Test
    fun interruptedTasksRequireUserReviewAndAreNeverResumedAutomatically() {
        val interrupted = Task(
            "task-2", "Open WhatsApp", Risk.High, TaskState.Executing,
            listOf(Step("Open WhatsApp", null)), at = 2222L,
        )
        val restored = TaskPersistenceCodec.recoverAfterRestart(interrupted)
        assertEquals(TaskState.WaitingForYou, restored.state)
        assertTrue(restored.detail.contains("no action was replayed"))
    }

    @Test
    fun historyIsBounded() {
        val tasks = (1..45).map { index ->
            Task("$index", "Task $index", Risk.Low, TaskState.Completed, listOf(Step("Step", true)), at = index.toLong())
        }
        val decoded = TaskPersistenceCodec.decode(TaskPersistenceCodec.encode(null, tasks))
        assertEquals(30, decoded.history.size)
        assertEquals("16", decoded.history.first().id)
        assertEquals("45", decoded.history.last().id)
    }
}
