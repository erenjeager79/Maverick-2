package com.fluxengine.engine

import kotlinx.coroutines.flow.Flow

/**
 * Persistent download identity (spec §11 FLUX RECOVERY): task identity,
 * generation, resource validators, destination, total size, exact committed
 * ranges, retry information and state — all restorable after process death.
 */
data class DownloadRecord(
    val id: Long = 0L,
    val url: String,
    /** Extra request headers (redacted: never logged, §06). */
    val headers: Map<String, String> = emptyMap(),
    val destinationPath: String,
    val state: FluxState = FluxState.CREATED,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val sha256: String? = null,
    val expectedSha256: String? = null,
    /** Resource validators captured from responses (§11). */
    val etag: String? = null,
    val lastModified: String? = null,
    /** Generation identifier: bumped to invalidate stale workers (§05). */
    val generation: Long = 0L,
    val retryCount: Int = 0,
    /** Epoch ms before which a RETRY_WAIT task must not restart (§11). */
    val nextRetryAtMs: Long = 0L,
    val errorMessage: String? = null,
    /** Resolved/persisted filename (Content-Disposition etc., §06). */
    val fileName: String? = null,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

/**
 * One exact committed range of a download (§11 "exact committed ranges").
 * `committed` counts bytes durably written from `start`; a segment is `done`
 * only when `committed == endExclusive - start`.
 */
data class SegmentRecord(
    val downloadId: Long,
    val start: Long,
    val endExclusive: Long,
    val committed: Long,
) {
    val length: Long get() = endExclusive - start
    val isDone: Boolean get() = committed >= length
    fun asSegment(): Segment = Segment(start, endExclusive)
}

/**
 * Persistence seam for FLUX RECOVERY (§11). The engine depends only on this
 * interface; the Android app provides a Room implementation, tests provide
 * [InMemoryDownloadStore].
 */
interface DownloadStore {
    suspend fun insert(record: DownloadRecord): Long
    suspend fun update(record: DownloadRecord)
    suspend fun get(id: Long): DownloadRecord?
    fun observeAll(): Flow<List<DownloadRecord>>
    suspend fun delete(id: Long)

    /** Replaces the full committed-range set for a download (checkpoint). */
    suspend fun replaceSegments(downloadId: Long, segments: List<SegmentRecord>)
    suspend fun upsertSegment(segment: SegmentRecord)
    suspend fun segmentsFor(downloadId: Long): List<SegmentRecord>
    suspend fun clearSegments(downloadId: Long)
}
