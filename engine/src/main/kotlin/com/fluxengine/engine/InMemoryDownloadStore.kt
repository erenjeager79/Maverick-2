package com.fluxengine.engine

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * In-memory [DownloadStore] for JVM tests and as the reference semantics for
 * the Room implementation (§20 deterministic tests).
 */
class InMemoryDownloadStore : DownloadStore {

    private val mutex = Mutex()
    private var nextId = 1L
    private val records = LinkedHashMap<Long, DownloadRecord>()
    private val segments = HashMap<Long, MutableList<SegmentRecord>>()
    private val flows = MutableStateFlow<List<DownloadRecord>>(emptyList())

    private fun publish() {
        flows.value = records.values.sortedBy { it.id }
    }

    override suspend fun insert(record: DownloadRecord): Long = mutex.withLock {
        val id = nextId++
        records[id] = record.copy(id = id)
        segments[id] = mutableListOf()
        publish()
        id
    }

    override suspend fun update(record: DownloadRecord) = mutex.withLock {
        require(records.containsKey(record.id)) { "unknown download ${record.id}" }
        records[record.id] = record
        publish()
    }

    override suspend fun get(id: Long): DownloadRecord? = mutex.withLock {
        records[id]
    }

    override fun observeAll(): Flow<List<DownloadRecord>> =
        flows.map { list -> list.sortedBy { it.id } }

    override suspend fun delete(id: Long) = mutex.withLock {
        records.remove(id)
        segments.remove(id)
        publish()
    }

    override suspend fun replaceSegments(
        downloadId: Long, segmentList: List<SegmentRecord>,
    ) = mutex.withLock {
        segments[downloadId] = segmentList.toMutableList()
    }

    override suspend fun upsertSegment(segment: SegmentRecord) = mutex.withLock {
        val list = segments.getOrPut(segment.downloadId) { mutableListOf() }
        val idx = list.indexOfFirst {
            it.start == segment.start && it.endExclusive == segment.endExclusive
        }
        if (idx >= 0) list[idx] = segment else list.add(segment)
        Unit
    }

    override suspend fun segmentsFor(downloadId: Long): List<SegmentRecord> =
        mutex.withLock { segments[downloadId]?.sortedBy { it.start } ?: emptyList() }

    override suspend fun clearSegments(downloadId: Long): Unit = mutex.withLock {
        segments.remove(downloadId)
        Unit
    }
}
