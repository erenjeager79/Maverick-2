package com.fluxengine.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Durable resume input (spec §11): total size, resource validators and the
 * exact committed ranges restored from persistence after process death.
 */
data class ResumeState(
    val totalBytes: Long,
    val etag: String?,
    val lastModified: String?,
    val doneSegments: List<Segment>,
) {
    /**
     * Identity must be establishable before any durable byte is trusted
     * (§11: use strong validators; restart safely otherwise).
     */
    fun canResume(): Boolean =
        totalBytes > 0 &&
            (etag != null || lastModified != null) &&
            doneSegments.any { it.length > 0 }
}

/**
 * FLUX SCHEDULER — segmented parallel range downloader (spec §04/§08/§11).
 *
 * Modes:
 *  - **Fresh**: 1 MiB probe → 200/whole-206 reuse as single (§06), partial
 *    window + worker pool over dynamic bounded segments, 416/invalid →
 *    fresh single fallback.
 *  - **Resume** ([ResumeState]): gaps = complement of durable committed
 *    ranges; a `bytes=0-0` If-Range identity probe validates the resource
 *    before any existing byte is kept (mismatch/200/416 → safe restart via
 *    fresh single stream). Workers fetch only the gaps.
 *
 * Invariants: every 206 must echo exact bounds + total; any 200/416/
 * mismatch aborts all workers and restarts single — bytes of different
 * resource versions are never combined (§08). Completion: on-disk coverage
 * == total → sequential SHA-256 re-read → fsync → publish rename (§01/§10).
 * [onSegmentDone] fires only after `FileChannel.force` — persisted ranges
 * are durable, never optimistic (§11).
 */
