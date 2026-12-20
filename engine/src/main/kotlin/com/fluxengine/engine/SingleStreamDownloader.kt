package com.fluxengine.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Locale

/**
 * Single-stream HTTP downloader (spec §04/§06/§07/§08).
 *
 * Guarantees:
 *  - Streamed transfer: never loads the file into memory (bounded 64 KiB buffer).
 *  - Positional [java.nio.channels.FileChannel] writes with partial-write handling.
 *  - Bytes go to `<name>.part`; renamed to destination only after verification
 *    — partial files are never published (§10).
 *  - SHA-256 while streaming; verified before publication (§01).
 *  - Structured cancellation via the transport's job hook; every loop
 *    iteration re-checks `ensureActive()` (§05/§17).
 *  - Metadata + HTML rejection + monotonic timings (checkpoint B, §06/§13).
 *
 * Checkpoint C: all networking goes through [HttpTransport] (Cronet can be
 * swapped in later without touching this logic). [downloadPreopened] lets the
 * segmented downloader reuse a probe response that already carries the whole
 * file (§06 reuse useful initial bytes).
 */
class SingleStreamDownloader(
    private val transport: HttpTransport = OkHttpTransport(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Progress emission throttle; the UI does not need more than ~5 Hz. */
    private val progressIntervalMs: Long = 200L,
) {
    /** §10 reusable transfer buffer (one at a time in this downloader). */
    internal val buffers = BufferPool(bufferSize = BUFFER_SIZE, capacity = 2)

    companion object {
        /** 64 KiB — candidates 16–512 KiB are benchmarked in Checkpoint F (§10). */
        const val BUFFER_SIZE = 64 * 1024

        /** True when Content-Type clearly says HTML/XHTML (§06). */
        internal fun isHtmlContentType(contentType: String?): Boolean {
            if (contentType == null) return false
            val ct = contentType.substringBefore(';').trim()
            return ct == "text/html" || ct == "application/xhtml+xml"
        }

        /**
         * Sniffs the first bytes of a body for an HTML signature (§06: never
         * treat a webpage as a successful file download).
         */
        internal fun looksLikeHtml(bytes: ByteArray, length: Int): Boolean {
            var i = 0
            if (length >= 3 && bytes[0] == 0xEF.toByte() &&
                bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
            ) i = 3
            while (i < length && Character.isWhitespace(bytes[i].toInt())) i++
            val available = length - i
            if (available < 5) return false
            val head = String(bytes, i, minOf(available, 512), Charsets.US_ASCII)
                .lowercase(Locale.US)
            return head.startsWith("<!doctype html") ||
                head.startsWith("<html") ||
                head.startsWith("<head") ||
                head.startsWith("<body") ||
                (head.startsWith("<?xml") && head.contains("<html"))
        }
    }

    /**
     * Downloads [spec.url] to [spec.destination] (via a `.part` sibling).
     *
     * @param onProgress throttled progress callback, invoked on [ioDispatcher].
     * @param onHeaders invoked once with resolved metadata (§06).
     */
    suspend fun download(
        spec: DownloadSpec,
        onProgress: suspend (DownloadProgress) -> Unit = {},
        onHeaders: suspend (ResponseMetadata) -> Unit = {},
    ): DownloadResult = downloadInternal(
        spec, preopened = null, startedAtNs = System.nanoTime(),
        onProgress = onProgress, onHeaders = onHeaders,
    )

    /**
     * Continues a download on an already-open response whose body starts at
     * byte 0 of the file (checkpoint C probe reuse, §06). The response is
     * consumed and closed by this call.
     */
    internal suspend fun downloadPreopened(
        spec: DownloadSpec,
        preopened: TransportResponse,
        startedAtNs: Long,
        onProgress: suspend (DownloadProgress) -> Unit = {},
        onHeaders: suspend (ResponseMetadata) -> Unit = {},
    ): DownloadResult = downloadInternal(
        spec, preopened, startedAtNs, onProgress, onHeaders,
    )

    private suspend fun downloadInternal(
        spec: DownloadSpec,
        preopened: TransportResponse?,
        startedAtNs: Long,
        onProgress: suspend (DownloadProgress) -> Unit,
        onHeaders: suspend (ResponseMetadata) -> Unit,
    ): DownloadResult = withContext(ioDispatcher) {
        val destination = spec.destination
        val partFile = File(destination.parentFile, destination.name + ".part")
        destination.parentFile?.mkdirs()

        val startedAt = startedAtNs
        var headersAt = 0L
        var firstByteAt = 0L
        var transferEndAt = 0L

        val response: TransportResponse = try {
            preopened ?: transport.execute(
                url = spec.url,
                headers = spec.headers,
                rangeInclusive = null,
                job = currentCoroutineContext().job,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // Transport-level failure before any response exists.
            return@withContext DownloadResult.Failed(
                null, "${e.javaClass.simpleName}: ${e.message ?: "I/O error"}"
            )
        }

        val buffer = buffers.borrow()
        try {
            // Opened outside this block; cancel-on-job-end already registered
            // by the transport (or by the segmented probe for preopened).
            headersAt = System.nanoTime()

            if (!response.isSuccess) {
                // No URL in the message: query strings may carry signed tokens (§06).
                return@withContext DownloadResult.Failed(
                    httpCode = response.code,
                    message = "HTTP ${response.code} ${response.message}",
                )
            }

            // -1 when unknown (chunked / missing Content-Length) — never assume 0 (§10).
            val totalBytes = response.header("Content-Length")?.toLongOrNull() ?: -1L

            // ---- Metadata from this same response (§06) ----
            val contentType = response.header("Content-Type")
            val metadata = ResponseMetadata(
                finalUrl = response.finalUrl,
                fileName = ContentDisposition.fileName(
                    response.header("Content-Disposition")
                ),
                contentType = contentType,
                contentLength = totalBytes,
                etag = response.header("ETag"),
                lastModified = response.header("Last-Modified"),
                acceptRangesHint =
                    response.header("Accept-Ranges")?.contains("bytes", true) == true,
                redirectCount = response.redirects,
            )
            onHeaders(metadata)

            // ---- HTML detection before writing anything (§06) ----
            if (isHtmlContentType(contentType)) {
                return@withContext DownloadResult.Failed(
                    null, "URL returned an HTML page, not a file"
                )
            }

            // ---- Transfer ----
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            var lastEmitAt = 0L
            var windowStartNs = headersAt
            var windowBytes = 0L
            var htmlRejected = false

            response.body.use { input ->
                FileOutputStream(partFile).use { fos ->
                    val channel = fos.channel
                    var firstChunk = true
                    while (true) {
                        currentCoroutineContext().ensureActive()

                        val read = input.read(buffer)
                        if (read == -1) break

                        if (firstChunk) {
                            firstByteAt = System.nanoTime()
                            if (looksLikeHtml(buffer, read)) {
                                htmlRejected = true
                                break
                            }
                            firstChunk = false
                        }

                        val bb = ByteBuffer.wrap(buffer, 0, read)
                        while (bb.hasRemaining()) {
                            currentCoroutineContext().ensureActive()
                            channel.write(bb)
                        }

                        digest.update(buffer, 0, read)
                        downloaded += read
                        windowBytes += read

                        val now = System.nanoTime()
                        if (now - lastEmitAt >= progressIntervalMs * 1_000_000) {
                            val windowSec = (now - windowStartNs) / 1e9
                            val rate =
                                if (windowSec > 0) (windowBytes / windowSec).toLong() else 0L
                            onProgress(DownloadProgress(downloaded, totalBytes, rate))
                            lastEmitAt = now
                            windowStartNs = now
                            windowBytes = 0L
                        }
                    }
                    if (!htmlRejected) fos.fd.sync()
                }
            }
            transferEndAt = System.nanoTime()

            if (htmlRejected) {
                partFile.delete()
                return@withContext DownloadResult.Failed(
                    null, "URL returned an HTML page, not a file"
                )
            }

            // Final progress emission covers the tail after the last window.
            val transferSec = (transferEndAt - headersAt) / 1e9
            val avgRate = if (transferSec > 0) (downloaded / transferSec).toLong() else 0L
            onProgress(DownloadProgress(downloaded, totalBytes, avgRate))

            // ---- VERIFYING: never publish unverified bytes (§01, §10) ----
            val verifyStart = System.nanoTime()
            if (totalBytes >= 0 && downloaded != totalBytes) {
                partFile.delete()
                return@withContext DownloadResult.Failed(
                    null, "Truncated response: got $downloaded of $totalBytes bytes",
                )
            }
            val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
            val expected = spec.expectedSha256
            if (expected != null && !expected.equals(sha256, ignoreCase = true)) {
                partFile.delete()
                return@withContext DownloadResult.Failed(
                    null, "SHA-256 mismatch: expected $expected, got $sha256",
                )
            }
            val verifyEnd = System.nanoTime()

            // ---- PUBLISHING ----
            val publishStart = System.nanoTime()
            if (destination.exists() && !destination.delete()) {
                return@withContext DownloadResult.Failed(
                    null, "Cannot replace existing destination"
                )
            }
            if (!partFile.renameTo(destination)) {
                return@withContext DownloadResult.Failed(
                    null, "Failed to publish ${destination.name}"
                )
            }
            val totalEnd = System.nanoTime()

            val ms = { ns: Long -> ns / 1_000_000 }
            DownloadResult.Success(
                file = destination,
                sha256 = sha256,
                bytesDownloaded = downloaded,
                totalBytes = totalBytes,
                elapsedMs = ms(totalEnd - startedAt),
                metadata = metadata,
                timings = TransferTimings(
                    headersMs = ms(headersAt - startedAt),
                    firstByteMs = ms(
                        (if (firstByteAt > 0) firstByteAt else headersAt) - headersAt
                    ),
                    transferMs = ms(
                        transferEndAt - (if (firstByteAt > 0) firstByteAt else headersAt)
                    ),
                    verifyMs = ms(verifyEnd - verifyStart),
                    publishMs = ms(totalEnd - publishStart),
                    totalMs = ms(totalEnd - startedAt),
                ),
            )
        } finally {
            buffers.giveBack(buffer)
            response.close()
        }
    }

    /**
     * Same as [download] but classifies transport [IOException]s as
     * [DownloadResult.Failed]. Cancellation still propagates (§17).
     */
    suspend fun downloadCatching(
        spec: DownloadSpec,
        onProgress: suspend (DownloadProgress) -> Unit = {},
        onHeaders: suspend (ResponseMetadata) -> Unit = {},
    ): DownloadResult = try {
        download(spec, onProgress, onHeaders)
    } catch (e: CancellationException) {
        throw e // never swallow structured cancellation
    } catch (e: IOException) {
        if (!currentCoroutineContext().isActive) DownloadResult.Cancelled
        else DownloadResult.Failed(null, "${e.javaClass.simpleName}: ${e.message ?: "I/O error"}")
    }
}
