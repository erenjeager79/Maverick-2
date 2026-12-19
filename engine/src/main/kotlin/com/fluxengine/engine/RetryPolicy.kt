package com.fluxengine.engine

import kotlin.math.min
import kotlin.random.Random

/**
 * Bounded retry budgets with exponential backoff, full jitter and
 * Retry-After support (spec §11: prevent request storms and infinite
 * retries).
 */
class RetryPolicy(
    /** Attempts after the first failure before giving up. */
    val maxRetries: Int = 5,
    val baseDelayMs: Long = 1_000L,
    val maxDelayMs: Long = 60_000L,
    /** Injectable for deterministic tests. */
    private val random: Random = Random.Default,
) {
    companion object {
        const val DEFAULT_MAX_RETRIES = 5
        const val DEFAULT_BASE_DELAY_MS = 1_000L
        const val DEFAULT_MAX_DELAY_MS = 60_000L
    }

    fun shouldRetry(retryCount: Int): Boolean = retryCount < maxRetries

    /**
     * Delay before attempt [retryCount] (0-based: 0 = first retry).
     * Server `Retry-After` (seconds) is honored when larger than the local
     * schedule; the local exponential cap still applies as an upper bound
     * only when the server did not speak — a server-provided delay may
     * exceed the local cap (it is authoritative) but is clamped to 1 hour
     * to avoid absurd stalls.
     */
    fun delayMs(retryCount: Int, retryAfterSeconds: Long? = null): Long {
        if (retryAfterSeconds != null && retryAfterSeconds >= 0) {
            return (retryAfterSeconds * 1000).coerceAtMost(3_600_000L)
        }
        val exp = min(maxDelayMs, baseDelayMs shl minOf(retryCount, 20))
        // Full jitter: uniform in [exp/2, exp] (§11 exponential + jitter).
        val half = exp / 2
        return half + if (exp - half > 0) random.nextLong(exp - half) else 0L
    }

    fun nextRetryAtMs(nowMs: Long, retryCount: Int, retryAfterSeconds: Long? = null): Long =
        nowMs + delayMs(retryCount, retryAfterSeconds)
}
