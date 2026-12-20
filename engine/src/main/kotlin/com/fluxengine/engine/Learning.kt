package com.fluxengine.engine

import kotlin.math.min

/**
 * §12 FLUX LEARN — lightweight local performance learning.
 *
 * Pure JVM (no ML framework, no cloud): profiles are keyed by
 * **hostname + size/network category + transport** — never by full URL, so
 * sensitive signed URLs can never enter a profile (§12).
 *
 * Guardrails implemented here (all tested in `LearningTest`):
 *  - samples from failed / cancelled / corrupt transfers are dropped;
 *  - speed-limited, tiny (<256 KiB) or extremely short (<1 s) transfers
 *    are not learned from (§12);
 *  - minimum observations before a recommendation;
 *  - confidence scoring with age decay and profile expiry (30 days);
 *  - conservative exploration stays with the adaptive scheduler until
 *    confidence ≥ [RECOMMEND_CONFIDENCE];
 *  - regression detection (EMA penalty streak) with automatic rollback to
 *    the last good configuration;
 *  - transport auto-selection only with confident samples on both
 *    transports and a ≥15 % advantage (§16/§H).
 */

/** Profile identity — hostname only, never a URL/path/query (§12). */
data class ProfileKey(
    val hostname: String,
    val sizeCategory: String,
    val networkCategory: String,
    val transport: String,
) {
    init {
        // Cheap structural guarantee: a signed URL would contain '/' or '?';
        // hostnames never do. Fail fast in tests, strip in production.
        require('/' !in hostname && '?' !in hostname && '&' !in hostname) {
            "profile key must be a hostname, got '$hostname'"
        }
    }

    companion object {
        fun sizeCategory(payloadBytes: Long): String = when {
            payloadBytes < 1L shl 20 -> "s"      // < 1 MiB
            payloadBytes < 16L shl 20 -> "m"     // < 16 MiB
            payloadBytes < 256L shl 20 -> "l"    // < 256 MiB
            else -> "xl"
        }
    }
}

/** One observed transfer, post-hoc (§12 fields). */
data class TransferSample(
    val key: ProfileKey,
    val payloadBytes: Long,
    /** Wall time of the transfer; must be ≥1 s to be learnable. */
    val elapsedMs: Long,
    /** Effective worker count used by the transfer. */
    val workers: Int,
    /** Effective range/segment size in bytes; 0 = unknown (not recorded). */
    val rangeBytes: Long,
    /** Probe→first-byte latency; 0 = unknown (not recorded). */
    val initLatencyMs: Long,
    /** False = failed / cancelled / corrupt — never learned from (§12). */
    val completed: Boolean,
    /** True = server speed-limited the transfer — never learned from. */
    val throttled: Boolean,
    /** Ranges were served correctly (206 + correct slices + integrity). */
    val rangeReliability: Boolean,
    val observedAtMs: Long,
)

/** Persisted performance profile (§12 remembered fields). */
data class PerfProfile(
    val key: ProfileKey,
    /** EMA of useful throughput, bytes/sec. */
    val throughputEmaBps: Double,
    /** Per-worker-count throughput EMAs for recommendation (workers→bps). */
    val throughputByWorkers: Map<Int, Double>,
    /** Successful learnable observations. */
    val observations: Int,
    /** Samples seen but filtered out (§12 guardrails). */
    val ignoredSamples: Int,
    /** EMA of failure indicator 0..1 (failed attempts over seen). */
    val failureRate: Double,
    /** EMA of range reliability 0..1. */
    val rangeReliability: Double,
    /** EMA of init latency ms (0 until first known value). */
    val initLatencyEmaMs: Double,
    /** Recommended effective workers (argmax of throughputByWorkers). */
    val recommendedWorkers: Int,
    /** Recommended range size; 0 = no recommendation yet. */
    val recommendedRangeBytes: Long,
    /** Rollback targets: last configuration that beat the EMA (§12). */
    val lastGoodWorkers: Int,
    val lastGoodRangeBytes: Long,
    /** Consecutive samples below [LearningCore.regressionFactor] × EMA. */
    val regressionStreak: Int,
    val firstSeenMs: Long,
    val lastUpdatedMs: Long,
) {
    /**
     * Confidence 0..1: sample count (capped at [minObservations]) × age
     * decay — full confidence inside the freshness window, linear fade to
     * 0 across the final [DECAY_WINDOW_MS] before expiry (§12).
     */
    fun confidence(nowMs: Long, minObservations: Int): Double {
        if (observations <= 0) return 0.0
        val samples = min(1.0, observations.toDouble() / minObservations)
        val age = nowMs - lastUpdatedMs
        if (age <= 0.0) return samples
        val decayStart = (LearningCore.EXPIRY_MS - DECAY_WINDOW_MS).toDouble()
        if (age <= decayStart) return samples
        val remaining = 1.0 - (age - decayStart) / DECAY_WINDOW_MS.toDouble()
        return samples * remaining.coerceIn(0.0, 1.0)
    }

    companion object {
        const val DECAY_WINDOW_MS = 10L * 24 * 3600 * 1000 // last 10 days
    }
}

