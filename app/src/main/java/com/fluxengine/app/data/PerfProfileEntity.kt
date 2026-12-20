package com.fluxengine.app.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.fluxengine.engine.PerfProfile
import com.fluxengine.engine.ProfileKey

/**
 * §12 FLUX LEARN persistence: performance profiles keyed by hostname
 * (never a URL — `ProfileKey` enforces that at construction).
 */
@Entity(tableName = "perf_profiles")
data class PerfProfileEntity(
    /** Composite identity: hostname|sizeCat|netCat|transport. */
    @PrimaryKey val profileId: String,
    val hostname: String,
    val sizeCategory: String,
    val networkCategory: String,
    val transport: String,
    val throughputEmaBps: Double,
    /** "workers:bps;workers:bps" — small, never a URL. */
    val throughputByWorkers: String,
    val observations: Int,
    val ignoredSamples: Int,
    val failureRate: Double,
    val rangeReliability: Double,
    val initLatencyEmaMs: Double,
    val recommendedWorkers: Int,
    val recommendedRangeBytes: Long,
    val lastGoodWorkers: Int,
    val lastGoodRangeBytes: Long,
    val regressionStreak: Int,
    val firstSeenMs: Long,
    val lastUpdatedMs: Long,
) {
    companion object {
        fun idOf(hostname: String, size: String, net: String, transport: String) =
            "$hostname|$size|$net|$transport"

        fun from(p: PerfProfile): PerfProfileEntity = PerfProfileEntity(
            profileId = idOf(
                p.key.hostname, p.key.sizeCategory,
                p.key.networkCategory, p.key.transport,
            ),
            hostname = p.key.hostname,
            sizeCategory = p.key.sizeCategory,
            networkCategory = p.key.networkCategory,
            transport = p.key.transport,
            throughputEmaBps = p.throughputEmaBps,
            throughputByWorkers = p.throughputByWorkers.entries
                .joinToString(";") { "${it.key}:${it.value}" },
            observations = p.observations,
            ignoredSamples = p.ignoredSamples,
            failureRate = p.failureRate,
            rangeReliability = p.rangeReliability,
            initLatencyEmaMs = p.initLatencyEmaMs,
            recommendedWorkers = p.recommendedWorkers,
            recommendedRangeBytes = p.recommendedRangeBytes,
            lastGoodWorkers = p.lastGoodWorkers,
            lastGoodRangeBytes = p.lastGoodRangeBytes,
            regressionStreak = p.regressionStreak,
            firstSeenMs = p.firstSeenMs,
            lastUpdatedMs = p.lastUpdatedMs,
        )

        fun toDomain(e: PerfProfileEntity): PerfProfile {
            val byWorkers = e.throughputByWorkers
                .split(';')
                .filter { ':' in it }
                .mapNotNull { part ->
                    val idx = part.indexOf(':')
                    val w = part.substring(0, idx).toIntOrNull() ?: return@mapNotNull null
                    val bps = part.substring(idx + 1).toDoubleOrNull()
                        ?: return@mapNotNull null
                    w to bps
                }.toMap()
            return PerfProfile(
                key = ProfileKey(
                    hostname = e.hostname,
                    sizeCategory = e.sizeCategory,
                    networkCategory = e.networkCategory,
                    transport = e.transport,
                ),
                throughputEmaBps = e.throughputEmaBps,
                throughputByWorkers = byWorkers,
                observations = e.observations,
                ignoredSamples = e.ignoredSamples,
                failureRate = e.failureRate,
                rangeReliability = e.rangeReliability,
                initLatencyEmaMs = e.initLatencyEmaMs,
                recommendedWorkers = e.recommendedWorkers,
                recommendedRangeBytes = e.recommendedRangeBytes,
                lastGoodWorkers = e.lastGoodWorkers,
                lastGoodRangeBytes = e.lastGoodRangeBytes,
                regressionStreak = e.regressionStreak,
                firstSeenMs = e.firstSeenMs,
                lastUpdatedMs = e.lastUpdatedMs,
            )
        }
    }
}

@Dao
interface PerfProfileDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PerfProfileEntity)

    @Query("SELECT * FROM perf_profiles")
    suspend fun all(): List<PerfProfileEntity>

    @Query("DELETE FROM perf_profiles WHERE lastUpdatedMs < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long): Int

    @Query("DELETE FROM perf_profiles WHERE profileId = :id")
    suspend fun delete(id: String)
}
