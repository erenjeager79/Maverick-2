package com.fluxengine.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * FLUX SCHEDULER — segmented parallel range downloader (spec §04/§08).
 *
 * Design (checkpoint C):
 *  - Phase 1 (probe): one ranged GET `bytes=0-(W-1)` decides the mode:
 *      * 200 → server ignores Range → the response IS the whole file →
 *        reuse it as a single stream (§06 reuse useful initial bytes).
 *      * 206 covering the entire file → same reuse (small files).
 *      * 206 partial → write the probe window, learn total size + validators,
 *        launch workers for the remainder.
 *      * anything else (416, invalid Content-Range) → safe fallback: fresh
 *        single-stream request.
 *  - Phase 2: workers pull small [Segment]s from a shared queue (dynamic
 *    bounded ranges, exclusive ownership, no overlap/gaps — §08). Positional
 *    writes into one shared `.part` channel. On failure only the *uncommitted
 *    remainder* is requeued with an incremented bounded retry count (§08
 *    coordinated ownership transfer, §11 bounded budgets).
 *  - Consistency: every 206 must echo our exact segment bounds and total;
 *    `If-Range` carries the probe's validator. Any 200/416/mismatch aborts
 *    all workers and falls back to a fresh single stream — bytes from
 *    different resource versions are never combined (§08).
 *  - Completion: coverage check (committed == total) → SHA-256 re-read →
 *    publish rename (§01/§10).
 *  - Single worker ⇒ plain [SingleStreamDownloader] (no probe overhead).
 */
