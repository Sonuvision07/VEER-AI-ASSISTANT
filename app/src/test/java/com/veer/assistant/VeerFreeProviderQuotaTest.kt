package com.veer.assistant

import org.junit.Assert.*
import org.junit.Test

class VeerFreeProviderQuotaTest {
    @Test fun defaultOrderUsesOnlySelectedFreeProviders() {
        assertEquals(listOf(AiProvider.GEMINI, AiProvider.LLAMA, AiProvider.OPENROUTER), VeerFreeProviderPolicy.defaultOrder)
        assertTrue(VeerFreeProviderPolicy.defaultOrder.none { it == AiProvider.OPENAI || it == AiProvider.ANTHROPIC || it == AiProvider.GROK || it == AiProvider.MUSE })
    }

    @Test fun providerSelectionKeepsFallbackWithinFreeProviders() {
        assertEquals(listOf(AiProvider.OPENROUTER, AiProvider.GEMINI, AiProvider.LLAMA), VeerFreeProviderPolicy.orderForSelection("OPENROUTER"))
        assertEquals(listOf(AiProvider.LLAMA, AiProvider.OPENROUTER, AiProvider.GEMINI), VeerFreeProviderPolicy.orderForSelection("GROQ"))
    }

    @Test fun quotaEnforcesMinuteWindowAndResetsAfterWindow() {
        var now = 1_000_000L
        val quota = VeerFreeProviderQuota(clock = { now })
        repeat(8) { assertTrue(quota.tryAcquire(AiProvider.GEMINI)) }
        assertFalse(quota.tryAcquire(AiProvider.GEMINI))
        now += 60_001L
        assertTrue(quota.tryAcquire(AiProvider.GEMINI))
    }

    @Test fun quotaEnforcesDailyWindow() {
        var now = 1_000_000L
        val quota = VeerFreeProviderQuota(clock = { now })
        repeat(3) { batch ->
            repeat(15) { assertTrue(quota.tryAcquire(AiProvider.OPENROUTER)) }
            if (batch < 2) now += 60_001L
        }
        assertFalse(quota.tryAcquire(AiProvider.OPENROUTER))
        now += 86_400_001L
        assertTrue(quota.tryAcquire(AiProvider.OPENROUTER))
    }

    @Test fun quotaUsageIsSharedAcrossInstancesWhenStoreIsShared() {
        var now = 1_000_000L
        val store = MemoryVeerQuotaStore()
        val first = VeerFreeProviderQuota({ now }, store)
        repeat(18) { assertTrue(first.tryAcquire(AiProvider.OPENROUTER)) }
        val afterRestart = VeerFreeProviderQuota({ now }, store)
        assertFalse(afterRestart.tryAcquire(AiProvider.OPENROUTER))
    }

    @Test fun unsupportedPaidProviderIsNeverAdmittedByFreeQuota() {
        assertFalse(VeerFreeProviderQuota().tryAcquire(AiProvider.OPENAI))
    }
}
