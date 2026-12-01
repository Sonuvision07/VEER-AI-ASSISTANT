package com.veer.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTaskCheckpointCodecTest {
    @Test fun roundTripsLifecycleOnlyCheckpoints() {
        val source = listOf(
            AgentTaskSnapshot("task-1", AgentTaskStatus.RUNNING, 10L, 20L, "Interrupted by process restart"),
            AgentTaskSnapshot("task-2", AgentTaskStatus.WAITING_APPROVAL, 30L, 40L, "Approval required")
        )

        assertEquals(source, AgentTaskCheckpointCodec.decode(AgentTaskCheckpointCodec.encode(source)))
    }

    @Test fun malformedOrUnknownVersionsAreRejected() {
        assertTrue(AgentTaskCheckpointCodec.decode("unknown\nvalue").isEmpty())
        assertTrue(AgentTaskCheckpointCodec.decode("VEER_TASKS_V1\nnot-a-valid-record").isEmpty())
        assertTrue(AgentTaskCheckpointCodec.decode(null).isEmpty())
    }

    @Test fun duplicateIdsAndInvalidTimestampsAreIgnored() {
        val valid = AgentTaskSnapshot("same-id", AgentTaskStatus.QUEUED, 1L, 2L)
        val invalid = AgentTaskSnapshot("bad-time", AgentTaskStatus.RUNNING, 5L, 4L)
        val encoded = AgentTaskCheckpointCodec.encode(listOf(valid, invalid, valid))

        assertEquals(listOf(valid), AgentTaskCheckpointCodec.decode(encoded))
    }

    @Test fun onlyNewestFiftySnapshotsAreKept() {
        val snapshots = (0..60).map {
            AgentTaskSnapshot("task-$it", AgentTaskStatus.COMPLETED, it.toLong(), it.toLong())
        }

        val decoded = AgentTaskCheckpointCodec.decode(AgentTaskCheckpointCodec.encode(snapshots))

        assertEquals(50, decoded.size)
        assertEquals("task-11", decoded.first().taskId)
        assertEquals("task-60", decoded.last().taskId)
    }
}
