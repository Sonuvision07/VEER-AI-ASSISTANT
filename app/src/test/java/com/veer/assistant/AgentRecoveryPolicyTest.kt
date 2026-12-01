package com.veer.assistant

import org.junit.Assert.*
import org.junit.Test

class AgentRecoveryPolicyTest {
    @Test fun retriesOnlyExplicitTransientProviderFailureWithinBudget() {
        val transient = AgentProviderException("temporary", retryable = true)
        assertTrue(AgentRecoveryPolicy.shouldRetryProvider(transient, 1, 2))
        assertFalse(AgentRecoveryPolicy.shouldRetryProvider(transient, 2, 2))
    }

    @Test fun neverRetriesPermanentProviderFailure() {
        val permanent = AgentProviderException("invalid credentials", retryable = false)
        assertFalse(AgentRecoveryPolicy.shouldRetryProvider(permanent, 1, 3))
    }

    @Test fun rejectsInvalidAttemptBudgets() {
        try {
            AgentRecoveryPolicy.shouldRetryProvider(
                AgentProviderException("temporary", true), 0, 2
            )
            fail("expected invalid completed attempts")
        } catch (_: IllegalArgumentException) { }

        try {
            AgentRecoveryPolicy.shouldRetryProvider(
                AgentProviderException("temporary", true), 1, 0
            )
            fail("expected invalid max attempts")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun exponentialBackoffGrowsAndCapsAtConfiguredMaximum() {
        assertEquals(1_000L, AgentRecoveryPolicy.retryDelayMillis(1, jitterRatio = 0.0))
        assertEquals(2_000L, AgentRecoveryPolicy.retryDelayMillis(2, jitterRatio = 0.0))
        assertEquals(4_000L, AgentRecoveryPolicy.retryDelayMillis(3, jitterRatio = 0.0))
        assertEquals(4_000L, AgentRecoveryPolicy.retryDelayMillis(8, jitterRatio = 0.0))
    }

    @Test fun retryBackoffJitterStaysWithinExpectedBounds() {
        assertEquals(800L, AgentRecoveryPolicy.retryDelayMillis(1, randomUnit = 0.0))
        assertEquals(1_000L, AgentRecoveryPolicy.retryDelayMillis(1, randomUnit = 0.5))
        assertEquals(1_200L, AgentRecoveryPolicy.retryDelayMillis(1, randomUnit = 1.0))
    }

    @Test fun rejectsInvalidBackoffInputs() {
        assertThrows(IllegalArgumentException::class.java) {
            AgentRecoveryPolicy.retryDelayMillis(0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AgentRecoveryPolicy.retryDelayMillis(1, baseDelayMillis = 2_000L, maxDelayMillis = 1_000L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AgentRecoveryPolicy.retryDelayMillis(1, randomUnit = 1.1)
        }
    }

    @Test fun neverAutomaticallyReplaysToolCalls() {
        assertFalse(AgentRecoveryPolicy.shouldAutomaticallyRetryTool())
    }
}
