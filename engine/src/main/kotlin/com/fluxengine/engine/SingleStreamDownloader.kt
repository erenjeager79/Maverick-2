package com.fluxengine.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Single-stream HTTP downloader (spec §04/§06/§07/§08).
 *
 * Checkpoint A guarantees:
 *  - Streamed transfer: never loads the file into memory (bounded 64 KiB buffer).
 *  - Positional [java.nio.channels.FileChannel] writes with partial-write handling.
 *  - Bytes are written to `<name>.part`; renamed to destination only after
 *    verification succeeds — partial files are never published (§10).
 *  - SHA-256 computed while streaming; verified before publication (§01).
 *  - Structured cancellation: coroutine cancellation aborts the socket via
 *    [Call.cancel]; every loop iteration re-checks `ensureActive()` (§05/§17).
 *
 * Checkpoint B (FLUX RESOLVE) guarantees:
 *  - Manual redirect handling with a safe limit and cross-origin stripping of
 *    Authorization/Cookie/Proxy-Authorization (§06) — OkHttp auto-follow is off.
 *  - Metadata (Content-Disposition, validators, final URL) captured from the
 *    same GET — no extra HEAD or probe requests (§06).
 *  - HTML/error pages rejected instead of saved as files (§06).
 *  - Monotonic stage timings for FLUX BENCH (§13).
 *
 * Not yet implemented: range requests, retries, validators on resume — C/D.
 */
