package com.veer.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class AgentTaskRecoveryPolicyTest {
    private fun snapshot(status: AgentTaskStatus) = AgentTaskSnapshot(
        taskId = "task-1",
        status = status,
        createdAtMillis = 10L,
        updatedAtMillis = 20L
    )

    @Test fun queuedAndRunningTasksRequireUserConfirmationAfterRestart() {
        assertEquals(
            AgentTaskRecoveryAction.ASK_USER_TO_RECONFIRM_RESUME,
            AgentTaskRecoveryPolicy.decide(snapshot(AgentTaskStatus.QUEUED))
        )
        assertEquals(
            AgentTaskRecoveryAction.ASK_USER_TO_RECONFIRM_RESUME,
            AgentTaskRecoveryPolicy.decide(snapshot(AgentTaskStatus.RUNNING))
        )
    }

    @Test fun approvalMustBeGrantedAgainAfterRestart() {
        assertEquals(
            AgentTaskRecoveryAction.REQUIRE_FRESH_APPROVAL,
            AgentTaskRecoveryPolicy.decide(snapshot(AgentTaskStatus.WAITING_APPROVAL))
        )
    }

    @Test fun terminalTasksAreNeverResumed() {
        assertEquals(
            AgentTaskRecoveryAction.IGNORE_TERMINAL,
            AgentTaskRecoveryPolicy.decide(snapshot(AgentTaskStatus.COMPLETED))
        )
        assertEquals(
            AgentTaskRecoveryAction.IGNORE_TERMINAL,
            AgentTaskRecoveryPolicy.decide(snapshot(AgentTaskStatus.CANCELLED))
        )
        assertEquals(
            AgentTaskRecoveryAction.SHOW_FAILURE,
            AgentTaskRecoveryPolicy.decide(snapshot(AgentTaskStatus.FAILED))
        )
    }
}
