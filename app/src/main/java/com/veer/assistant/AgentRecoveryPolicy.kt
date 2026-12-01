package com.veer.assistant

/**
 * Conservative recovery decisions for one agent task.
 *
 * Only explicitly classified transient provider-decision failures may be
 * retried, and only within the configured attempt budget. Tool execution is
 * never automatically replayed: a later attempt requires fresh orchestration
 * and fresh exact-action approval for any side effect.
 */
object AgentRecoveryPolicy {
    fun shouldRetryProvider(
        failure: AgentProviderException,
        completedAttempts: Int,
        maxAttempts: Int
    ): Boolean {
        require(completedAttempts >= 1) { "completedAttempts must be positive" }
        require(maxAttempts >= 1) { "maxAttempts must be positive" }
        return failure.retryable && completedAttempts < maxAttempts
    }

    /**
     * Bounded exponential backoff with jitter for transient provider failures.
     * completedAttempts=1 produces the first retry delay.
     */
    fun retryDelayMillis(
        completedAttempts: Int,
        baseDelayMillis: Long = 1_000L,
        maxDelayMillis: Long = 4_000L,
        jitterRatio: Double = 0.20,
        randomUnit: Double = 0.5
    ): Long {
        require(completedAttempts >= 1) { "completedAttempts must be positive" }
        require(baseDelayMillis > 0L) { "baseDelayMillis must be positive" }
        require(maxDelayMillis >= baseDelayMillis) { "maxDelayMillis must be at least the base delay" }
        require(jitterRatio in 0.0..1.0) { "jitterRatio must be between zero and one" }
        require(randomUnit in 0.0..1.0) { "randomUnit must be between zero and one" }

        var delay = baseDelayMillis
        repeat((completedAttempts - 1).coerceAtMost(62)) {
            delay = if (delay > maxDelayMillis / 2L) maxDelayMillis
            else (delay * 2L).coerceAtMost(maxDelayMillis)
        }
        val jitter = (delay.toDouble() * jitterRatio * (randomUnit * 2.0 - 1.0)).toLong()
        return (delay + jitter).coerceIn(0L, maxDelayMillis)
    }

    /** A remote tool may have succeeded even when its response was lost. */
    fun shouldAutomaticallyRetryTool(): Boolean = false
}
