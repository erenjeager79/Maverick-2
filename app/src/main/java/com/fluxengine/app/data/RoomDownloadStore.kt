package com.fluxengine.app.data

import com.fluxengine.engine.DownloadRecord
import com.fluxengine.engine.DownloadStore
import com.fluxengine.engine.SegmentRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Room-backed [DownloadStore] (spec §11). JVM tests cover the same
 * semantics through [com.fluxengine.engine.InMemoryDownloadStore] — this
 * class is a thin mapping layer.
 */
class RoomDownloadStore(
    private val db: FluxDatabase,
) : DownloadStore {

    private val downloads = db.downloadDao()
    private val segments = db.segmentDao()

    override suspend fun insert(record: DownloadRecord): Long =
        downloads.insert(record.copy(id = 0).toEntity())

    override suspend fun update(record: DownloadRecord) {
        downloads.update(record.toEntity())
    }

    override suspend fun get(id: Long): DownloadRecord? =
        downloads.getById(id)?.toModel()

    override fun observeAll(): Flow<List<DownloadRecord>> =
        downloads.observeAll().map { list -> list.map { it.toModel() } }

    override suspend fun delete(id: Long) {
        downloads.delete(id) // segments cascade via FK
    }

    override suspend fun replaceSegments(
        downloadId: Long, segments: List<SegmentRecord>,
    ) {
        this.segments.replaceFor(downloadId, segments.map { it.toEntity() })
    }

    override suspend fun upsertSegment(segment: SegmentRecord) {
        val existing = segments.forDownload(segment.downloadId)
            .any { it.start == segment.start && it.endExclusive == segment.endExclusive }
        if (existing) segments.update(segment.toEntity())
        else segments.insert(segment.toEntity())
    }

    override suspend fun segmentsFor(downloadId: Long): List<SegmentRecord> =
        segments.forDownload(downloadId).map { it.toModel() }

    override suspend fun clearSegments(downloadId: Long) {
        segments.clearFor(downloadId)
    }
}
