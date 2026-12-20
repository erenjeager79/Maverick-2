package com.fluxengine.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §09 adaptive behavior: conservative start, evidence-based increases with
 * revert, backoff on throttle/storage, cooldowns, small-download guard and
 * slow-tail convergence. Fully deterministic (no timing, no network).
 */
class AdaptiveControllerTest {

    private fun stats(
        bytes: Long = 1_000_000,
        elapsedMs: Long = 1_000,
        remaining: Long = 100L * 1024 * 1024,
        active: Int = 2,
        throttle: Int = 0,
        storageBusyMs: Long = 0,
    ) = AdaptiveController.WindowStats(
        usefulBytes = bytes, elapsedMs = elapsedMs, remainingBytes = remaining,
        workersActive = active, throttleEvents = throttle,
        storageBusyMs = storageBusyMs,
    )

    @Test
    fun `conservative initial count clamped to bounds`() {
        assertEquals(2, AdaptiveController(initialWorkers = 2).workers)
        assertEquals(
            4,
            AdaptiveController(minWorkers = 1, maxWorkers = 4, initialWorkers = 9).workers,
        )
    }

    @Test
    fun `small downloads never experiment`() {
        val c = AdaptiveController(smallDownloadBytes = 8L * 1024 * 1024)
        repeat(20) { i ->
            val d = c.onWindow(stats(remaining = 1024 * 1024L + i))
            assertTrue("window $i must hold: $d", d is AdaptiveController.Decision.Hold)
        }
        assertEquals(2, c.workers)
    }

    @Test
    fun `increase needs a steady streak then starts a plus-one trial`() {
        val c = AdaptiveController(stableWindowsBeforeTrial = 2)
        assertTrue(c.onWindow(stats()) is AdaptiveController.Decision.Hold)
        val d = c.onWindow(stats())
        assertTrue("expected trial, got $d", d is AdaptiveController.Decision.SetWorkers)
        val sd = d as AdaptiveController.Decision.SetWorkers
        assertEquals(3, sd.workers)
        assertEquals(3, c.workers)
        assertTrue(sd.reason.startsWith("trial"))
    }

    @Test
    fun `trial with real improvement is accepted and can continue`() {
        val c = AdaptiveController(stableWindowsBeforeTrial = 1, improveMargin = 0.12)
        c.onWindow(stats(bytes = 1_000_000)) // baseline + trial to 3
        assertEquals(3, c.workers)
        c.onWindow(stats(bytes = 1_000_000)) // neutral: still judging
        assertEquals(3, c.workers)
        // +30% useful throughput → accepted (Hold), cooldown engages.
        assertTrue(c.onWindow(stats(bytes = 1_300_000)) is AdaptiveController.Decision.Hold)
        assertEquals(3, c.workers)
        // Cooldown windows hold before the next trial.
        assertTrue(c.onWindow(stats(bytes = 1_300_000)) is AdaptiveController.Decision.Hold)
        assertTrue(c.onWindow(stats(bytes = 1_300_000)) is AdaptiveController.Decision.Hold)
        val next = c.onWindow(stats(bytes = 1_300_000))
        assertTrue(
            "expected next trial, got $next",
            next is AdaptiveController.Decision.SetWorkers && next.workers == 4,
        )
    }

    @Test
    fun `trial that regresses reverts to the previous count`() {
        val c = AdaptiveController(stableWindowsBeforeTrial = 1)
        c.onWindow(stats(bytes = 1_000_000)) // trial → 3
        assertEquals(3, c.workers)
        c.onWindow(stats(bytes = 1_000_000)) // neutral judging window
        val d = c.onWindow(stats(bytes = 800_000)) // -20% → revert
        assertTrue("got $d", d is AdaptiveController.Decision.SetWorkers)
        val sd = d as AdaptiveController.Decision.SetWorkers
        assertEquals(2, sd.workers)
        assertEquals(2, c.workers)
        assertEquals("trial-reverted", sd.reason)
    }

    @Test
    fun `trial without proof within the window budget reverts`() {
        val c = AdaptiveController(stableWindowsBeforeTrial = 1, trialMaxWindows = 3)
        c.onWindow(stats(bytes = 1_000_000)) // trial → 3
        // Neutral windows: within both margins, but never proving improvement.
        repeat(3) {
            assertTrue(c.onWindow(stats(bytes = 1_010_000)) is AdaptiveController.Decision.Hold)
        }
        val d = c.onWindow(stats(bytes = 1_010_000))
        assertTrue(
            "expected revert, got $d",
            d is AdaptiveController.Decision.SetWorkers && d.workers == 2,
        )
    }