class SingleStreamDownloader(
    private val client: OkHttpClient = DEFAULT_CLIENT,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Progress emission throttle; the UI does not need more than ~5 Hz. */
    private val progressIntervalMs: Long = 200L,
) {

    companion object {
        /** 64 KiB — candidates 16–512 KiB are benchmarked in Checkpoint F (§10). */
        const val BUFFER_SIZE = 64 * 1024

        /** Safe redirect limit (§06). OkHttp's own default of 20 is too lax. */
        const val MAX_REDIRECTS = 10

        /** Redirect codes we follow (GET-only engine: method never changes). */
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        /** Never forwarded to a different origin (§06 no credential leakage). */
        private val SENSITIVE_HEADERS = setOf(
            "authorization", "cookie", "proxy-authorization"
        )

        val DEFAULT_CLIENT: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            // Redirects are handled manually to enforce [MAX_REDIRECTS] and
            // cross-origin header hygiene (§06).
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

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
            // Skip UTF-8 BOM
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
     * @return [DownloadResult.Success] only after integrity verification and
     *         publication; [DownloadResult.Failed] for HTTP/transport errors.
     * @throws CancellationException on coroutine cancellation (never swallowed).
     */
    suspend fun download(
        spec: DownloadSpec,
        onProgress: (DownloadProgress) -> Unit = {},
        onHeaders: (ResponseMetadata) -> Unit = {},
    ): DownloadResult = withContext(ioDispatcher) {
        val destination = spec.destination
        val partFile = File(destination.parentFile, destination.name + ".part")
        destination.parentFile?.mkdirs()

        val startedAt = System.nanoTime()
        var headersAt = 0L
        var firstByteAt = 0L
        var transferEndAt = 0L

        // The active call is cancelled whenever the job ends for any reason;
        // blocking socket reads cannot observe cancellation otherwise (§17).
        var activeCall: Call? = null
        val cancelHandle = currentCoroutineContext().job.invokeOnCompletion {
            activeCall?.cancel()
        }

        try {
            // ---- FLUX RESOLVE: follow redirects manually (§06) ----
            val originalUrl: HttpUrl = spec.url.toHttpUrl()
            var currentUrl: HttpUrl = originalUrl
            var redirects = 0
            var response: Response
            while (true) {
                currentCoroutineContext().ensureActive()

                val requestBuilder = Request.Builder()
                    .url(currentUrl)
                    // Identity encoding: transparent gzip would corrupt byte
                    // accounting and the stored entity's SHA-256 (§08).
                    .header("Accept-Encoding", "identity")
                for ((name, value) in spec.headers) {
                    // Strip credentials when leaving the original origin (§06).
                    if (!sameOrigin(originalUrl, currentUrl) &&
                        name.lowercase(Locale.US) in SENSITIVE_HEADERS
                    ) {
                        continue
                    }
                    requestBuilder.header(name, value)
                }

                val call = client.newCall(requestBuilder.build())
                activeCall = call
                val resp = call.execute()

                if (resp.code in REDIRECT_CODES) {
                    val location = resp.header("Location")
                    if (location == null) {
                        // Not followable (e.g. 3xx without Location): treat as
                        // final response; isSuccessful below reports it.
                        response = resp
                        break
                    }
                    resp.close()
                    redirects++
                    if (redirects > MAX_REDIRECTS) {
                        return@withContext DownloadResult.Failed(
                            null, "Too many redirects (limit $MAX_REDIRECTS)"
                        )
                    }
                    val resolved = currentUrl.resolve(location)
                        ?: return@withContext DownloadResult.Failed(
                            null, "Unresolvable redirect location"
                        )
                    if (!resolved.scheme.startsWith("http")) {
                        return@withContext DownloadResult.Failed(
                            null, "Redirected to unsupported scheme"
                        )
                    }
                    currentUrl = resolved
                    continue
                }
                response = resp
                break
            }

            headersAt = System.nanoTime()

            if (!response.isSuccessful) {
                // No URL in the message: query strings may carry signed tokens (§06).
                response.close()
                return@withContext DownloadResult.Failed(
                    httpCode = response.code,
                    message = "HTTP ${response.code} ${response.message}",
                )
            }

            val body = response.body
            val totalBytes = body.contentLength() // -1 unknown (§10 never assume 0)

            // ---- Metadata capture from this same response (§06) ----
            val contentType = response.header("Content-Type")
            val metadata = ResponseMetadata(
                finalUrl = response.request.url.toString(),
                fileName = ContentDisposition.fileName(
                    response.header("Content-Disposition")
                ),
                contentType = contentType,
                contentLength = totalBytes,
                etag = response.header("ETag"),
                lastModified = response.header("Last-Modified"),
                acceptRangesHint =
                    response.header("Accept-Ranges")?.contains("bytes", true) == true,
                redirectCount = redirects,
            )
            onHeaders(metadata)

            // ---- HTML detection before writing anything (§06) ----
            if (isHtmlContentType(contentType)) {
                response.close()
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

            body.byteStream().use { input ->
                FileOutputStream(partFile).use { fos ->
                    val channel = fos.channel
                    val buffer = ByteArray(BUFFER_SIZE)
                    var firstChunk = true
                    while (true) {
                        currentCoroutineContext().ensureActive()

                        val read = input.read(buffer)
                        if (read == -1) break

                        if (firstChunk) {
                            firstByteAt = System.nanoTime()
                            // Sniff body even when Content-Type looked generic (§06).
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
            response.close()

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
                    transferMs = ms(transferEndAt - (if (firstByteAt > 0) firstByteAt else headersAt)),
                    verifyMs = ms(verifyEnd - verifyStart),
                    publishMs = ms(totalEnd - publishStart),
                    totalMs = ms(totalEnd - startedAt),
                ),
            )
        } finally {
            cancelHandle.dispose()
        }
    }

    /** Same origin = scheme + host + port (§06 cross-origin definition). */
    private fun sameOrigin(a: HttpUrl, b: HttpUrl): Boolean =
        a.scheme == b.scheme && a.host == b.host && a.port == b.port

    /**
     * Same as [download] but classifies transport [IOException]s as
     * [DownloadResult.Failed]. Cancellation still propagates (§17).
     */
    suspend fun downloadCatching(
        spec: DownloadSpec,
        onProgress: (DownloadProgress) -> Unit = {},
        onHeaders: (ResponseMetadata) -> Unit = {},
    ): DownloadResult = try {
        download(spec, onProgress, onHeaders)
    } catch (e: CancellationException) {
        throw e // never swallow structured cancellation
    } catch (e: IOException) {
        // If the job was cancelled, the abort surfaces as IOException("Canceled");
        // report Cancelled instead of Failed so the UI state stays truthful.
        if (!currentCoroutineContext().isActive) DownloadResult.Cancelled
        else DownloadResult.Failed(null, "${e.javaClass.simpleName}: ${e.message ?: "I/O error"}")
    }
}
