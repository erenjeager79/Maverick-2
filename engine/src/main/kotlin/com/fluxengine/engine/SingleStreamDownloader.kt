package com.fluxengine.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Single-stream HTTP downloader (spec §04/§07/§08 single-stream fallback path).
 *
 * Checkpoint A guarantees:
 *  - Streamed transfer: never loads the file into memory (bounded 64 KiB buffer).
 *  - Positional [java.nio.channels.FileChannel] writes with partial-write handling.
 *  - Bytes are written to `<name>.part`; renamed to destination only after
 *    verification succeeds — partial files are never published (§10).
 *  - SHA-256 computed while streaming; verified before publication (§01 integrity).
 *  - Structured cancellation: coroutine cancellation aborts the socket via
 *    [Call.cancel] (blocking reads cannot observe cancellation otherwise), and
 *    every loop iteration re-checks `ensureActive()` so a stale read can never
 *    write after cancel (§05, §17).
 *
 * Not yet implemented (later checkpoints): explicit redirect limits, range
 * requests, retries, validators, HTML detection — see docs/TASKS.md.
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

        val DEFAULT_CLIENT: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            // OkHttp caps redirects at 20 internally; checkpoint B adds an
            // explicit policy and cross-origin header stripping.
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * Downloads [spec.url] to [spec.destination] (via a `.part` sibling).
     *
     * @param onProgress throttled progress callback, invoked on [ioDispatcher].
     * @return [DownloadResult.Success] only after integrity verification and
     *         publication; [DownloadResult.Failed] for HTTP/transport errors.
     * @throws CancellationException on coroutine cancellation (never swallowed).
     * @throws IOException only via [downloadCatching], which classifies it.
     */
    suspend fun download(
        spec: DownloadSpec,
        onProgress: (DownloadProgress) -> Unit = {},
    ): DownloadResult = withContext(ioDispatcher) {
        val destination = spec.destination
        val partFile = File(destination.parentFile, destination.name + ".part")
        destination.parentFile?.mkdirs()

        val request = Request.Builder()
            .url(spec.url)
            // Identity encoding: transparent gzip would corrupt byte accounting
            // and the SHA-256 of the stored entity (§08).
            .header("Accept-Encoding", "identity")
            .build()

        val call = client.newCall(request)
        // Blocking socket reads cannot see coroutine cancellation; abort the
        // call when the job completes for any reason (cancel/scope end).
        val cancelHandle = currentCoroutineContext().job.invokeOnCompletion { call.cancel() }

        try {
            val startedAt = System.nanoTime()
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    // No URL in the message: query strings may carry signed tokens (§06).
                    return@use DownloadResult.Failed(
                        httpCode = response.code,
                        message = "HTTP ${response.code} ${response.message}",
                    )
                }
                val body = response.body
                    ?: return@use DownloadResult.Failed(null, "Empty response body")

                // -1 when unknown (chunked / missing Content-Length) — never assume 0 (§10).
                val totalBytes = body.contentLength()
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                var lastEmitAt = 0L
                var windowStartNs = startedAt
                var windowBytes = 0L

                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { fos ->
                        val channel = fos.channel
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            // Abort between iterations if cancelled (§05 stale-worker guard).
                            currentCoroutineContext().ensureActive()

                            val read = input.read(buffer)
                            if (read == -1) break

                            // Partial-write handling: write may accept fewer bytes.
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
                        // Durability checkpoint before verification/publication (§10).
                        fos.fd.sync()
                    }
                }

                // Final emission covers the tail after the last throttle window.
                val totalSec = (System.nanoTime() - startedAt) / 1e9
                val avgRate = if (totalSec > 0) (downloaded / totalSec).toLong() else 0L
                onProgress(DownloadProgress(downloaded, totalBytes, avgRate))

                // ---- VERIFYING: never publish unverified bytes (§01, §10) ----
                if (totalBytes >= 0 && downloaded != totalBytes) {
                    partFile.delete()
                    return@use DownloadResult.Failed(
                        null,
                        "Truncated response: got $downloaded of $totalBytes bytes",
                    )
                }

                val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
                val expected = spec.expectedSha256
                if (expected != null && !expected.equals(sha256, ignoreCase = true)) {
                    partFile.delete()
                    return@use DownloadResult.Failed(
                        null,
                        "SHA-256 mismatch: expected $expected, got $sha256",
                    )
                }

                // ---- PUBLISHING ----
                if (destination.exists() && !destination.delete()) {
                    return@use DownloadResult.Failed(
                        null, "Cannot replace existing destination"
                    )
                }
                if (!partFile.renameTo(destination)) {
                    return@use DownloadResult.Failed(
                        null, "Failed to publish ${destination.name}"
                    )
                }

                DownloadResult.Success(
                    file = destination,
                    sha256 = sha256,
                    bytesDownloaded = downloaded,
                    totalBytes = totalBytes,
                    elapsedMs = (System.nanoTime() - startedAt) / 1_000_000,
                )
            }
        } finally {
            cancelHandle.dispose()
        }
    }

    /**
     * Same as [download] but classifies transport [IOException]s as
     * [DownloadResult.Failed]. Cancellation still propagates (§17).
     */
    suspend fun downloadCatching(
        spec: DownloadSpec,
        onProgress: (DownloadProgress) -> Unit = {},
    ): DownloadResult = try {
        download(spec, onProgress)
    } catch (e: CancellationException) {
        throw e // never swallow structured cancellation
    } catch (e: IOException) {
        // If the job was cancelled, the abort surfaces as IOException("Canceled");
        // report Cancelled instead of Failed so the UI state stays truthful.
        if (!currentCoroutineContext().isActive) DownloadResult.Cancelled
        else DownloadResult.Failed(null, "${e.javaClass.simpleName}: ${e.message ?: "I/O error"}")
    }
}
