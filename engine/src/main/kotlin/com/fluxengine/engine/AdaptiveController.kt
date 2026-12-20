package com.fluxengine.engine

/**
 * §09 FLUX ADAPTIVE — measurement-driven worker tuning.
 *
 * Principles implemented (all testable without a device):
 *  - conservative initialization (never starts hot),
 *  - rolling measurements with EMA smoothing,
 *  - **controlled** increases: +1 worker at a time as a *trial* that must
 *    prove a meaningful useful-throughput improvement or it is reverted
 *    (hysteresis),
 *  - automatic backoff on server throttling (429/503/Retry-After) and
 *    storage overload,
 *  - cooldowns between changes (no oscillation),
 *  - small downloads are never experimented on, and the slow tail of a
 *    large download converges to the minimum worker count.
 *
 * The controller is pure: it only sees [WindowStats] and returns
 * [Decision]s. The downloader applies them at segment boundaries (safe
 * rebalancing — a worker never loses its in-flight segment).
 */
class AdaptiveController(
    val minWorkers: Int = 1,
    val maxWorkers: Int = 16,
    initialWorkers: Int = 2,
    /** Below this remaining size, never experiment (§09). */
    val smallDownloadBytes: Long = 8L * 1024 * 1024,
    /** Remaining size under which the tail converges to [minWorkers]. */
    val tailBytes: Long = 512L * 1024,
    /** A trial keeps its new count only with >= +12% useful throughput. */
    private val improveMargin: Double = 0.12,
    /** A trial reverts when throughput drops by more than 5%. */
    private val declineMargin: Double = 0.05,
    /** Windows of steady state required before starting a trial. */
    private val stableWindowsBeforeTrial: Int = 2,
    /** Windows to wait after any change (hysteresis / cooldown). */
    private val cooldownWindows: Int = 2,
    /** A trial that proves nothing within this many windows reverts. */
    private val trialMaxWindows: Int = 3,
    /** Fraction of window time spent in storage writes = storage bottleneck. */
    private val storageBusyRatio: Double = 0.40,
    /** EMA weight of the newest sample. */
    private val smoothing: Double = 0.4,
) {
    init {
        require(minWorkers in 1..maxWorkers) { "min/max workers out of range" }
        require(initialWorkers in minWorkers..maxWorkers) {
            "initialWorkers out of range"
        }
    }

    /** One measurement window from the transfer loop. */
    data class WindowStats(
        /** Useful (payload) bytes committed during the window. */
        val usefulBytes: Long,
        val elapsedMs: Long,
        val remainingBytes: Long,
        val workersActive: Int,
        /** 429/503/Retry-After hits observed during the window. */
        val throttleEvents: Int = 0,
        /** Time the pool spent blocked in storage writes, ms. */
        val storageBusyMs: Long = 0,
    )

    sealed interface Decision {
        data class SetWorkers(val workers: Int, val reason: String) : Decision
        data object Hold : Decision
    }

    /** Current tuned target. The pool converges to it at segment bounds. */
    var workers: Int = initialWorkers.coerceIn(minWorkers, maxWorkers)
        private set

    private var emaBytesPerSec: Double = 0.0
    private var cooldownLeft: Int = 0
    private var stableWindows: Int = 0
    private var trial: Trial? = null

    private data class Trial(val from: Int, val to: Int, val baselineBps: Double)

    fun onWindow(stats: WindowStats): Decision {
        if (stats.elapsedMs <= 0) return Decision.Hold
        val bps = stats.usefulBytes * 1000.0 / stats.elapsedMs
        emaBytesPerSec =
            if (emaBytesPerSec <= 0.0) bps
            else emaBytesPerSec * (1 - smoothing) + bps * smoothing

        // 1) Server backpressure: back off immediately, drop any trial.
        if (stats.throttleEvents > 0) {
            trial = null
            stableWindows = 0
            cooldownLeft = cooldownWindows
            if (workers > minWorkers) {
                return set(workers - 1, "server-throttle x${stats.throttleEvents}")
            }
            return Decision.Hold
        }

        // 2) Storage bottleneck: fewer writers hammering the disk.
        val busyRatio = stats.storageBusyMs.toDouble() / stats.elapsedMs
        if (busyRatio > storageBusyRatio) {
            trial = null
            stableWindows = 0
            cooldownLeft = cooldownWindows
            if (workers > minWorkers) {
                return set(workers - 1, "storage-bottleneck")
            }
            return Decision.Hold
        }

        // 3) Slow tail: converge to the minimum count near completion —
        // takes precedence over any in-flight trial (nothing left to win).
        if (stats.remainingBytes in 0 until tailBytes && workers > minWorkers) {
            trial = null
            trialWindows = 0
            stableWindows = 0
            cooldownLeft = 0
            return set(minWorkers, "slow-tail")
        }

        // 4) Trial lifecycle (hysteresis): prove the increase or revert.
        trial?.let { t ->
            val windows = (trialWindows)
            return when {
                bps > t.baselineBps * (1 + improveMargin) -> {
                    trial = null
                    trialWindows = 0
                    cooldownLeft = cooldownWindows
                    stableWindows = 0
                    Decision.Hold // increase accepted at t.to
                }
                bps < t.baselineBps * (1 - declineMargin) || windows >= trialMaxWindows -> {
                    trial = null
                    trialWindows = 0
                    cooldownLeft = cooldownWindows
                    stableWindows = 0
                    set(t.from, "trial-reverted")
                }
                else -> {
                    trialWindows++
                    Decision.Hold // still judging
                }
            }
        }

        // 5) Cooldown between changes.
        if (cooldownLeft > 0) {
            cooldownLeft--
            return Decision.Hold
        }

        // 6) Never waste small downloads experimenting (§09).
        if (stats.remainingBytes < smallDownloadBytes) {
            return Decision.Hold
        }

        // 7) Controlled +1 trial after a steady window streak.
        stableWindows++
        if (stableWindows >= stableWindowsBeforeTrial && workers < maxWorkers) {
            stableWindows = 0
            val from = workers
            val to = workers + 1
            trial = Trial(from, to, emaBytesPerSec)
            trialWindows = 0
            return set(to, "trial+$to")
        }
        return Decision.Hold
    }

    private var trialWindows: Int = 0

    private fun set(target: Int, reason: String): Decision {
        val clamped = target.coerceIn(minWorkers, maxWorkers)
        if (clamped == workers) return Decision.Hold
        workers = clamped
        return Decision.SetWorkers(clamped, reason)
    }
}
