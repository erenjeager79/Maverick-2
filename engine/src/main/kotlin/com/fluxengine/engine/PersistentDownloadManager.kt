package com.fluxengine.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * FLUX CONTROLLER (§05): the authoritative state controller over a
 * [DownloadStore] — enqueue, pause, resume, cancel, retry, restart,
 * observe, observeAll — with generation identifiers, duplicate-execution
 * guards and crash-safe persistence (§11).
 *
 * Semantics:
 *  - One active job per download id (§05 prevent duplicate execution).
 *  - Every run bumps `generation`; store writes from a run are dropped when
 *    the record's generation moved on (stale-worker rejection, §05).
 *  - Pause: cancel the job, keep `.part` + committed ranges (§11).
 *  - Cancel: stop writers first, then delete partial data (§05).
 *  - Crash/scope death: record stays in its in-flight state — the next
 *    [recoverAll] classifies it via [RecoveryPlanner].
 *  - Failures go through [RetryPolicy] (bounded, exponential, jitter,
 *    Retry-After) before landing in FAILED (§11 no storms).
 */
class PersistentDownloadManager(
    private val store: DownloadStore,
    private val scope: CoroutineScope,
    private val downloader: SegmentedDownloader,
    private val retryPolicy: RetryPolicy = RetryPolicy(),
    private val autoResumeOnStart: Boolean = true,
    private val now: () -> Long = System::currentTimeMillis,
    /**
     * Storage precheck (§10 low-storage protection): receives the
     * destination directory; false → WAITING_FOR_STORAGE, re-checked on
     * every resume/recovery attempt.
     */
    private val storageCheck: (File) -> Boolean = { true },
    /** Fires when the active-job set becomes non-empty / empty (service hook). */
    private val onActiveChanged: (Boolean) -> Unit = {},
) {

    /** Serialized record read-modify-write (progress/headers/state races). */
    private val recordMutex = Mutex()
    private val jobs = ConcurrentHashMap<Long, Job>()
    private val retryJobs = ConcurrentHashMap<Long, Job>()
    private val pauseRequested = ConcurrentHashMap<Long, Boolean>()
    private val cancelRequested = ConcurrentHashMap<Long, Boolean>()
    private val parkRequested = ConcurrentHashMap<Long, Boolean>()

    data class EnqueueRequest(
        val url: String,
        val destination: File,
        val headers: Map<String, String> = emptyMap(),
        val expectedSha256: String? = null,
    )

    fun observeAll(): Flow<List<DownloadRecord>> = store.observeAll()

    suspend fun get(id: Long): DownloadRecord? = store.get(id)

    fun isActive(id: Long): Boolean = jobs[id]?.isActive == true

    fun activeCount(): Int = jobs.size + retryJobs.size

    // ------------------------------------------------------------------
    // §05 operations
    // ------------------------------------------------------------------

    /** Insert + start. Returns the new download id. */
    suspend fun enqueue(request: EnqueueRequest): Long {
        val ts = now()
        val id = store.insert(
            DownloadRecord(
                url = request.url,
                headers = request.headers,
                destinationPath = request.destination.absolutePath,
                expectedSha256 = request.expectedSha256,
                state = FluxState.QUEUED,
                createdAtMs = ts,
                updatedAtMs = ts,
            )
        )
        launchRun(id, allowResume = false)
        return id
    }

    /** Pause: stop writers, keep `.part` and committed ranges (§05/§11). */
    fun pause(id: Long) {
        if (jobs[id] != null) {
            pauseRequested[id] = true
            jobs[id]?.cancel()
        } else {
            retryJobs.remove(id)?.cancel()
            scope.launch {
                updateRecord(id) { r ->
                    if (r.state in setOf(FluxState.RETRY_WAIT, FluxState.QUEUED)) {
                        r.copy(state = FluxState.PAUSED)
                    } else r
                }
                // Re-check: a run may have started concurrently.
                if (jobs[id] != null) {
                    pauseRequested[id] = true
                    jobs[id]?.cancel()
                }
            }
        }
    }

    fun pauseAll() {
        jobs.keys.forEach { pause(it) }
        retryJobs.keys.forEach { pause(it) }
    }

    /**
     * Resume a paused/interrupted/failed task. No-op while a run is active
     * (§05 simultaneous resume prevention).
     */
    fun resume(id: Long) {
        if (jobs[id]?.isActive == true) return
        retryJobs.remove(id)?.cancel()
        launchRun(id, allowResume = true)
    }

    /**
     * Cancel: stop all writers FIRST, then delete partial data (§05 —
     * never delete while writers are live).
     */
    fun cancel(id: Long) {
        val job = jobs[id]
        if (job != null) {
            cancelRequested[id] = true
            job.cancel()
        } else {
            retryJobs.remove(id)?.cancel()
            scope.launch {
                cleanupPartial(id)
                updateRecord(id) { it.copy(state = FluxState.CANCELLED) }
                // Re-check: a run may have started concurrently.
                if (jobs[id] != null) {
                    cancelRequested[id] = true
                    jobs[id]?.cancel()
                }
            }
        }
    }

    /** Retry a FAILED task: reset budget, start fresh or resume (§11). */
    fun retry(id: Long) {
        if (jobs[id]?.isActive == true) return
        retryJobs.remove(id)?.cancel()
        scope.launch {
            updateRecord(id) { r ->
                r.copy(state = FluxState.QUEUED, retryCount = 0, nextRetryAtMs = 0L)
            }
            launchRun(id, allowResume = true)
        }
    }

    /**
     * Restart from scratch: stop writers, wipe partial data and committed
     * ranges, clear stale validators (identity must be re-established).
     */
    fun restart(id: Long) {
        val job = jobs[id]
        if (job != null) {
            cancelRequested[id] = true
            job.cancel()
            // The cancellation handler cleans up; a follow-up run starts it.
            scope.launch {
                // Wait for the old job to fully stop (writers reconciled).
                job.join()
                resetForRestart(id)
                launchRun(id, allowResume = false)
            }
        } else {
            retryJobs.remove(id)?.cancel()
            scope.launch {
                resetForRestart(id)
                launchRun(id, allowResume = false)
            }
        }
    }

    /**
     * Classify every persisted record after process death / device restart
     * (§11) and start the resume candidates.
     */
    suspend fun recoverAll(autoResume: Boolean = autoResumeOnStart) {
        val records = store.observeAll().first()
        val decisions = RecoveryPlanner.plan(records, autoResume)
        for (d in decisions) {
            when (d.action) {
                RecoveryPlanner.Action.LEAVE -> Unit
                RecoveryPlanner.Action.MARK_INTERRUPTED -> updateRecord(d.id) { r ->
                    r.copy(
                        state = FluxState.FAILED,
                        errorMessage = RecoveryPlanner.INTERRUPTED_MESSAGE,
                    )
                }
                RecoveryPlanner.Action.RESUME -> {
                    updateRecord(d.id) { r ->
                        r.copy(generation = r.generation + 1, state = FluxState.QUEUED)
                    }
                    launchRun(d.id, allowResume = true)
                }
            }
        }
    }

    /**
     * Network lost (§11 Wi-Fi/mobile transitions): stop active writers and
     * park every unfinished task in WAITING_FOR_NETWORK — durable ranges
     * are kept; [resumeWaitingFor] restores them when connectivity returns.
     */
    fun parkActiveForNetwork() {
        jobs.forEach { (id, job) ->
            parkRequested[id] = true
            job.cancel()
        }
        retryJobs.keys.forEach { retryJobs.remove(it)?.cancel() }
        scope.launch {
            store.observeAll().first()
                .filter {
                    it.state in setOf(
                        FluxState.QUEUED, FluxState.RETRY_WAIT,
                        FluxState.DOWNLOADING, FluxState.PAUSING,
                    )
                }
                .forEach { r ->
                    updateRecord(r.id) { rec ->
                        rec.copy(
                            state = FluxState.WAITING_FOR_NETWORK,
                            updatedAtMs = now(),
                        )
                    }
                }
        }
    }

    /** Resume every resumable record (notification RESUME ALL, §14). */
    suspend fun resumeAll() {
        store.observeAll().first()
            .filter {
                it.state in setOf(
                    FluxState.PAUSED, FluxState.RETRY_WAIT,
                    FluxState.WAITING_FOR_NETWORK, FluxState.WAITING_FOR_STORAGE,
                    FluxState.WAITING_FOR_PERMISSION, FluxState.QUEUED,
                )
            }
            .forEach { resume(it.id) }
    }

    /** Resume everything parked in [state] (e.g. network came back, §11). */
    suspend fun resumeWaitingFor(state: FluxState) {
        store.observeAll().first()
            .filter { it.state == state }
            .forEach { launchRun(it.id, allowResume = true) }
    }

    /** Stop scheduling; running jobs are cancelled (scope teardown). */
    fun shutdown() {
        retryJobs.values.forEach { it.cancel() }
        jobs.values.forEach { it.cancel() }
    }

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    private fun launchRun(id: Long, allowResume: Boolean) {
        // Atomic per-id guard: concurrent resume/wakeup can't double-start
        // (§05 prevent duplicate execution).
        var newJob: Job? = null
        jobs.compute(id) { _, existing ->
            if (existing?.isActive == true) {
                existing
            } else {
                val job = scope.launch { runDownload(id, allowResume) }
                newJob = job
                job
            }
        }
        val job = newJob ?: return // already active
        onActiveChanged(true)
        job.invokeOnCompletion {
            if (jobs.remove(id, job)) {
                if (jobs.isEmpty() && retryJobs.isEmpty()) onActiveChanged(false)
            }
        }
    }

    private suspend fun runDownload(id: Long, allowResume: Boolean) {
        val initial = store.get(id) ?: return
        if (initial.state in setOf(FluxState.COMPLETED, FluxState.CANCELLED)) return

        val destination = File(initial.destinationPath)

        // Storage precheck before touching anything (§10).
        if (!storageCheck(destination.parentFile ?: destination)) {
            updateRecord(id) { r ->
                r.copy(
                    state = FluxState.WAITING_FOR_STORAGE,
                    errorMessage = "Insufficient storage space",
                    updatedAtMs = now(),
                )
            }
            return
        }

        // Generation bump invalidates any stale writer (§05).
        val gen = initial.generation + 1
        updateRecord(id) {
            it.copy(
                generation = gen,
                state = FluxState.DOWNLOADING,
                errorMessage = null,
                updatedAtMs = now(),
            )
        }

        val record = store.get(id) ?: return
        val spec = DownloadSpec(
            url = record.url,
            destination = destination,
            headers = record.headers,
            expectedSha256 = record.expectedSha256,
        )
        val resumeState = if (allowResume) buildResumeState(id, record) else null

        try {
            val result = downloader.download(
                spec = spec,
                onProgress = { p ->
                    updateRecordIfCurrent(id, gen) { r ->
                        r.copy(
                            bytesDownloaded = p.bytesDownloaded,
                            totalBytes = if (p.totalBytes >= 0) p.totalBytes else r.totalBytes,
                            updatedAtMs = now(),
                        )
                    }
                },
                onHeaders = { m ->
                    updateRecordIfCurrent(id, gen) { r ->
                        r.copy(
                            totalBytes = if (m.contentLength >= 0) m.contentLength else r.totalBytes,
                            etag = m.etag ?: r.etag,
                            lastModified = m.lastModified ?: r.lastModified,
                            fileName = m.fileName ?: r.fileName,
                            updatedAtMs = now(),
                        )
                    }
                },
                resume = resumeState,
                onSegmentDone = { seg ->
                    store.upsertSegment(
                        SegmentRecord(
                            downloadId = id,
                            start = seg.start,
                            endExclusive = seg.endExclusive,
                            committed = seg.length, // reported post-force (§11)
                        )
                    )
                },
            )
            if (!currentGeneration(id, gen)) return // stale run — discard

            when (result) {
                is DownloadResult.Success -> updateRecord(id) { r ->
                    r.copy(
                        state = FluxState.COMPLETED,
                        bytesDownloaded = result.bytesDownloaded,
                        totalBytes = result.totalBytes,
                        sha256 = result.sha256,
                        fileName = result.metadata?.fileName ?: r.fileName,
                        errorMessage = null,
                        updatedAtMs = now(),
                    )
                }
                is DownloadResult.Failed -> handleFailure(id, gen, result)
                DownloadResult.Cancelled -> Unit // handled by cancel path
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                when {
                    pauseRequested.remove(id) == true ->
                        updateRecord(id) { r ->
                            r.copy(state = FluxState.PAUSED, updatedAtMs = now())
                        }
                    cancelRequested.remove(id) == true -> {
                        // Writers have stopped (we ARE the writer's scope) —
                        // now it is safe to delete partial data (§05).
                        cleanupPartial(id)
                        updateRecord(id) { r ->
                            r.copy(state = FluxState.CANCELLED, updatedAtMs = now())
                        }
                    }
                    parkRequested.remove(id) == true ->
                        // Network transition (§11): keep durable state, wait.
                        updateRecord(id) { r ->
                            r.copy(
                                state = FluxState.WAITING_FOR_NETWORK,
                                updatedAtMs = now(),
                            )
                        }
                    // Scope/process shutdown: leave the in-flight state —
                    // recoverAll() classifies it after restart (§11).
                    else -> Unit
                }
            }
        }
    }

    private suspend fun handleFailure(id: Long, gen: Long, result: DownloadResult.Failed) {
        if (!currentGeneration(id, gen)) {
            // TEMP DIAGNOSTIC breadcrumb (-2 = stale generation path).
            updateRecord(id) { it.copy(nextRetryAtMs = -2L) }
            return
        }
        val retryable = result.httpCode == null ||
            result.httpCode in setOf(408, 425, 429, 500, 502, 503, 504)

        updateRecord(id) { r ->
            if (retryable && retryPolicy.shouldRetry(r.retryCount)) {
                val count = r.retryCount + 1
                val retryAfter = parseRetryAfterSeconds(result.message)
                r.copy(
                    state = FluxState.RETRY_WAIT,
                    retryCount = count,
                    nextRetryAtMs = retryPolicy.nextRetryAtMs(now(), count, retryAfter),
                    errorMessage = result.message,
                    updatedAtMs = now(),
                )
            } else {
                // TEMP DIAGNOSTIC breadcrumb (-1 = permanent/FAILED branch).
                r.copy(
                    state = FluxState.FAILED,
                    nextRetryAtMs = -1L,
                    errorMessage = result.message,
                    updatedAtMs = now(),
                )
            }
        }

        val after = store.get(id) ?: return
        if (after.state == FluxState.RETRY_WAIT && after.generation == gen) {
            val waitMs = (after.nextRetryAtMs - now()).coerceAtLeast(1L)
            val wakeup = scope.launch {
                delay(waitMs)
                if (currentGeneration(id, gen) &&
                    store.get(id)?.state == FluxState.RETRY_WAIT
                ) {
                    launchRun(id, allowResume = true)
                }
            }
            retryJobs[id] = wakeup
            wakeup.invokeOnCompletion { retryJobs.remove(id, wakeup) }
        }
    }

    private fun parseRetryAfterSeconds(message: String?): Long? {
        val m = message ?: return null
        if (!m.contains("retry-after=")) return null
        return m.substringAfter("retry-after=").toLongOrNull()
    }

    /** Durable committed ranges → resume input (§11); null = fresh run. */
    private suspend fun buildResumeState(id: Long, record: DownloadRecord): ResumeState? {
        if (record.totalBytes <= 0) return null
        if (record.etag == null && record.lastModified == null) return null
        val done = store.segmentsFor(id)
            .filter { it.isDone }
            .map { it.asSegment() }
        if (done.isEmpty()) return null
        return ResumeState(
            totalBytes = record.totalBytes,
            etag = record.etag,
            lastModified = record.lastModified,
            doneSegments = done,
        )
    }

    private suspend fun cleanupPartial(id: Long) {
        val record = store.get(id) ?: return
        val dest = File(record.destinationPath)
        File(dest.parentFile, dest.name + ".part").delete()
        store.clearSegments(id)
    }

    private suspend fun resetForRestart(id: Long) {
        cleanupPartial(id)
        updateRecord(id) { r ->
            r.copy(
                state = FluxState.QUEUED,
                bytesDownloaded = 0L,
                totalBytes = -1L,
                sha256 = null,
                etag = null,
                lastModified = null,
                retryCount = 0,
                nextRetryAtMs = 0L,
                errorMessage = null,
                updatedAtMs = now(),
            )
        }
    }

    private suspend fun currentGeneration(id: Long, gen: Long): Boolean =
        store.get(id)?.generation == gen

    /** Read-modify-write under the record mutex (lost-update protection). */
    private suspend fun updateRecord(id: Long, transform: (DownloadRecord) -> DownloadRecord) {
        recordMutex.withLock {
            val rec = store.get(id) ?: return
            store.update(transform(rec))
        }
    }

    private suspend fun updateRecordIfCurrent(
        id: Long, gen: Long, transform: (DownloadRecord) -> DownloadRecord,
    ) {
        recordMutex.withLock {
            val rec = store.get(id) ?: return
            if (rec.generation != gen) return // stale run rejected (§05)
            store.update(transform(rec))
        }
    }
}
