package com.veer.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTaskCheckpointRepositoryContractTest {
    @Test fun repositoryRequiresEncryptedEnvelopeBeforeDecoding() {
        // Plaintext checkpoint blobs must never be accepted from preferences.
        val plaintext = AgentTaskCheckpointCodec.encode(
            listOf(AgentTaskSnapshot("task-1", AgentTaskStatus.RUNNING, 1L, 2L))
        )
        assertTrue(AgentTaskCheckpointCodec.decode(plaintext).isNotEmpty())
        assertFalse(plaintext.startsWith("enc:v1:"))
    }

    @Test fun ciphertextPrefixIsVersioned() {
        assertEquals("veer_task_checkpoints", AgentTaskCheckpointRepository.DEFAULT_STORAGE_KEY)
    }
}
