package com.fluxengine.app.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.fluxengine.engine.DownloadRecord
import com.fluxengine.engine.FluxState
import com.fluxengine.engine.SegmentRecord
import org.json.JSONObject

/** Persistent download row (spec §11 — Room). */
@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    /** JSON object of extra request headers — never logged (§06). */
    val headersJson: String,
    val destinationPath: String,
    val state: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val sha256: String?,
    val expectedSha256: String?,
    val etag: String?,
    val lastModified: String?,
    val generation: Long,
    val retryCount: Int,
    val nextRetryAtMs: Long,
    val errorMessage: String?,
    val fileName: String?,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

/** Exact committed range (spec §11); PK = range identity per download. */
@Entity(
    tableName = "segments",
    primaryKeys = ["downloadId", "start", "endExclusive"],
    foreignKeys = [
        ForeignKey(
            entity = DownloadEntity::class,
            parentColumns = ["id"],
            childColumns = ["downloadId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("downloadId")],
)
data class SegmentEntity(
    val downloadId: Long,
    val start: Long,
    val endExclusive: Long,
    val committed: Long,
)

// ---- JSON header codec (Android org.json, no extra dependency) ----

fun headersToJson(headers: Map<String, String>): String {
    if (headers.isEmpty()) return ""
    return JSONObject().apply { headers.forEach { (k, v) -> put(k, v) } }.toString()
}

fun headersFromJson(json: String): Map<String, String> {
    if (json.isEmpty()) return emptyMap()
    return runCatching {
        val o = JSONObject(json)
        o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap())
}

// ---- Entity ↔ engine model mapping ----

fun DownloadEntity.toModel(): DownloadRecord = DownloadRecord(
    id = id,
    url = url,
    headers = headersFromJson(headersJson),
    destinationPath = destinationPath,
    state = runCatching { FluxState.valueOf(state) }.getOrDefault(FluxState.FAILED),
    bytesDownloaded = bytesDownloaded,
    totalBytes = totalBytes,
    sha256 = sha256,
    expectedSha256 = expectedSha256,
    etag = etag,
    lastModified = lastModified,
    generation = generation,
    retryCount = retryCount,
    nextRetryAtMs = nextRetryAtMs,
    errorMessage = errorMessage,
    fileName = fileName,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs,
)

fun DownloadRecord.toEntity(): DownloadEntity = DownloadEntity(
    id = id,
    url = url,
    headersJson = headersToJson(headers),
    destinationPath = destinationPath,
    state = state.name,
    bytesDownloaded = bytesDownloaded,
    totalBytes = totalBytes,
    sha256 = sha256,
    expectedSha256 = expectedSha256,
    etag = etag,
    lastModified = lastModified,
    generation = generation,
    retryCount = retryCount,
    nextRetryAtMs = nextRetryAtMs,
    errorMessage = errorMessage,
    fileName = fileName,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs,
)

fun SegmentEntity.toModel(): SegmentRecord = SegmentRecord(
    downloadId = downloadId, start = start,
    endExclusive = endExclusive, committed = committed,
)

fun SegmentRecord.toEntity(): SegmentEntity = SegmentEntity(
    downloadId = downloadId, start = start,
    endExclusive = endExclusive, committed = committed,
)