class SegmentedDownloader(
    transport: HttpTransport = OkHttpTransport(),
    workers: Int = 4,
    private val progressIntervalMs: Long = 200L,
    /** §09 adaptive tuning; null = fixed worker count. */
    @Volatile var adaptive: AdaptiveController? = null,
    /** Measurement window for adaptive decisions (small in tests). */
    private val adaptiveWindowMs: Long = 1_000L,
) {
    /** Fixed-mode worker count (and adaptive planning pool seed). */
    @Volatile var workers: Int = workers

    /** Test/debug hook: every adaptive window (stats, decision). */
    @Volatile
    var onWindowDecision:
        ((AdaptiveController.WindowStats, AdaptiveController.Decision) -> Unit)? = null

    /** Apply the user's workers mode (§09): AUTO → adaptive; "N" → fixed. */
    fun configureWorkers(mode: String) {
        if (mode.equals("AUTO", ignoreCase = true)) {
            if (adaptive == null) adaptive = AdaptiveController()
        } else {
            adaptive = null
            mode.toIntOrNull()?.let { workers = it.coerceIn(1, 16) }
        }
    }

    companion object {
        /** Probe window: first 1 MiB (bounded startup cost, learns total). */
        const val PROBE_WINDOW_BYTES = 1L * 1024 * 1024

        /** Codes that mean "try again later", never "discard state" (§11). */
        private val TRANSIENT_CODES = setOf(408, 425, 429, 500, 502, 503, 504)

        /** Segments per worker: small dynamically pulled ranges (§08). */
        const val SEGMENTS_PER_WORKER = 4

        /** Bounded retry budget per segment (§11 full budgets come with D). */
        const val MAX_SEGMENT_RETRIES = 3
    }

    private class WorkItem(val segment: Segment, val retries: Int = 0)

    internal val singleStream =
        SingleStreamDownloader(transport = transport, progressIntervalMs = progressIntervalMs)

    /**
     * §10 bounded reusable buffers: max workers (16) + probe + hash headroom.
     * One buffer per concurrent user; borrowed with try/finally everywhere.
     */
    internal val buffers = BufferPool(
        bufferSize = SingleStreamDownloader.BUFFER_SIZE,
        capacity = 18,
    )

    /**
     * Active HTTP transport (§07/§16). Volatile: FluxApp swaps it only
     * while no transfer is active ("do not switch transports during an
     * active response"), so a run observes one consistent transport from
     * probe to completion.
     */
    @Volatile
    var transport: HttpTransport = transport
        private set

    /** Apply a new transport (checkpoint G). Callers must swap only when idle. */
    fun useTransport(newTransport: HttpTransport) {
        transport = newTransport
    }

    /**
     * Learned starting guidance (§12): recommended worker count for the
     * next AUTO-mode transfer. Applied to gap planning only — the adaptive
     * scheduler keeps governing live slots, so exploration stays
     * conservative until its own windows confirm the guidance.
     */
    @Volatile
    var learningPrior: Int? = null
        private set

    fun setLearningPrior(workers: Int?) {
        learningPrior = workers?.coerceIn(1, 16)
    }

    suspend fun download(
        spec: DownloadSpec,
        onProgress: suspend (DownloadProgress) -> Unit = {},
        onHeaders: suspend (ResponseMetadata) -> Unit = {},
        resume: ResumeState? = null,
        onSegmentDone: suspend (Segment) -> Unit = {},
    ): DownloadResult = downloadInternal(spec, onProgress, onHeaders, resume, onSegmentDone)

    suspend fun downloadCatching(
        spec: DownloadSpec,
        onProgress: suspend (DownloadProgress) -> Unit = {},
        onHeaders: suspend (ResponseMetadata) -> Unit = {},
        resume: ResumeState? = null,
        onSegmentDone: suspend (Segment) -> Unit = {},
    ): DownloadResult = try {
        download(spec, onProgress, onHeaders, resume, onSegmentDone)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        if (!currentCoroutineContext().isActive) DownloadResult.Cancelled
        else DownloadResult.Failed(null, "${e.javaClass.simpleName}: ${e.message ?: "I/O error"}")
    }

    private suspend fun downloadInternal(
        spec: DownloadSpec,
        onProgress: suspend (DownloadProgress) -> Unit,
        onHeaders: suspend (ResponseMetadata) -> Unit,
        resume: ResumeState?,
        onSegmentDone: suspend (Segment) -> Unit,
    ): DownloadResult = withContext(Dispatchers.IO) {
        if (resume != null && resume.canResume()) {
            return@withContext resumeFlow(
                spec, resume, onProgress, onHeaders, onSegmentDone,
            )
        }
        if (workers <= 1) {
            return@withContext singleStream.download(spec, onProgress, onHeaders)
        }
        freshFlow(spec, onProgress, onHeaders, onSegmentDone)
    }

    // ------------------------------------------------------------------
    // Fresh download: probe → workers → finish
    // ------------------------------------------------------------------

    private suspend fun freshFlow(
        spec: DownloadSpec,
        onProgress: suspend (DownloadProgress) -> Unit,
        onHeaders: suspend (ResponseMetadata) -> Unit,
        onSegmentDone: suspend (Segment) -> Unit,
    ): DownloadResult = withContext(Dispatchers.IO) {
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
                    // Surface Retry-After so FLUX's policy can honor it (§11).
                    val ra = probe.header("Retry-After")
                        ?.takeIf { it.matches(Regex("\\d+")) }
                        ?.let { " retry-after=$it" } ?: ""
                    val failed = DownloadResult.Failed(
                        probe.code, "HTTP ${probe.code} ${probe.message}$ra"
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

            is ProbeOutcome.Partial -> partialToWorkers(
                spec, outcome, startedAt, partFile, destination,
                onProgress, onHeaders, onSegmentDone,
            )
        }
    }

    private suspend fun partialToWorkers(
        spec: DownloadSpec,
        partial: ProbeOutcome.Partial,
        startedAt: Long,
        partFile: File,
        destination: File,
        onProgress: suspend (DownloadProgress) -> Unit,
        onHeaders: suspend (ResponseMetadata) -> Unit,
        onSegmentDone: suspend (Segment) -> Unit,
    ): DownloadResult = withContext(Dispatchers.IO) {
        val response = partial.response
        val total = partial.range.total!!
        val probeBytesExpected = partial.range.endInclusive + 1L

        val metadata = metadataFromResponse(response, total, acceptRanges = true)
        onHeaders(metadata)
        val headersAt = System.nanoTime()

        // ---- Write the probe window (sequential, offset 0) ----
        var probeBytes = 0L
        var probeFirstByteAt = 0L
        val buffer = buffers.borrow()
        try {
            response.body.use { input ->
                FileOutputStream(partFile).use { fos ->
                    val channel = fos.channel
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
            buffers.giveBack(buffer)
            response.close()
        }

        if (probeBytes != probeBytesExpected) {
            // Server under-delivered the promised range → fall back safely.
            return@withContext singleStream.download(spec, onProgress, onHeaders)
        }
        // Durable checkpoint: probe window is fsynced → report it (§11).
        onSegmentDone(Segment(0L, probeBytes))
        onProgress(DownloadProgress(probeBytes, total, 0L))

        // ---- Phase 2: parallel workers on [probeBytes, total) ----
        val queue = ConcurrentLinkedQueue<WorkItem>()
        val plannedPool =
            if (adaptive != null) (learningPrior ?: adaptive!!.maxWorkers) else workers
        SegmentPlanner.plan(
            start = probeBytes, endExclusive = total,
            maxSegments = plannedPool * SEGMENTS_PER_WORKER,
        ).forEach { queue.add(WorkItem(it)) }

        val bytesDone = AtomicLong(probeBytes)
        val transferStart = System.nanoTime()

        val abort = runWorkers(
            spec = spec, queue = queue, total = total,
            ifRangeHeaders = withValidators(spec, metadata.etag, metadata.lastModified),
            bytesDone = bytesDone, onProgress = onProgress,
            onSegmentDone = onSegmentDone, initialDone = probeBytes,
        )

        return@withContext reconcileAndFinish(
            abort = abort, spec = spec, partFile = partFile,
            destination = destination, total = total, metadata = metadata,
            startedAt = startedAt, headersAt = headersAt,
            transferStart = transferStart, probeFirstByteAt = probeFirstByteAt,
            onProgress = onProgress, onHeaders = onHeaders,
        )
    }

    // ------------------------------------------------------------------
    // Resume: identity probe over gaps of durable committed ranges (§11)
    // ------------------------------------------------------------------

    private suspend fun resumeFlow(
        spec: DownloadSpec,
        resume: ResumeState,
        onProgress: suspend (DownloadProgress) -> Unit,
        onHeaders: suspend (ResponseMetadata) -> Unit,
        onSegmentDone: suspend (Segment) -> Unit,
    ): DownloadResult = withContext(Dispatchers.IO) {
        val startedAt = System.nanoTime()
        val destination = spec.destination
        val partFile = File(destination.parentFile, destination.name + ".part")
        val total = resume.totalBytes
        val gaps = SegmentPlanner.remaining(resume.doneSegments, 0L, total)
        val durableBytes = total - gaps.sumOf { it.length }

        // Everything durable already: verify + publish without any network.
        if (gaps.isEmpty()) {
            if (!partFile.exists() || partFile.length() != total) {
                // The process may have died between rename and the record
                // update (§11): the published destination already holds the
                // verified bytes — accept it instead of failing a download
                // that actually finished.
                if (!partFile.exists() && destination.exists() &&
                    destination.length() == total
                ) {
                    val metadata = resumeMetadata(spec, resume, startedAt, acceptRanges = true)
                    onHeaders(metadata)
                    onProgress(DownloadProgress(total, total, 0L))
                    val sha = hashFile(destination)
                    val endNs = System.nanoTime()
                    val ms = { ns: Long -> ns / 1_000_000 }
                    return@withContext DownloadResult.Success(
                        file = destination,
                        sha256 = sha,
                        bytesDownloaded = total,
                        totalBytes = total,
                        elapsedMs = ms(endNs - startedAt),
                        metadata = metadata,
                        timings = TransferTimings(
                            headersMs = 0L, firstByteMs = 0L, transferMs = 0L,
                            verifyMs = ms(endNs - startedAt), publishMs = 0L,
                            totalMs = ms(endNs - startedAt),
                        ),
                    )
                }
                partFile.delete()
                return@withContext DownloadResult.Failed(
                    null, "Durable ranges claim full coverage but .part is missing/short"
                )
            }
            val metadata = resumeMetadata(spec, resume, startedAt, acceptRanges = true)
            onHeaders(metadata)
            onProgress(DownloadProgress(total, total, 0L))
            return@withContext verifyAndPublish(
                partFile, destination, spec, total, metadata,
                startedAt, headersAt = startedAt, transferStart = startedAt,
                probeFirstByteAt = 0L,
            )
        }

        // ---- Identity probe: cheap 1-byte range with If-Range (§11) ----
        val identity = try {
            transport.execute(
                url = spec.url,
                headers = withValidators(spec, resume.etag, resume.lastModified),
                rangeInclusive = 0L..0L,
                job = currentCoroutineContext().job,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            return@withContext DownloadResult.Failed(
                null, "${e.javaClass.simpleName}: ${e.message ?: "I/O error"}"
            )
        }
        var identityTransient: DownloadResult.Failed? = null
        val identityOk = identity.use { resp ->
            val valid = resp.code == 206 &&
                ContentRangeParser.parse(resp.header("Content-Range"))
                    ?.let { it.start == 0L && it.total == total } == true
            if (!valid && resp.code in TRANSIENT_CODES) {
                // Transient error (§11): retry later, KEEP durable state —
                // only version changes may discard the .part.
                val ra = resp.header("Retry-After")
                    ?.takeIf { it.matches(Regex("\\d+")) }
                    ?.let { " retry-after=$it" } ?: ""
                identityTransient = DownloadResult.Failed(
                    resp.code, "HTTP ${resp.code} ${resp.message}$ra"
                )
            }
            valid
        }
        if (identityTransient != null) {
            return@withContext identityTransient!!
        }
        if (!identityOk) {
            // Resource changed, ranges unsupported, or broken server:
            // discard durable state and restart safely with a fresh stream.
            partFile.delete()
            return@withContext singleStream.download(spec, onProgress, onHeaders)
        }

        val metadata = resumeMetadata(spec, resume, startedAt, acceptRanges = true)
        onHeaders(metadata)
        val headersAt = System.nanoTime()
        onProgress(DownloadProgress(durableBytes, total, 0L))

        // ---- Workers over the gaps only ----
        val queue = ConcurrentLinkedQueue<WorkItem>()
        // Fixed mode keeps its historical planning granularity; adaptive
        // plans against the max pool so mid-run growth has ranges to claim.
        val perGap = if (adaptive != null) {
            (learningPrior ?: adaptive!!.maxWorkers) * SEGMENTS_PER_WORKER
        } else {
            workers
        }
        gaps.flatMap { g -> SegmentPlanner.plan(g.start, g.endExclusive, perGap) }
            .forEach { queue.add(WorkItem(it)) }

        val bytesDone = AtomicLong(durableBytes)
        val transferStart = System.nanoTime()

        val abort = runWorkers(
            spec = spec, queue = queue, total = total,
            ifRangeHeaders = withValidators(spec, resume.etag, resume.lastModified),
            bytesDone = bytesDone, onProgress = onProgress,
            onSegmentDone = onSegmentDone, initialDone = durableBytes,
        )

        return@withContext reconcileAndFinish(
            abort = abort, spec = spec, partFile = partFile,
            destination = destination, total = total, metadata = metadata,
            startedAt = startedAt, headersAt = headersAt,
            transferStart = transferStart, probeFirstByteAt = 0L,
            onProgress = onProgress, onHeaders = onHeaders,
        )
    }

    // ------------------------------------------------------------------
    // Shared phases
    // ------------------------------------------------------------------

    private fun withValidators(
        spec: DownloadSpec, etag: String?, lastModified: String?,
    ): Map<String, String> = buildMap {
        putAll(spec.headers)
        if (etag != null) put("If-Range", etag)
        else if (lastModified != null) put("If-Range", lastModified)
    }

    private fun metadataFromResponse(
        response: TransportResponse, total: Long, acceptRanges: Boolean,
    ) = ResponseMetadata(
        finalUrl = response.finalUrl,
        fileName = ContentDisposition.fileName(response.header("Content-Disposition")),
        contentType = response.header("Content-Type"),
        contentLength = total,
        etag = response.header("ETag"),
        lastModified = response.header("Last-Modified"),
        acceptRangesHint = acceptRanges,
        redirectCount = response.redirects,
    )

    private fun resumeMetadata(
        spec: DownloadSpec, resume: ResumeState, startedAt: Long, acceptRanges: Boolean,
    ) = ResponseMetadata(
        finalUrl = spec.url,
        fileName = null,
        contentType = null,
        contentLength = resume.totalBytes,
        etag = resume.etag,
        lastModified = resume.lastModified,
        acceptRangesHint = acceptRanges,
        redirectCount = 0,
    )

    /** Worker pool + progress emitter; returns the abort reason (null = ok). */
    private suspend fun runWorkers(
        spec: DownloadSpec,
        queue: ConcurrentLinkedQueue<WorkItem>,
        total: Long,
        ifRangeHeaders: Map<String, String>,
        bytesDone: AtomicLong,
        onProgress: suspend (DownloadProgress) -> Unit,
        onSegmentDone: suspend (Segment) -> Unit,
        initialDone: Long,
    ): String? = withContext(Dispatchers.IO) {
        val abortReason = AtomicReference<String?>(null)
        val partFile = File(
            spec.destination.parentFile, spec.destination.name + ".part"
        )
        val raf = RandomAccessFile(partFile, "rw")
        val channel = raf.channel
        val transferStart = System.nanoTime()
        var lastProgressBytes = initialDone
        var lastProgressAt = transferStart

        // §09 adaptive wiring: snapshot so a runtime mode switch only
        // affects the next run, never mid-flight state.
        val controller = adaptive
        val target = AtomicInteger(controller?.workers ?: workers)
        val throttleEvents = AtomicInteger(0)
        val storageNanos = AtomicLong(0)

        try {
            supervisorScope {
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

                if (controller == null) {
                    // Fixed pool: unchanged behavior.
                    val workerJobs = List(target.get()) { slot ->
                        launch {
                            workerLoop(
                                spec = spec, queue = queue, channel = channel,
                                total = total, ifRangeHeaders = ifRangeHeaders,
                                bytesDone = bytesDone, abortReason = abortReason,
                                onSegmentDone = onSegmentDone, slot = slot,
                                target = target, throttleEvents = throttleEvents,
                                storageNanos = storageNanos,
                            )
                        }
                    }
                    workerJobs.joinAll()
                } else {
                    // Dynamic pool: workers gate themselves at segment
                    // boundaries; a monitor applies controller decisions
                    // (safe rebalancing — no in-flight segment is lost).
                    val activeSlots = ConcurrentHashMap<Int, Job>()
                    val drained = CompletableDeferred<Unit>()

                    fun CoroutineScope.launchWorker(slot: Int) {
                        val job = launch {
                            workerLoop(
                                spec = spec, queue = queue, channel = channel,
                                total = total, ifRangeHeaders = ifRangeHeaders,
                                bytesDone = bytesDone, abortReason = abortReason,
                                onSegmentDone = onSegmentDone, slot = slot,
                                target = target, throttleEvents = throttleEvents,
                                storageNanos = storageNanos,
                            )
                        }
                        activeSlots[slot] = job
                        job.invokeOnCompletion {
                            activeSlots.remove(slot, job)
                            if (activeSlots.isEmpty()) drained.complete(Unit)
                        }
                    }

                    for (slot in 0 until target.get()) launchWorker(slot)

                    val monitor = launch {
                        var lastBytes = bytesDone.get()
                        var lastAt = System.nanoTime()
                        while (true) {
                            val finished = withTimeoutOrNull(adaptiveWindowMs) {
                                drained.await()
                            }
                            if (finished != null) break
                            val nowB = bytesDone.get()
                            val nowT = System.nanoTime()
                            val elapsedMs = (nowT - lastAt) / 1_000_000
                            val stats = AdaptiveController.WindowStats(
                                usefulBytes = nowB - lastBytes,
                                elapsedMs = elapsedMs,
                                remainingBytes = (total - nowB).coerceAtLeast(0L),
                                workersActive = activeSlots.size,
                                throttleEvents = throttleEvents.getAndSet(0),
                                storageBusyMs = storageNanos.getAndSet(0L) / 1_000_000,
                            )
                            lastBytes = nowB
                            lastAt = nowT
                            when (val d = controller.onWindow(stats)) {
                                AdaptiveController.Decision.Hold -> Unit
                                is AdaptiveController.Decision.SetWorkers -> {
                                    target.set(d.workers)
                                    onWindowDecision?.invoke(stats, d)
                                    // Grow immediately; shrink happens by the
                                    // gate at each worker's next claim.
                                    for (slot in 0 until d.workers) {
                                        val existing = activeSlots[slot]
                                        if (existing == null || !existing.isActive) {
                                            launchWorker(slot)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    monitor.join()
                }

                progressJob.cancel()
                abortReason.get()
            }
        } finally {
            runCatching { channel.close() }
            runCatching { raf.close() }
        }
    }

    /**
     * Abort reconcile → coverage → SHA-256 re-read → publish (§01/§08/§10).
     * Fallbacks happen only with no writers alive.
     */
    private suspend fun reconcileAndFinish(
        abort: String?,
        spec: DownloadSpec,
        partFile: File,
        destination: File,
        total: Long,
        metadata: ResponseMetadata,
        startedAt: Long,
        headersAt: Long,
        transferStart: Long,
        probeFirstByteAt: Long,
        onProgress: suspend (DownloadProgress) -> Unit,
        onHeaders: suspend (ResponseMetadata) -> Unit,
    ): DownloadResult = withContext(Dispatchers.IO) {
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
        verifyAndPublish(
            partFile, destination, spec, total, metadata,
            startedAt, headersAt, transferStart, probeFirstByteAt,
        )
    }

    /** Sequential SHA-256 of a file (cancellation-aware). */
    private suspend fun hashFile(file: File): String = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = buffers.borrow()
        try {
            file.inputStream().use { input ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buffer)
                    if (n == -1) break
                    digest.update(buffer, 0, n)
                }
            }
        } finally {
            buffers.giveBack(buffer)
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** On-disk coverage → fsync → sequential SHA-256 → rename (§01/§10). */
    private suspend fun verifyAndPublish(
        partFile: File,
        destination: File,
        spec: DownloadSpec,
        total: Long,
        metadata: ResponseMetadata,
        startedAt: Long,
        headersAt: Long,
        transferStart: Long,
        probeFirstByteAt: Long,
    ): DownloadResult = withContext(Dispatchers.IO) {
        // Coverage against actual bytes on disk — never trust accounting alone.
        val onDisk = partFile.length()
        if (onDisk != total) {
            partFile.delete()
            return@withContext DownloadResult.Failed(
                null, "Incomplete coverage: $onDisk of $total bytes"
            )
        }

        val verifyStart = System.nanoTime()
        RandomAccessFile(partFile, "rw").use { it.fd.sync() } // durability (§10)
        val sha256 = hashFile(partFile)
        val expected = spec.expectedSha256
        if (expected != null && !expected.equals(sha256, ignoreCase = true)) {
            partFile.delete()
            return@withContext DownloadResult.Failed(
                null, "SHA-256 mismatch: expected $expected, got $sha256"
            )
        }
        val verifyEnd = System.nanoTime()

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

    // ------------------------------------------------------------------
    // Worker loop
    // ------------------------------------------------------------------

    private sealed interface ProbeOutcome {
        data class WholeFile(val response: TransportResponse) : ProbeOutcome
        data class Partial(
            val response: TransportResponse,
            val range: ContentRangeValue,
        ) : ProbeOutcome
        data class Fallback(val reason: String) : ProbeOutcome
        data class HardFail(val result: DownloadResult) : ProbeOutcome
    }

    private suspend fun workerLoop(
        spec: DownloadSpec,
        queue: ConcurrentLinkedQueue<WorkItem>,
        channel: FileChannel,
        total: Long,
        ifRangeHeaders: Map<String, String>,
        bytesDone: AtomicLong,
        abortReason: AtomicReference<String?>,
        onSegmentDone: suspend (Segment) -> Unit,
        slot: Int,
        target: AtomicInteger,
        throttleEvents: AtomicInteger,
        storageNanos: AtomicLong,
    ) {
        // §10 one reusable buffer for this worker's whole lifetime.
        val buffer = buffers.borrow()
        try {
        while (true) {
            if (abortReason.get() != null) return
            // §09 safe rebalancing: an over-provisioned worker steps out at
            // the segment boundary; the monitor relaunches it if the target
            // grows again. Slots below the target never gate out (min ≥ 1).
            if (slot >= target.get()) return
            val item = queue.poll() ?: return
            val seg = item.segment
            var committed = 0L
            // A retryable failure requeues the segment (bounded) and this
            // worker keeps going — exiting here could drain the pool to zero
            // while work is still queued (the whole download would stall
            // short of full coverage).
            var retry = false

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
                                    val wStart = System.nanoTime()
                                    val w = channel.write(
                                        ByteBuffer.wrap(buffer, off, n - off),
                                        seg.start + committed + off,
                                    )
                                    storageNanos.addAndGet(System.nanoTime() - wStart)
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
                            // Durability before reporting (§11): force the
                            // bytes, then let the caller persist the range.
                            val fStart = System.nanoTime()
                            channel.force(false)
                            storageNanos.addAndGet(System.nanoTime() - fStart)
                            onSegmentDone(seg)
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
                            throttleEvents.incrementAndGet() // §09 backpressure
                            val backoffSec = resp.header("Retry-After")?.toLongOrNull()
                                ?: (1L shl minOf(item.retries, 5))
                            delay(backoffSec.coerceAtMost(30) * 1000)
                            handleFailure(
                                queue, seg, committed, item, abortReason,
                                bytesDone, reason = "http-${resp.code}",
                            )
                            retry = true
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
                // Connection dropped mid-range: bounded requeue of the whole
                // segment (§08 safe redistribution; never a coverage hole).
                handleFailure(
                    queue, seg, committed, item, abortReason,
                    bytesDone, reason = "io: ${e.message ?: e.javaClass.simpleName}",
                )
                retry = true
            }
            if (retry) continue
        }
        } finally {
            buffers.giveBack(buffer)
        }
    }

    /**
     * Bounded retry: requeue the **whole** segment with retries+1, or abort
     * the whole download when the budget is exhausted (§11 no storms).
     *
     * Requeueing only the remainder would leave the already-written prefix
     * unreportable — a permanent hole in the reported coverage (segments are
     * only ever reported whole, after force). Partial bytes are re-fetched
     * (idempotent overwrite of the same server range).
     */
    private fun handleFailure(
        queue: ConcurrentLinkedQueue<WorkItem>,
        seg: Segment,
        committed: Long,
        item: WorkItem,
        abortReason: AtomicReference<String?>,
        bytesDone: AtomicLong,
        reason: String,
    ) {
        if (item.retries + 1 >= MAX_SEGMENT_RETRIES) {
            abortReason.compareAndSet(null, "$reason (retries exhausted)")
            return
        }
        if (committed > 0) bytesDone.addAndGet(-committed) // un-count partial
        queue.add(WorkItem(seg, item.retries + 1))
    }
}
