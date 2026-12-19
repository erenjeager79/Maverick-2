package com.fluxengine.engine

/**
 * Metadata resolved from the final response of a download (spec §06 FLUX RESOLVE).
 * Captured from the *same* GET that transfers the file — no extra HEAD/probe
 * requests (§06 minimize startup latency).
 */
data class ResponseMetadata(
    /** Final URL after redirects (may differ from the requested URL). */
    val finalUrl: String,
    /** Filename from Content-Disposition when present (already sanitized). */
    val fileName: String?,
    /** Raw Content-Type (lowercased as sent by server). */
    val contentType: String?,
    /** Body length from headers; -1 when unknown. */
    val contentLength: Long,
    /** ETag validator, if any. */
    val etag: String?,
    /** Last-Modified validator, if any. */
    val lastModified: String?,
    /** Hint only — `Accept-Ranges: bytes`. Never trusted without a real 206 (§06). */
    val acceptRangesHint: Boolean,
    /** Number of redirects followed (safe-limit enforced). */
    val redirectCount: Int,
)

/**
 * Monotonic-clock stage timings (spec §13 FLUX BENCH: never fabricate —
 * every field is measured with System.nanoTime deltas).
 */
data class TransferTimings(
    /** Request sent → response headers received (metadata resolution / TTFB). */
    val headersMs: Long,
    /** Response headers → first useful body byte. */
    val firstByteMs: Long,
    /** Body streaming duration. */
    val transferMs: Long,
    /** Integrity verification duration. */
    val verifyMs: Long,
    /** Publication (rename) duration. */
    val publishMs: Long,
    /** Request start → published file. */
    val totalMs: Long,
)
