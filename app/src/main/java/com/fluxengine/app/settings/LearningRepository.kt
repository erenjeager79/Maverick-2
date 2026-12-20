package com.fluxengine.app.settings

import com.fluxengine.app.data.FluxDatabase
import com.fluxengine.app.data.PerfProfileEntity
import com.fluxengine.engine.LearningCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * §12 persistence for [LearningCore]: load once at startup, save after
 * recorded samples. All I/O on IO dispatcher; the core itself stays pure
 * JVM (engine module) so every guardrail is unit-tested in CI.
 */
class LearningRepository(
    private val db: FluxDatabase,
    private val learning: LearningCore,
) {
    private val dao get() = db.perfProfileDao()

    suspend fun load() = withContext(Dispatchers.IO) {
        runCatching {
            learning.restore(dao.all().map(PerfProfileEntity::toDomain))
        }
    }

    suspend fun save() = withContext(Dispatchers.IO) {
        runCatching {
            learning.sweepExpired()
            learning.snapshot().forEach { dao.upsert(PerfProfileEntity.from(it)) }
            // Drop rows the core expired (they are absent from the snapshot).
            val keep = learning.snapshot()
                .map { PerfProfileEntity.idOf(it.key.hostname, it.key.sizeCategory, it.key.networkCategory, it.key.transport) }
                .toSet()
            dao.all().forEach { row ->
                if (row.profileId !in keep) dao.delete(row.profileId)
            }
        }
    }
}
