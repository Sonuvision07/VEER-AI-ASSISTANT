package com.veer.assistant

/**
 * Conservative per-process request guard for VEER's selected free providers.
 * Vendor quotas vary by account/model and remain authoritative; HTTP 429 handling
 * and provider fallback are still required.
 */
internal object VeerFreeProviderPolicy {
    val defaultOrder = listOf(AiProvider.GEMINI, AiProvider.LLAMA, AiProvider.OPENROUTER)

    fun orderForSelection(selection: String): List<AiProvider> = when (selection) {
        "GEMINI" -> listOf(AiProvider.GEMINI, AiProvider.LLAMA, AiProvider.OPENROUTER)
        "LLAMA", "GROQ" -> listOf(AiProvider.LLAMA, AiProvider.OPENROUTER, AiProvider.GEMINI)
        "OPENROUTER" -> listOf(AiProvider.OPENROUTER, AiProvider.GEMINI, AiProvider.LLAMA)
        else -> defaultOrder
    }

    internal data class Limit(val requestsPerMinute: Int, val requestsPerDay: Int)

    // Local safety ceilings intentionally sit below commonly published free-tier limits.
    // Gemini limits are account/model-specific and are not represented as vendor guarantees.
    fun limit(provider: AiProvider): Limit? = when (provider) {
        AiProvider.GEMINI -> Limit(8, 80)
        AiProvider.LLAMA -> Limit(25, 900)
        AiProvider.OPENROUTER -> Limit(18, 45)
        else -> null
    }
}

internal class VeerFreeProviderQuota(
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val attempts = mutableMapOf<AiProvider, MutableList<Long>>()

    @Synchronized
    fun tryAcquire(provider: AiProvider): Boolean {
        val limit = VeerFreeProviderPolicy.limit(provider) ?: return false
        val now = clock()
        val window = attempts.getOrPut(provider) { mutableListOf() }
        window.removeAll { it < now - 86_400_000L }
        val minuteCount = window.count { it >= now - 60_000L }
        if (minuteCount >= limit.requestsPerMinute || window.size >= limit.requestsPerDay) return false
        window.add(now)
        return true
    }

    @Synchronized
    fun hasCapacity(provider: AiProvider): Boolean {
        val limit = VeerFreeProviderPolicy.limit(provider) ?: return false
        val now = clock()
        val window = attempts.getOrPut(provider) { mutableListOf() }
        window.removeAll { it < now - 86_400_000L }
        return window.count { it >= now - 60_000L } < limit.requestsPerMinute &&
            window.size < limit.requestsPerDay
    }
}

internal class VeerQuotaLimitedGateway(
    private val delegate: ModelGateway,
    private val quota: VeerFreeProviderQuota
) : ModelGateway {
    override fun isAvailable(provider: AiProvider): Boolean =
        quota.hasCapacity(provider) && delegate.isAvailable(provider)

    override fun decide(provider: AiProvider, turn: AgentTurn): AgentDecision {
        if (!quota.tryAcquire(provider)) {
            throw AgentProviderException("VEER local free-tier safety limit reached for $provider.", retryable = true)
        }
        return delegate.decide(provider, turn)
    }
}
