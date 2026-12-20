package com.fluxengine.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §12 FLUX LEARN guardrails — every rule from the spec is a test here:
 * filtering, minimum samples, confidence, expiry, regression+rollback,
 * transport auto-selection, and "no signed URLs in profiles".
 */
class LearningTest {

    private var clock = 1_000_000L
    private fun core(
        minObs: Int = 3,
        minPayload: Long = 256 * 1024,
        minElapsed: Long = 1_000,
    ) = LearningCore(
        now = { clock },
        minObservations = minObs,
        minPayloadBytes = minPayload,
        minElapsedMs = minElapsed,
    )

    private fun key(
        host: String = "cdn.example.com",
        transport: String = "okhttp",
        size: String = "m",
        net: String = "wifi",
    ) = ProfileKey(host, size, net, transport)

    private fun sample(
        k: ProfileKey = key(),
        bytes: Long = 8L * 1024 * 1024,
        elapsedMs: Long = 4_000,
        workers: Int = 4,
        rangeBytes: Long = 262_144,
        initLatency: Long = 120,
        completed: Boolean = true,
        throttled: Boolean = false,
        rangesOk: Boolean = true,
        at: Long = clock,
    ) = TransferSample(
        key = k, payloadBytes = bytes, elapsedMs = elapsedMs, workers = workers,
        rangeBytes = rangeBytes, initLatencyMs = initLatency,
        completed = completed, throttled = throttled,
        rangeReliability = rangesOk, observedAtMs = at,
    )

    private fun LearningCore.learn(n: Int, s: TransferSample = sample()): Int {
        var ok = 0
        repeat(n) { i ->
            if (record(s.copy(observedAtMs = clock + i)) == LearningCore.Filter.OK) ok++
        }
        return ok
    }

    // ---------- §12 guardrails: what NOT to learn ----------

    @Test
    fun `failed or cancelled transfers are never learned`() {
        val c = core()
        assertEquals(
            LearningCore.Filter.NOT_COMPLETED,
            c.record(sample(completed = false)),
        )
        assertNull(c.recommend(key()))
        // but the failure signal is remembered
        assertEquals(1.0, c.profile(key())!!.failureRate, 0.001)
    }

    @Test
    fun `speed-limited transfers are never learned`() {
        val c = core()
        assertEquals(
            LearningCore.Filter.THROTTLED,
            c.record(sample(throttled = true)),
        )
        assertNull(c.recommend(key()))
    }

    @Test
    fun `tiny or extremely short transfers are never learned`() {
        val c = core(minPayload = 256 * 1024, minElapsed = 1_000)
        assertEquals(
            LearningCore.Filter.TOO_SMALL,
            c.record(sample(bytes = 10 * 1024)),
        )
        assertEquals(
            LearningCore.Filter.TOO_SHORT,
            c.record(sample(elapsedMs = 500)),
        )
        assertNull(c.recommend(key()))
    }

    @Test
    fun `unreliable ranges are not learned as throughput`() {
        val c = core()
        assertEquals(
            LearningCore.Filter.BAD_RANGES,
            c.record(sample(rangesOk = false)),
        )
        assertNull(c.recommend(key()))
        // ...but reliability signal moved down
        assertTrue(c.profile(key())!!.rangeReliability < 1.0)
    }

    // ---------- confidence + minimum samples ----------

    @Test
    fun `recommendation requires minimum observations and confidence`() {
        val c = core(minObs = 3)
        c.learn(2)
        assertNull("below min observations", c.recommend(key()))
        c.learn(1)
        val rec = c.recommend(key())
        assertNotNull("3 observations must recommend", rec)
        assertTrue(rec!!.confidence >= 0.5)
        assertEquals(4, rec.workers) // learned from sample workers
    }

    @Test
    fun `expired profiles stop recommending and are swept`() {
        val c = core()
        c.learn(5)
        assertNotNull(c.recommend(key()))
        // Advance past both the decay window and the last update, so the
        // profile is strictly older than EXPIRY_MS (sweep cutoff).
        clock += LearningCore.EXPIRY_MS + 11L * 24 * 3600 * 1000
        assertNull("expired profile must not recommend", c.recommend(key()))
        assertEquals(1, c.sweepExpired())
        assertNull(c.profile(key()))
    }

    @Test
    fun `confidence decays with age before expiry`() {
        val c = core()
        c.learn(5)
        val fresh = c.profile(key())!!.confidence(clock, 3)
        clock += 25L * 24 * 3600 * 1000 // inside the decay window
        val aged = c.profile(key())!!.confidence(clock, 3)
        assertTrue("decay must reduce confidence ($fresh → $aged)", aged < fresh)
        assertTrue("still some confidence in window", aged > 0.0)
    }

    // ---------- regression + rollback ----------

