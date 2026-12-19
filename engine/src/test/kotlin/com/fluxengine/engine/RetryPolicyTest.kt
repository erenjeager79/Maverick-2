package com.fluxengine.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** §11 bounded retry budgets, exponential backoff, jitter, Retry-After. */
class RetryPolicyTest {

    private val policy = RetryPolicy(
        maxRetries = 5, baseDelayMs = 1_000, maxDelayMs = 60_000,
        random = Random(7),
    )

    @Test
    fun `budget bounds the number of retries`() {
        assertTrue(policy.shouldRetry(0))
        assertTrue(policy.shouldRetry(4))
        assertFalse(policy.shouldRetry(5))
        assertFalse(policy.shouldRetry(500))
    }

    @Test
    fun `backoff grows exponentially and caps`() {
        // With full jitter the value is in [exp/2, exp].
        for (attempt in 0..3) {
            val d = policy.delayMs(attempt)
            val exp = (1_000L shl attempt).coerceAtMost(60_000L)
            assertTrue("attempt=$attempt d=$d too small", d >= exp / 2)
            assertTrue("attempt=$attempt d=$d too big", d <= exp)
        }
        // Deep attempts stay capped (no overflow, no storm).
        repeat(10) {
            val d = policy.delayMs(40)
            assertTrue(d in 30_000L..60_000L)
        }
    }

    @Test
    fun `retry-after overrides backoff and is clamped to one hour`() {
        assertEqualsish(5_000L, policy.delayMs(0, retryAfterSeconds = 5))
        // Server says 10 minutes: honored (authoritative), still bounded.
        val tenMin = policy.delayMs(0, retryAfterSeconds = 600)
        assertTrue(tenMin == 600_000L)
        // Absurd server value clamped to 1 h.
        val absurd = policy.delayMs(0, retryAfterSeconds = 999_999)
        assertTrue(absurd == 3_600_000L)
        // Negative/garbage Retry-After falls back to local schedule.
        val fallback = policy.delayMs(0, retryAfterSeconds = -1)
        assertTrue(fallback in 500L..1_000L)
    }

    @Test
    fun `next retry timestamp composes now plus delay`() {
        val now = 1_000_000L
        val at = policy.nextRetryAtMs(now, 0, retryAfterSeconds = 3)
        assertTrue(at == now + 3_000L)
    }

    private fun assertEqualsish(expected: Long, actual: Long) {
        assertTrue("expected=$expected actual=$actual", expected == actual)
    }
}
