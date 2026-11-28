package com.veer.assistant

/**
 * Persistent rolling-window request guard for VEER's selected free providers.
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

internal interface VeerQuotaStore {
    fun load(provider: AiProvider): List<Long>
    fun save(provider: AiProvider, timestamps: List<Long>)
}

internal class MemoryVeerQuotaStore : VeerQuotaStore {
    private val values = mutableMapOf<AiProvider, List<Long>>()
    @Synchronized override fun load(provider: AiProvider): List<Long> = values[provider].orEmpty()
    @Synchronized override fun save(provider: AiProvider, timestamps: List<Long>) { values[provider] = timestamps.toList() }
}

/** Persists only request timestamps; API keys and prompt content are never written here. */
internal class SharedPreferencesVeerQuotaStore(
    private val preferences: android.content.SharedPreferences
) : VeerQuotaStore {
    override fun load(provider: AiProvider): List<Long> {
        val raw = preferences.getString("free_quota_${provider.name}", null) ?: return emptyList()
        return try {
            val array = org.json.JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                array.optLong(index, -1L).takeIf { it >= 0L }
            }
        } catch (_: Exception) { emptyList() }
    }

    override fun save(provider: AiProvider, timestamps: List<Long>) {
        preferences.edit().putString(
            "free_quota_${provider.name}",
            org.json.JSONArray(timestamps).toString()
        ).apply()
    }
}

internal class VeerFreeProviderQuota(
    private val clock: () -> Long = System::currentTimeMillis,
    private val store: VeerQuotaStore = MemoryVeerQuotaStore()
) {
    private val attempts = mutableMapOf<AiProvider, MutableList<Long>>()

    private fun window(provider: AiProvider, now: Long): MutableList<Long> {
        val values = attempts.getOrPut(provider) { store.load(provider).toMutableList() }
        val removed = values.removeAll { it <= now - 86_400_000L }
        if (removed) store.save(provider, values)
        return values
    }

    @Synchronized
    fun tryAcquire(provider: AiProvider): Boolean {
        val limit = VeerFreeProviderPolicy.limit(provider) ?: return false
        val now = clock()
        val window = window(provider, now)
        val minuteCount = window.count { it > now - 60_000L }
        if (minuteCount >= limit.requestsPerMinute || window.size >= limit.requestsPerDay) return false
        window.add(now)
        store.save(provider, window)
        return true
    }

    @Synchronized
    fun hasCapacity(provider: AiProvider): Boolean {
        val limit = VeerFreeProviderPolicy.limit(provider) ?: return false
        val now = clock()
        val window = window(provider, now)
        return window.count { it > now - 60_000L } < limit.requestsPerMinute &&
            window.size < limit.requestsPerDay
    }
}

internal class VeerQuotaLimitedGateway(
    private val delegate: ModelGateway,
    private val quota: VeerFreeProviderQuota
) : ModelGateway {
    override fun isAvailable(provider: AiProvider): Boolean =
        (VeerFreeProviderPolicy.limit(provider) == null || quota.hasCapacity(provider)) &&
            delegate.isAvailable(provider)

    override fun decide(provider: AiProvider, turn: AgentTurn): AgentDecision {
        if (VeerFreeProviderPolicy.limit(provider) != null && !quota.tryAcquire(provider)) {
            throw AgentProviderException("VEER local free-tier safety limit reached for $provider.", retryable = true)
        }
        return delegate.decide(provider, turn)
    }
}