    @Test
    fun `regression streak triggers rollback to last good workers`() {
        val c = core()
        // healthy baseline at workers=4 (fast: 2 MiB/s)
        repeat(4) {
            c.record(sample(workers = 4, bytes = 8L shl 20, elapsedMs = 4_000, at = clock + it))
        }
        assertEquals(4, c.profile(key())!!.recommendedWorkers)
        // A good sample at workers=8 (equal to EMA → healthy, lastGood=8)
        // while argmax stays at workers=4 (tie → first key wins) — so the
        // rollback assertion below can only pass via real rollback.
        c.record(sample(workers = 8, bytes = 8L shl 20, elapsedMs = 4_000, at = clock + 10))
        // two badly regressed samples (<70% of EMA)
        c.record(sample(workers = 8, bytes = 8L shl 20, elapsedMs = 20_000, at = clock + 20))
        c.record(sample(workers = 8, bytes = 8L shl 20, elapsedMs = 22_000, at = clock + 30))
        val p = c.profile(key())!!
        assertEquals("rollback restores last good workers", 8, p.recommendedWorkers)
        assertEquals(0, p.regressionStreak)
        // confidence cooled to the minimum-observation floor
        assertTrue(p.observations <= 3)
    }

    @Test
    fun `single slow sample does not roll back`() {
        val c = core()
        c.learn(4)
        c.record(sample(workers = 4, bytes = 8L shl 20, elapsedMs = 20_000, at = clock + 5))
        val p = c.profile(key())!!
        assertEquals("one bad sample only starts a streak", 1, p.regressionStreak)
        assertTrue("no rollback: observations keep growing", p.observations >= 5)
        assertEquals("recommendation unchanged", 4, p.recommendedWorkers)
    }

    // ---------- transport auto-selection (§H) ----------

    @Test
    fun `transport switches only with confident samples on both sides`() {
        val c = core(minObs = 3)
        // only okhttp data → no switch (never switch on weak data)
        c.learn(4, sample(k = key(transport = "okhttp")))
        assertNull(c.recommendTransport("cdn.example.com", "m", "wifi", "okhttp"))

        // both sides confident, cronet clearly faster (+15%)
        val slow = sample(k = key(transport = "okhttp"), bytes = 4L shl 20, elapsedMs = 4_000)
        val fast = sample(k = key(transport = "cronet"), bytes = 4L shl 20, elapsedMs = 3_000)
        repeat(4) {
            c.record(slow.copy(observedAtMs = clock + it))
            c.record(fast.copy(observedAtMs = clock + it))
        }
        assertEquals(
            "cronet faster by 33% → recommend switch",
            "cronet",
            c.recommendTransport("cdn.example.com", "m", "wifi", "okhttp"),
        )
        // already on cronet → no churn
        assertNull(c.recommendTransport("cdn.example.com", "m", "wifi", "cronet"))
    }

    @Test
    fun `near-equal transports do not switch`() {
        val c = core(minObs = 3)
        val a = sample(k = key(transport = "okhttp"), bytes = 4L shl 20, elapsedMs = 4_000)
        val b = sample(k = key(transport = "cronet"), bytes = 4L shl 20, elapsedMs = 3_900)
        repeat(4) {
            c.record(a.copy(observedAtMs = clock + it))
            c.record(b.copy(observedAtMs = clock + it))
        }
        assertNull(
            c.recommendTransport("cdn.example.com", "m", "wifi", "okhttp"),
        )
    }

    @Test
    fun `preferredTransport aggregates only confident comparisons`() {
        val c = core(minObs = 3)
        assertNull("no data → null (keep default)", c.preferredTransport())
        // one-sided data must not decide
        c.learn(4, sample(k = key(transport = "cronet"), bytes = 4L shl 20, elapsedMs = 3_000))
        assertNull(c.preferredTransport())
        // both sides, cronet clearly faster → "cronet"
        val slow = sample(k = key(transport = "okhttp"), bytes = 4L shl 20, elapsedMs = 4_000)
        repeat(4) { c.record(slow.copy(observedAtMs = clock + it)) }
        assertEquals("cronet", c.preferredTransport())
    }

    // ---------- §12: no sensitive URLs ----------

    @Test
    fun `profile keys are hostnames only — signed URLs can never be stored`() {
        val ex = runCatching {
            ProfileKey("cdn.example.com/secret?token=abc", "m", "wifi", "okhttp")
        }.exceptionOrNull()
        assertNotNull("path/query in key must be rejected", ex)
        val c = core()
        c.learn(4)
        val stored = c.snapshot().single()
        assertFalse('/' in stored.key.hostname)
        assertFalse('?' in stored.key.hostname)
        assertFalse("token must not appear anywhere", "token" in stored.key.hostname)
    }

    // ---------- persistence round-trip ----------

    @Test
    fun `snapshot restore keeps recommendations stable`() {
        val c1 = core()
        c1.learn(5)
        val before = c1.recommend(key())

        val c2 = core()
        c2.restore(c1.snapshot())
        val after = c2.recommend(key())
        assertEquals(before, after)
    }

    // ---------- starting guidance shape ----------

    @Test
    fun `recommendation coerces workers into scheduler bounds`() {
        val c = core(minObs = 1)
        c.record(sample(workers = 99, bytes = 8L shl 20, elapsedMs = 2_000))
        val rec = c.recommend(key())
        assertNotNull(rec)
        assertTrue(rec!!.workers in 1..16)
    }

    @Test
    fun `init latency is remembered only when known`() {
        val c = core()
        c.learn(4, sample(initLatency = 0))
        assertEquals(0.0, c.profile(key())!!.initLatencyEmaMs, 0.01)
        c.record(sample(initLatency = 200, at = clock + 9))
        assertTrue(c.profile(key())!!.initLatencyEmaMs > 0)
    }
}
