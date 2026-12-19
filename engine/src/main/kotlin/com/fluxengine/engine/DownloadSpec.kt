package com.fluxengine.engine

import java.io.File

/** Input for a download operation. Sizes and offsets are Long everywhere (spec §08). */
data class DownloadSpec(
    /** Direct http/https URL. Validated by [UrlValidator]. */
    val url: String,
    /** Final destination file (app-private or published location). */
    val destination: File,
    /** Optional expected SHA-256 (hex, case-insensitive) for integrity verification. */
    val expectedSha256: String? = null,
    /**
     * Extra request headers (e.g. Authorization for authorized downloads, §06).
     * Sensitive headers are stripped automatically on cross-origin redirects
     * and are never written to logs.
     */
    val headers: Map<String, String> = emptyMap(),
)

/** Progress callback payload. [totalBytes] is -1 when the server did not report a length. */
data class DownloadProgress(
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val bytesPerSecond: Long,
)

/** Outcome of a completed [SingleStreamDownloader.download] invocation. */
sealed class DownloadResult {
    data class Success(
        val file: File,
        val sha256: String,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val elapsedMs: Long,
        /** Resolved metadata (Content-Disposition, validators, …) — §06. */
        val metadata: ResponseMetadata? = null,
        /** Monotonic stage timings — §13, never fabricated. */
        val timings: TransferTimings? = null,
    ) : DownloadResult()

    data class Failed(
        val httpCode: Int?,
        val message: String,
    ) : DownloadResult()

    /** User or system cancellation; partial data may remain as `.part` for future resume. */
    data object Cancelled : DownloadResult()
}