class SegmentedDownloader(
    private val transport: HttpTransport = OkHttpTransport(),
    private val workers: Int = 4,
    private val progressIntervalMs: Long = 200L,
) {

    companion object {
        /** Probe window: first 1 MiB (bounded startup cost, learns total). */
        const val PROBE_WINDOW_BYTES = 1L * 1024 * 1024

        /** Segments per worker: small dynamically pulled ranges (§08). */
        const val SEGMENTS_PER_WORKER = 4

        /** Bounded retry budget per segment (§11 full budgets come in D). */
        const val MAX_SEGMENT_RETRIES = 3
    }

    private class WorkItem(val segment: Segment, val retries: Int = 0)

    private val singleStream =
        SingleStreamDownloader(transport = transport, progressIntervalMs = progressIntervalMs)

    suspend fun download(
        spec: DownloadSpec,
        onProgress: (DownloadProgress) -> Unit = {},
        onHeaders: (ResponseMetadata) -> Unit = {},
    ): DownloadResult = downloadInternal(spec, onProgress, onHeaders)

    suspend fun downloadCatching(
        spec: DownloadSpec,
        onProgress: (DownloadProgress) -> Unit = {},
        onHeaders: (ResponseMetadata) -> Unit = {},
    ): DownloadResult = try {
        download(spec, onProgress, onHeaders)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        if (!currentCoroutineContext().isActive) DownloadResult.Cancelled
        else DownloadResult.Failed(null, "${e.javaClass.simpleName}: ${e.message ?: "I/O error"}")
    }

    private suspend fun downloadInternal(
        spec: DownloadSpec,
        onProgress: (DownloadProgress) -> Unit,
        onHeaders: (ResponseMetadata) -> Unit,
    ): DownloadResult = withContext(Dispatchers.IO) {
        if (workers <= 1) {
            return@withContext singleStream.download(spec, onProgress, onHeaders)
        }

        val startedAt = System.nanoTime()
        val destination = spec.destination
        val partFile = File(destination.parentFile, destination.name + ".part")
        destination.parentFile?.mkdirs()

        // ---- Phase 1: ranged probe ----
        val probe = try {
            transport.execute(
                url = spec.url,
                headers = spec.headers,
                rangeInclusive = 0L until PROBE_WINDOW_BYTES,
                job = currentCoroutineContext().job,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            return@withContext DownloadResult.Failed(
                null, "${e.javaClass.simpleName}: ${e.message ?: "I/O error"}"
            )
        }

        // NOTE: must NOT use probe.use{} — WholeFile/Partial keep it open.
        val outcome: ProbeOutcome = try {
            when {
                probe.code == 200 -> ProbeOutcome.WholeFile(probe)

                probe.code == 206 -> {
                    val cr = ContentRangeParser.parse(probe.header("Content-Range"))
                    when {
                        cr == null || cr.start != 0L || cr.total == null -> {
                            probe.close()
                            ProbeOutcome.Fallback("invalid Content-Range")
                        }
                        cr.endInclusive >= cr.total - 1 ->
                            ProbeOutcome.WholeFile(probe)
                        else -> ProbeOutcome.Partial(probe, cr)
                    }
                }
                probe.code == 416 -> {
                    probe.close()
                    ProbeOutcome.Fallback("range rejected (416)")
                }
                else -> {
                    val failed = DownloadResult.Failed(
                        probe.code, "HTTP ${probe.code} ${probe.message}"
                    )
                    probe.close()
                    ProbeOutcome.HardFail(failed)
                }
            }
        } catch (e: Throwable) {
            runCatching { probe.close() }
            throw e
        }

        when (outcome) {
            is ProbeOutcome.HardFail -> return@withContext outcome.result

            is ProbeOutcome.WholeFile ->
                // Stream this already-open response as a single download (§06).
                return@withContext singleStream.downloadPreopened(
                    spec, outcome.response, startedAt, onProgress, onHeaders,
                )

            is ProbeOutcome.Fallback ->
                // Safe fallback: nothing written yet; fresh GET (§08).
                return@withContext singleStream.download(spec, onProgress, onHeaders)

            is ProbeOutcome.Partial -> parallelFromProbe(
                spec, outcome, startedAt, partFile, destination,
                onProgress, onHeaders,
            )
        }
    }

    /** Phase-1 partial outcome → write probe window → parallel workers → verify/publish. */
    private suspend fun parallelFromProbe(
        spec: DownloadSpec,
        partial: ProbeOutcome.Partial,
        startedAt: Long,
        partFile: File,
        destination: File,
        onProgress: (DownloadProgress) -> Unit,
        onHeaders: (ResponseMetadata) -> Unit,
    ): DownloadResult = withContext(Dispatchers.IO) {
        val response = partial.response
        val total = partial.range.total!!
        val probeBytesExpected = partial.range.endInclusive + 1L

        val metadata = ResponseMetadata(
            finalUrl = response.finalUrl,
            fileName = ContentDisposition.fileName(response.header("Content-Disposition")),
            contentType = response.header("Content-Type"),
            contentLength = total,
            etag = response.header("ETag"),
            lastModified = response.header("Last-Modified"),
            acceptRangesHint = true, // a real 206 proves range support (§06)
            redirectCount = response.redirects,
        )
        onHeaders(metadata)
        val headersAt = System.nanoTime()

        // ---- Write the probe window (sequential, offset 0) ----
        var probeBytes = 0L
        var probeFirstByteAt = 0L
        try {
            response.body.use { input ->
                FileOutputStream(partFile).use { fos ->
                    val channel = fos.channel
                    val buffer = ByteArray(SingleStreamDownloader.BUFFER_SIZE)
                    while (probeBytes < probeBytesExpected) {
                        currentCoroutineContext().ensureActive()
                        val want = minOf(
                            buffer.size.toLong(), probeBytesExpected - probeBytes
                        ).toInt()
                        val n = input.read(buffer, 0, want)
                        if (n == -1) break
                        if (probeFirstByteAt == 0L) probeFirstByteAt = System.nanoTime()
                        val bb = ByteBuffer.wrap(buffer, 0, n)
                        while (bb.hasRemaining()) {
                            currentCoroutineContext().ensureActive()
                            channel.write(bb)
                        }
                        probeBytes += n
                    }
                    fos.fd.sync()
                }
            }
        } finally {
            response.close()
        }

        if (probeBytes != probeBytesExpected) {
            // Server under-delivered the promised range → fall back safely.
            return@withContext singleStream.download(spec, onProgress, onHeaders)
        }
        onProgress(DownloadProgress(probeBytes, total, 0L))

        // ---- Phase 2: parallel workers on [probeBytes, total) ----
        val queue = ConcurrentLinkedQueue<WorkItem>()
        SegmentPlanner.plan(
            start = probeBytes, endExclusive = total,
            maxSegments = workers * SEGMENTS_PER_WORKER,
        ).forEach { queue.add(WorkItem(it)) }

        val bytesDone = AtomicLong(probeBytes)
        val abortReason = AtomicReference<String?>(null)
        val ifRangeHeaders = buildMap {
            putAll(spec.headers)
            val etag = metadata.etag
            val lastMod = metadata.lastModified
            if (etag != null) put("If-Range", etag)
            else if (lastMod != null) put("If-Range", lastMod)
        }

        val raf = RandomAccessFile(partFile, "rw")
        val channel = raf.channel
        val transferStart = System.nanoTime()
        var lastProgressBytes = probeBytes
        var lastProgressAt = transferStart

        val abort: String? = try {
            supervisorScope {
                val workerJobs = List(workers) {
                    launch {
                        workerLoop(
                            spec = spec, queue = queue, channel = channel,
                            total = total, ifRangeHeaders = ifRangeHeaders,
                            bytesDone = bytesDone, abortReason = abortReason,
                        )
                    }
                }
                val progressJob = launch {
                    while (true) {
                        delay(progressIntervalMs)
                        val now = System.nanoTime()
                        val done = bytesDone.get()
                        val dt = (now - lastProgressAt) / 1e9
                        val rate =
                            if (dt > 0) ((done - lastProgressBytes) / dt).toLong() else 0L
                        onProgress(DownloadProgress(done, total, rate))
                        lastProgressBytes = done
                        lastProgressAt = now
                    }
                }
                workerJobs.joinAll()
                progressJob.cancel()
                abortReason.get()
            }
        } finally {
            runCatching { channel.close() }
            runCatching { raf.close() }
        }

        // ---- Reconcile: fallback only with no writers alive (§08) ----
        when (abort) {
            null -> { /* all segments committed */ }
            "range-not-honored", "range-rejected", "range-mismatch" ->
                return@withContext singleStream.download(spec, onProgress, onHeaders)
            else ->
                return@withContext DownloadResult.Failed(
                    null, "Parallel transfer failed: $abort"
                )
        }

        // Throwing here (not deleting) when cancelled preserves .part (§11).
        currentCoroutineContext().ensureActive()
        if (bytesDone.get() != total) {
            partFile.delete()
            return@withContext DownloadResult.Failed(
                null, "Incomplete coverage: ${bytesDone.get()} of $total bytes"
            )
        }

        // ---- VERIFYING (§01): sequential re-read for SHA-256 ----
        val verifyStart = System.nanoTime()
        RandomAccessFile(partFile, "rw").use { it.fd.sync() } // durability (§10)
        val digest = MessageDigest.getInstance("SHA-256")
        partFile.inputStream().use { input ->
            val buffer = ByteArray(SingleStreamDownloader.BUFFER_SIZE)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n == -1) break
                digest.update(buffer, 0, n)
            }
        }
        val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
        val expected = spec.expectedSha256
        if (expected != null && !expected.equals(sha256, ignoreCase = true)) {
            partFile.delete()
            return@withContext DownloadResult.Failed(
                null, "SHA-256 mismatch: expected $expected, got $sha256"
            )
        }
        val verifyEnd = System.nanoTime()

        // ---- PUBLISHING (§10) ----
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
            bytesDownloaded = total,
            totalBytes = total,
            elapsedMs = ms(totalEnd - startedAt),
            metadata = metadata,
            timings = TransferTimings(
                headersMs = ms(headersAt - startedAt),
                firstByteMs = if (probeFirstByteAt > 0) {
                    ms(probeFirstByteAt - headersAt)
                } else 0L,
                transferMs = ms(verifyStart - transferStart),
                verifyMs = ms(verifyEnd - verifyStart),
                publishMs = ms(totalEnd - publishStart),
                totalMs = ms(totalEnd - startedAt),
            ),
        )
    }

    private sealed interface ProbeOutcome {
        data class WholeFile(val response: TransportResponse) : ProbeOutcome
        data class Partial(
            val response: TransportResponse,
            val range: ContentRangeValue,
        ) : ProbeOutcome
        data class Fallback(val reason: String) : ProbeOutcome
        data class HardFail(val result: DownloadResult) : ProbeOutcome
    }

    /** One worker: pull segments until the queue is empty or an abort fires. */
    private suspend fun workerLoop(
        spec: DownloadSpec,
        queue: ConcurrentLinkedQueue<WorkItem>,
        channel: FileChannel,
        total: Long,
        ifRangeHeaders: Map<String, String>,
        bytesDone: AtomicLong,
        abortReason: AtomicReference<String?>,
    ) {
        while (true) {
            if (abortReason.get() != null) return
            val item = queue.poll() ?: return
            val seg = item.segment
            var committed = 0L

            try {
                transport.execute(
                    url = spec.url,
                    headers = ifRangeHeaders,
                    rangeInclusive = seg.httpRange,
                    job = currentCoroutineContext().job,
                ).use { resp ->
                    when {
                        resp.code == 206 -> {
                            val cr = ContentRangeParser.parse(resp.header("Content-Range"))
                            if (cr == null || cr.start != seg.start ||
                                cr.endInclusive != seg.endExclusive - 1 ||
                                cr.total != total
                            ) {
                                // Bounds/total mismatch → resource changed or
                                // broken server: never combine versions (§08).
                                abortReason.set("range-mismatch")
                                return
                            }
                            val buffer = ByteArray(SingleStreamDownloader.BUFFER_SIZE)
                            // Never read past the promised segment end (§08).
                            while (committed < seg.length) {
                                if (abortReason.get() != null) return
                                currentCoroutineContext().ensureActive()
                                val want = minOf(
                                    buffer.size.toLong(), seg.length - committed
                                ).toInt()
                                val n = resp.body.read(buffer, 0, want)
                                if (n == -1) break
                                var off = 0
                                while (off < n) {
                                    currentCoroutineContext().ensureActive()
                                    val w = channel.write(
                                        ByteBuffer.wrap(buffer, off, n - off),
                                        seg.start + committed + off,
                                    )
                                    off += w
                                }
                                committed += n
                                bytesDone.addAndGet(n.toLong())
                            }
                            if (committed != seg.length) {
                                // Truncated range body → requeue remainder.
                                throw IOException(
                                    "truncated range: $committed/${seg.length}"
                                )
                            }
                        }

                        resp.code == 200 -> {
                            abortReason.set("range-not-honored")
                            return
                        }

                        resp.code == 416 -> {
                            abortReason.set("range-rejected")
                            return
                        }

                        resp.code == 429 || resp.code == 503 -> {
                            val backoffSec = resp.header("Retry-After")?.toLongOrNull()
                                ?: (1L shl minOf(item.retries, 5))
                            delay(backoffSec.coerceAtMost(30) * 1000)
                            handleFailure(
                                queue, seg, committed, item, abortReason,
                                reason = "http-${resp.code}",
                            )
                            return
                        }

                        else -> {
                            abortReason.set("http-${resp.code}")
                            return
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                // Connection dropped mid-range: coordinated requeue of only
                // the uncommitted remainder (§08 safe work redistribution).
                handleFailure(
                    queue, seg, committed, item, abortReason,
                    reason = "io: ${e.message ?: e.javaClass.simpleName}",
                )
                return
            }
        }
    }

    /**
     * Bounded retry: requeue the uncommitted remainder with retries+1, or
     * abort the whole download when the budget is exhausted (§11 no storms).
     */
    private fun handleFailure(
        queue: ConcurrentLinkedQueue<WorkItem>,
        seg: Segment,
        committed: Long,
        item: WorkItem,
        abortReason: AtomicReference<String?>,
        reason: String,
    ) {
        if (item.retries + 1 >= MAX_SEGMENT_RETRIES) {
            abortReason.compareAndSet(null, "$reason (retries exhausted)")
            return
        }
        if (committed < seg.length) {
            queue.add(WorkItem(seg.progressed(committed), item.retries + 1))
        } else {
            // Fully committed but errored after: nothing to redo.
        }
    }
}