    @Test
    fun `server throttling backs off immediately and cools down`() {
        val c = AdaptiveController(cooldownWindows = 2)
        assertEquals(2, c.workers)
        val d = c.onWindow(stats(throttle = 3))
        assertTrue("got $d", d is AdaptiveController.Decision.SetWorkers)
        val sd = d as AdaptiveController.Decision.SetWorkers
        assertEquals(1, sd.workers)
        assertEquals("server-throttle x3", sd.reason)
        // Cooldown: further windows hold even without throttle.
        assertTrue(c.onWindow(stats()) is AdaptiveController.Decision.Hold)
        assertTrue(c.onWindow(stats()) is AdaptiveController.Decision.Hold)
        // At the floor, throttle never goes below minWorkers.
        val floor = c.onWindow(stats(throttle = 1))
        assertTrue(floor is AdaptiveController.Decision.Hold)
        assertEquals(1, c.workers)
    }

    @Test
    fun `storage bottleneck reduces writers`() {
        val c = AdaptiveController(storageBusyRatio = 0.40)
        val d = c.onWindow(stats(elapsedMs = 1_000, storageBusyMs = 600))
        assertTrue("got $d", d is AdaptiveController.Decision.SetWorkers)
        val sd = d as AdaptiveController.Decision.SetWorkers
        assertEquals(1, sd.workers)
        assertEquals("storage-bottleneck", sd.reason)
    }

    @Test
    fun `never exceeds max workers no matter how many trials pass`() {
        val c = AdaptiveController(maxWorkers = 3, stableWindowsBeforeTrial = 1)
        repeat(50) { i ->
            // Strictly improving throughput: every trial proves itself.
            c.onWindow(stats(bytes = 1_000_000L * (i + 1)))
        }
        assertTrue("workers=${c.workers}", c.workers <= 3)
        assertEquals(3, c.workers)
    }

    @Test
    fun `slow tail converges to the minimum`() {
        val c = AdaptiveController(
            stableWindowsBeforeTrial = 1, tailBytes = 512L * 1024,
        )
        c.onWindow(stats())
        assertEquals(3, c.workers) // trial started
        val d = c.onWindow(stats(remaining = 100L * 1024))
        assertTrue("got $d", d is AdaptiveController.Decision.SetWorkers)
        val sd = d as AdaptiveController.Decision.SetWorkers
        assertEquals(1, sd.workers)
        assertEquals("slow-tail", sd.reason)
        // Stays at the floor afterwards.
        assertTrue(
            c.onWindow(stats(remaining = 50L * 1024)) is AdaptiveController.Decision.Hold,
        )
    }

    @Test
    fun `zero elapsed window is ignored`() {
        val c = AdaptiveController()
        assertTrue(c.onWindow(stats(elapsedMs = 0)) is AdaptiveController.Decision.Hold)
        assertEquals(2, c.workers)
    }

    @Test
    fun `throttle during a trial drops the trial instead of judging it`() {
        val c = AdaptiveController(stableWindowsBeforeTrial = 1)
        c.onWindow(stats()) // trial → 3
        assertEquals(3, c.workers)
        val d = c.onWindow(stats(throttle = 1))
        assertTrue("got $d", d is AdaptiveController.Decision.SetWorkers)
        val sd = d as AdaptiveController.Decision.SetWorkers
        assertEquals(2, sd.workers)
        assertEquals("server-throttle x1", sd.reason)
    }

    @Test
    fun `fixed floor of one worker holds under sustained pressure`() {
        val c = AdaptiveController(initialWorkers = 1, minWorkers = 1)
        repeat(5) { c.onWindow(stats(throttle = 2)) }
        assertEquals(1, c.workers)
    }

    @Test
    fun `decisions are deterministic for identical histories`() {
        fun history(): List<AdaptiveController.Decision> {
            val c = AdaptiveController(stableWindowsBeforeTrial = 2)
            val seq = listOf(
                stats(bytes = 900_000), stats(bytes = 950_000),
                stats(bytes = 1_000_000), stats(bytes = 1_400_000),
                stats(bytes = 1_450_000), stats(throttle = 1),
                stats(bytes = 1_200_000), stats(bytes = 1_300_000),
            )
            return seq.map { c.onWindow(it) }
        }
        assertEquals(history(), history())
    }
}