/** Recommendation for the next transfer's starting guidance (§12). */
data class LearningRecommendation(
    val workers: Int,
    val rangeBytes: Long,
    val confidence: Double,
)

class LearningCore(
    private val now: () -> Long = System::currentTimeMillis,
    private val minObservations: Int = MIN_OBSERVATIONS,
    private val minPayloadBytes: Long = MIN_PAYLOAD_BYTES,
    private val minElapsedMs: Long = MIN_ELAPSED_MS,
    val emaAlpha: Double = EMA_ALPHA,
    val regressionFactor: Double = REGRESSION_FACTOR,
    val regressionStreakNeeded: Int = REGRESSION_STREAK_NEEDED,
    val transportAdvantage: Double = TRANSPORT_ADVANTAGE,
    val recommendConfidence: Double = RECOMMEND_CONFIDENCE,
) {
    companion object {
        const val MIN_OBSERVATIONS = 3
        const val MIN_PAYLOAD_BYTES = 256L * 1024        // §12: not extremely short/tiny
        const val MIN_ELAPSED_MS = 1_000L
        const val EXPIRY_MS = 30L * 24 * 3600 * 1000     // §12: profile expiry
        const val EMA_ALPHA = 0.4
        const val REGRESSION_FACTOR = 0.7                // <70% of EMA = regression
        const val REGRESSION_STREAK_NEEDED = 2
        const val TRANSPORT_ADVANTAGE = 1.15             // +15% to switch (§H)
        const val RECOMMEND_CONFIDENCE = 0.5
    }

    private val profiles = LinkedHashMap<ProfileKey, PerfProfile>()

    /** Filter reasons, surfaced for diagnostics (never fabricated, §13). */
    enum class Filter { OK, NOT_COMPLETED, THROTTLED, TOO_SMALL, TOO_SHORT, BAD_RANGES }

    /**
     * Record a sample. Returns [Filter.OK] when learned; otherwise the
     * guardrail reason (the sample is counted as ignored, never learned).
     */
    @Synchronized
    fun record(sample: TransferSample): Filter {
        val filter = when {
            !sample.completed -> Filter.NOT_COMPLETED
            sample.throttled -> Filter.THROTTLED
            sample.payloadBytes < minPayloadBytes -> Filter.TOO_SMALL
            sample.elapsedMs < minElapsedMs -> Filter.TOO_SHORT
            !sample.rangeReliability -> Filter.BAD_RANGES
            else -> Filter.OK
        }
        val existing = profiles[sample.key]
        if (filter != Filter.OK) {
            // Failed attempts still move the failure-rate signal, but never
            // the throughput guidance (§12: no learning from bad transfers).
            if (existing != null) {
                profiles[sample.key] = existing.copy(
                    ignoredSamples = existing.ignoredSamples + 1,
                    failureRate = ema(
                        existing.failureRate,
                        if (sample.completed && filter != Filter.BAD_RANGES) 0.0 else 1.0,
                    ),
                    rangeReliability = if (filter == Filter.BAD_RANGES) {
                        ema(existing.rangeReliability, 0.0)
                    } else {
                        existing.rangeReliability
                    },
                    lastUpdatedMs = sample.observedAtMs,
                )
            } else if (!sample.completed || filter == Filter.BAD_RANGES) {
                profiles[sample.key] = emptyProfile(sample.key, sample.observedAtMs).copy(
                    ignoredSamples = 1,
                    failureRate = 1.0,
                )
            }
            return filter
        }

        val bps = sample.payloadBytes * 1000.0 / sample.elapsedMs
        val observed = existing ?: emptyProfile(sample.key, sample.observedAtMs)

        // Regression detection + rollback (§12).
        var streak = observed.regressionStreak
        var rollbackTo = observed
        var rolledBack = false
        if (observed.observations >= minObservations &&
            observed.throughputEmaBps > 0 &&
            bps < regressionFactor * observed.throughputEmaBps
        ) {
            streak++
            if (streak >= regressionStreakNeeded) {
                // Roll back to the last good configuration and cool the
                // confidence so exploration resumes conservatively.
                // Restart the observation count so confidence falls below
                // the recommendation threshold (conservative re-exploration,
                // §12) until fresh healthy samples rebuild it.
                rollbackTo = observed.copy(
                    observations = 0,
                    regressionStreak = 0,
                )
                rolledBack = true
                streak = 0
            }
        } else if (bps >= observed.throughputEmaBps) {
            streak = 0 // recovered / healthy sample
        }

        val newEma = if (observed.throughputEmaBps <= 0) bps
        else ema(observed.throughputEmaBps, bps)

        val byWorkers = observed.throughputByWorkers.toMutableMap()
        val prevW = byWorkers[sample.workers]
        byWorkers[sample.workers] =
            if (prevW == null || prevW <= 0) bps else ema(prevW, bps)

        val good = bps >= observed.throughputEmaBps || observed.throughputEmaBps <= 0
        val bestWorkers = byWorkers.maxByOrNull { it.value }?.key ?: sample.workers

        profiles[sample.key] = PerfProfile(
            key = sample.key,
            throughputEmaBps = newEma,
            throughputByWorkers = byWorkers,
            observations = rollbackTo.observations + 1,
            ignoredSamples = observed.ignoredSamples,
            failureRate = ema(observed.failureRate, 0.0),
            rangeReliability = ema(observed.rangeReliability, 1.0),
            initLatencyEmaMs = when {
                sample.initLatencyMs > 0 && observed.initLatencyEmaMs <= 0 ->
                    sample.initLatencyMs.toDouble()
                sample.initLatencyMs > 0 ->
                    ema(observed.initLatencyEmaMs, sample.initLatencyMs.toDouble())
                else -> observed.initLatencyEmaMs
            },
            recommendedWorkers = if (rolledBack && observed.lastGoodWorkers > 0) {
                observed.lastGoodWorkers
            } else {
                bestWorkers
            },
            recommendedRangeBytes = when {
                rolledBack && observed.lastGoodRangeBytes > 0 ->
                    observed.lastGoodRangeBytes
                sample.rangeBytes > 0 -> sample.rangeBytes
                else -> observed.recommendedRangeBytes
            },
            lastGoodWorkers = if (good) sample.workers else observed.lastGoodWorkers,
            lastGoodRangeBytes =
                if (good && sample.rangeBytes > 0) sample.rangeBytes
                else observed.lastGoodRangeBytes,
            regressionStreak = streak,
            firstSeenMs = observed.firstSeenMs,
            lastUpdatedMs = sample.observedAtMs,
        )
        return Filter.OK
    }

    @Synchronized
    fun profile(key: ProfileKey): PerfProfile? = profiles[key]

    @Synchronized
    fun snapshot(): List<PerfProfile> = profiles.values.toList()

    @Synchronized
    fun restore(list: List<PerfProfile>) {
        profiles.clear()
        list.forEach { profiles[it.key] = it }
    }

    /**
     * Starting guidance for the next transfer (§12): only when confident
     * and not expired. null = keep exploring (conservative).
     */
    @Synchronized
    fun recommend(key: ProfileKey): LearningRecommendation? {
        val p = profiles[key] ?: return null
        // Hard minimum-sample gate (§12) — confidence alone is not enough.
        if (p.observations < minObservations) return null
        val conf = p.confidence(now(), minObservations)
        if (conf < recommendConfidence) return null
        if (now() - p.lastUpdatedMs > EXPIRY_MS) return null
        if (p.recommendedWorkers <= 0) return null
        return LearningRecommendation(
            workers = p.recommendedWorkers.coerceIn(1, 16),
            rangeBytes = p.recommendedRangeBytes,
            confidence = conf,
        )
    }

    /**
     * Automatic transport selection (§H): returns the transport that is
     * confidently faster for this host/category — or null to keep the
     * current default (never switch on weak data).
     */
    @Synchronized
    fun recommendTransport(
        hostname: String,
        sizeCategory: String,
        networkCategory: String,
        current: String,
    ): String? {
        val okhttp = profiles[ProfileKey(hostname, sizeCategory, networkCategory, "okhttp")]
            ?: return null
        val cronet = profiles[ProfileKey(hostname, sizeCategory, networkCategory, "cronet")]
            ?: return null
        val nowMs = now()
        if (nowMs - okhttp.lastUpdatedMs > EXPIRY_MS) return null
        if (nowMs - cronet.lastUpdatedMs > EXPIRY_MS) return null
        if (okhttp.observations < minObservations) return null
        if (cronet.observations < minObservations) return null
        if (okhttp.confidence(nowMs, minObservations) < recommendConfidence) return null
        if (cronet.confidence(nowMs, minObservations) < recommendConfidence) return null
        return when {
            cronet.throughputEmaBps >= transportAdvantage * okhttp.throughputEmaBps ->
                "cronet".takeIf { current != "cronet" }
            okhttp.throughputEmaBps >= transportAdvantage * cronet.throughputEmaBps ->
                "okhttp".takeIf { current != "okhttp" }
            else -> null
        }
    }

    /**
     * Aggregate transport preference for AUTO mode (§H): confident
     * per-host comparisons only; null = keep the default (never switch
     * on weak or conflicting data).
     */
    @Synchronized
    fun preferredTransport(): String? {
        var cronetFaster = 0
        var okhttpFaster = 0
        val nowMs = now()
        val groups = profiles.keys.groupBy {
            Triple(it.hostname, it.sizeCategory, it.networkCategory)
        }
        for (keys in groups.values) {
            val o = keys.firstOrNull { it.transport == "okhttp" }
                ?.let { profiles[it] } ?: continue
            val c = keys.firstOrNull { it.transport == "cronet" }
                ?.let { profiles[it] } ?: continue
            if (nowMs - o.lastUpdatedMs > EXPIRY_MS) continue
            if (nowMs - c.lastUpdatedMs > EXPIRY_MS) continue
            if (o.observations < minObservations) continue
            if (c.observations < minObservations) continue
            if (o.confidence(nowMs, minObservations) < recommendConfidence) continue
            if (c.confidence(nowMs, minObservations) < recommendConfidence) continue
            when {
                c.throughputEmaBps >= transportAdvantage * o.throughputEmaBps ->
                    cronetFaster++
                o.throughputEmaBps >= transportAdvantage * c.throughputEmaBps ->
                    okhttpFaster++
            }
        }
        return when {
            cronetFaster > 0 && okhttpFaster == 0 -> "cronet"
            okhttpFaster > 0 && cronetFaster == 0 -> "okhttp"
            else -> null
        }
    }

    /** Drop profiles older than [EXPIRY_MS] (§12 expiry). Returns count. */
    @Synchronized
    fun sweepExpired(): Int {
        val cutoff = now() - EXPIRY_MS
        val before = profiles.size
        profiles.entries.removeAll { (_, p) -> p.lastUpdatedMs < cutoff }
        return before - profiles.size
    }

    private fun ema(prev: Double, next: Double): Double =
        if (prev <= 0) next else emaAlpha * next + (1 - emaAlpha) * prev

    private fun emptyProfile(key: ProfileKey, ts: Long) = PerfProfile(
        key = key,
        throughputEmaBps = 0.0,
        throughputByWorkers = emptyMap(),
        observations = 0,
        ignoredSamples = 0,
        failureRate = 0.0,
        rangeReliability = 0.0,
        initLatencyEmaMs = 0.0,
        recommendedWorkers = 0,
        recommendedRangeBytes = 0,
        lastGoodWorkers = 0,
        lastGoodRangeBytes = 0,
        regressionStreak = 0,
        firstSeenMs = ts,
        lastUpdatedMs = ts,
    )
}
