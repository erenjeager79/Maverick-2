package com.fluxengine.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import kotlin.random.Random

/**
 * Checkpoint D — FLUX CONTROLLER over persistence (§05/§11/§20):
 * enqueue→complete, pause keeps durable state, resume continues, cancel
 * cleans up, retry budgets, crash recovery across manager instances,
 * storage parking, duplicate-run guards.
 */
class PersistentDownloadManagerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var store: InMemoryDownloadStore
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = InMemoryDownloadStore()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
    }

    private fun payload(size: Int, seed: Int = 5): ByteArray {
        val rnd = Random(seed)
        return ByteArray(size) { rnd.nextInt(256).toByte() }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun manager(
        retryPolicy: RetryPolicy = RetryPolicy(
            maxRetries = 3, baseDelayMs = 10, maxDelayMs = 40, random = Random(3),
        ),
        storageCheck: (File) -> Boolean = { true },
    ) = PersistentDownloadManager(
        store = store, scope = scope,
        downloader = SegmentedDownloader(workers = 4),
        retryPolicy = retryPolicy,
        storageCheck = storageCheck,
    )

    private fun dest(name: String) = File(tmp.root, name)
    private fun partOf(file: File) = File(file.parentFile, file.name + ".part")

    private suspend fun awaitRecord(
        id: Long, timeoutMs: Long = 30_000,
        pred: (DownloadRecord) -> Boolean,
    ): DownloadRecord = withTimeout(timeoutMs) {
        store.observeAll().first { list ->
            list.find { it.id == id }?.let(pred) == true
        }.find { it.id == id }!!
    }

    private suspend fun awaitSegments(id: Long, min: Int = 1): List<SegmentRecord> =
        withTimeout(30_000) {
            while (true) {
                val s = store.segmentsFor(id)
                if (s.size >= min) return@withTimeout s
                delay(25)
            }
            emptyList()
        }

    // ---- happy path ----

    @Test
    fun `enqueue persists a full lifecycle to completed`() = runBlocking {
        val data = payload(2 * 1024 * 1024)
        server.dispatcher = RangeDispatcher(data)
        val m = manager()
        val file = dest("life.bin")

        val id = m.enqueue(
            PersistentDownloadManager.EnqueueRequest(
                url = server.url("/f.bin").toString(), destination = file,
            )
        )

        val rec = awaitRecord(id) { it.state == FluxState.COMPLETED }
        assertArrayEquals(data, file.readBytes())
        assertEquals(data.size.toLong(), rec.bytesDownloaded)
        assertEquals(data.size.toLong(), rec.totalBytes)
        assertEquals(sha256(data), rec.sha256)
        assertEquals("\"v1\"", rec.etag) // validators persisted (§11)
        assertEquals(0, rec.retryCount)
        assertEquals(0, m.activeCount())
        assertFalse("no leftover .part", partOf(file).exists())
    }

    // ---- pause / resume ----

    @Test
    fun `pause keeps durable state and resume finishes the file`() = runBlocking {
        val data = payload(4 * 1024 * 1024, seed = 6)
        server.dispatcher = RangeDispatcher(
            data, throttleBytes = 64 * 1024, throttlePeriodMs = 50,
        )
        val m = manager()
        val file = dest("pause.bin")

        val id = m.enqueue(
            PersistentDownloadManager.EnqueueRequest(
                url = server.url("/f.bin").toString(), destination = file,
            )
        )
        // Wait until progress is real (probe window durable).
        awaitRecord(id) { it.bytesDownloaded > 0 }
        awaitSegments(id, min = 1)

        m.pause(id)
        val paused = awaitRecord(id) { it.state == FluxState.PAUSED }
        assertTrue("bytes must be persisted at pause", paused.bytesDownloaded > 0)
        assertTrue(".part survives pause (§11)", partOf(file).exists())
        val durable = store.segmentsFor(id).filter { it.isDone }
        assertTrue("committed ranges survive pause", durable.isNotEmpty())

        m.resume(id)
        val done = awaitRecord(id) { it.state == FluxState.COMPLETED }
        assertArrayEquals(data, file.readBytes())
        assertEquals(sha256(data), done.sha256)
    }

    // ---- cancel ----

    @Test
    fun `cancel stops writers then deletes partial data`() = runBlocking {
        val data = payload(4 * 1024 * 1024, seed = 7)
        server.dispatcher = RangeDispatcher(
            data, throttleBytes = 64 * 1024, throttlePeriodMs = 50,
        )
        val m = manager()
        val file = dest("cancel.bin")

        val id = m.enqueue(
            PersistentDownloadManager.EnqueueRequest(
                url = server.url("/f.bin").toString(), destination = file,
            )
        )
        awaitSegments(id, min = 1)

        m.cancel(id)
        val rec = awaitRecord(id) { it.state == FluxState.CANCELLED }
        assertEquals(FluxState.CANCELLED, rec.state)
        assertFalse("cancelled download leaves no .part", partOf(file).exists())
        assertFalse(file.exists())
        assertTrue("segments cleared", store.segmentsFor(id).isEmpty())
    }

    // ---- failure classification + retry budget (§11) ----

    @Test
    fun `permanent http failure lands in failed without retries`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(404)
        }
        val m = manager()
        val file = dest("gone.bin")

        val id = m.enqueue(
            PersistentDownloadManager.EnqueueRequest(
                url = server.url("/missing.bin").toString(), destination = file,
            )
        )

        val rec = awaitRecord(id) { it.state == FluxState.FAILED }
        assertEquals(0, rec.retryCount)
        assertTrue(rec.errorMessage!!.contains("404"))
        assertEquals(0, m.activeCount())
    }

    @Test
    fun `transient failure retries with budget then completes`() = runBlocking {
        val data = payload(2 * 1024 * 1024, seed = 8)
        // First request (probe) fails 503; everything after succeeds.
        val dispatcher = RangeDispatcher(data, failUntilRequest = 1, failCode = 503)
        server.dispatcher = dispatcher
        val m = manager()
        val file = dest("flaky.bin")

        val id = m.enqueue(
            PersistentDownloadManager.EnqueueRequest(
                url = server.url("/f.bin").toString(), destination = file,
            )
        )

        // Observe the full path; assert afterwards with complete context so a
        // failure message carries every breadcrumb at once.
        val mid = awaitRecord(id) {
            it.state == FluxState.RETRY_WAIT || it.state == FluxState.COMPLETED
        }
        val rec = awaitRecord(id) { it.state == FluxState.COMPLETED }
        val codes = dispatcher.responseCodes()
        val context =
            "midGen=${mid.generation} midState=${mid.state} midRetry=${mid.retryCount} " +
                "midNext=${mid.nextRetryAtMs} finalGen=${rec.generation} " +
                "finalRetry=${rec.retryCount} nextRetryAtMs=${rec.nextRetryAtMs} " +
                "err=${rec.errorMessage} codes=$codes requests=${server.requestCount}"
        assertEquals("first response must be the injected 503 ($context)",
            503, codes.firstOrNull())
        assertTrue(
            "handleFailure retry branch must have run ($context)", rec.nextRetryAtMs > 0,
        )
        assertEquals("one bounded retry consumed ($context)", 1, rec.retryCount)
        assertArrayEquals(data, file.readBytes())
        assertTrue(server.requestCount >= 2)
    }

    @Test
    fun `exhausted retries land in failed`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val r = MockResponse().setResponseCode(503)
                r.setHeader("Retry-After", "0")
                return r
            }
        }
        val m = manager(
            retryPolicy = RetryPolicy(
                maxRetries = 2, baseDelayMs = 5, maxDelayMs = 10, random = Random(4),
            ),
        )
        val file = dest("always503.bin")

        val id = m.enqueue(
            PersistentDownloadManager.EnqueueRequest(
                url = server.url("/f.bin").toString(), destination = file,
            )
        )

        val rec = awaitRecord(id) { it.state == FluxState.FAILED }
        assertEquals("budget exhausted after maxRetries", 2, rec.retryCount)
        assertFalse(file.exists())
    }

    // ---- process-death recovery (§11) ----

    @Test
    fun `scope death leaves state that a new manager recovers`() = runBlocking {
        val data = payload(4 * 1024 * 1024, seed = 9)
        server.dispatcher = RangeDispatcher(
            data, throttleBytes = 64 * 1024, throttlePeriodMs = 50,
        )
        val file = dest("crash-recover.bin")

        // "Process 1": enqueue, make progress, die (scope cancelled).
        val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val m1 = PersistentDownloadManager(
            store = store, scope = scope1,
            downloader = SegmentedDownloader(workers = 4),
        )
        val id = m1.enqueue(
            PersistentDownloadManager.EnqueueRequest(
                url = server.url("/f.bin").toString(), destination = file,
            )
        )
        awaitSegments(id, min = 1)
        scope1.cancel() // simulated process death — no cleanup runs
        // Wait until every writer from "process 1" has fully unwound before
        // starting "process 2" (otherwise two writers could share the .part).
        scope1.coroutineContext.job.join()
        val dead = store.get(id)!!
        assertEquals(
            "in-flight state must survive for recovery (§11)",
            FluxState.DOWNLOADING, dead.state,
        )

        // Pin the durable state right before recovery: stored ranges must
        // match what is actually on disk (never optimistic, §11).
        val stored = store.segmentsFor(id).filter { it.isDone }
        val storedBytes = stored.sumOf { it.length }
        val partFile = java.io.File(file.parentFile, file.name + ".part")
        assertTrue("stored ranges exist after crash", storedBytes > 0)
        assertTrue(
            ".part must survive process death (len=${partFile.length()})",
            partFile.exists(),
        )
        assertTrue(
            ".part length (${partFile.length()}) must be >= stored durable bytes ($storedBytes)",
            partFile.length() >= storedBytes,
        )
        assertTrue(
            "crash must happen before full coverage (stored=$storedBytes total=${data.size})",
            storedBytes < data.size,
        )

        // "Process 2": same persistence, recover on start.
        val m2 = manager()
        m2.recoverAll()
        val rec = awaitRecord(id) { it.state == FluxState.COMPLETED }
        assertArrayEquals(data, file.readBytes())
        assertEquals(sha256(data), rec.sha256)
    }

    @Test
    fun `recovery with auto resume off marks failed instead`() = runBlocking {
        server.dispatcher = RangeDispatcher(payload(1024 * 1024, seed = 10))
        val file = dest("noauto.bin")
        val id = store.insert(
            DownloadRecord(
                url = server.url("/f.bin").toString(),
                destinationPath = file.absolutePath,
                state = FluxState.DOWNLOADING, // interrupted mid-flight
                totalBytes = 1024 * 1024L,
            )
        )

        val m = PersistentDownloadManager(
            store = store, scope = scope,
            downloader = SegmentedDownloader(workers = 4),
            autoResumeOnStart = false,
        )
        m.recoverAll()

        val rec = awaitRecord(id) { it.state == FluxState.FAILED }
        assertEquals(RecoveryPlanner.INTERRUPTED_MESSAGE, rec.errorMessage)
        assertFalse(file.exists())
    }

    // ---- storage failures (§10) ----

    @Test
    fun `low storage parks in waiting state and recovers when space appears`() = runBlocking {
        val data = payload(1024 * 1024, seed = 11)
        server.dispatcher = RangeDispatcher(data)
        var space = false
        val m = manager(storageCheck = { space })
        val file = dest("storage.bin")

        val id = m.enqueue(
            PersistentDownloadManager.EnqueueRequest(
                url = server.url("/f.bin").toString(), destination = file,
            )
        )
        val parked = awaitRecord(id) { it.state == FluxState.WAITING_FOR_STORAGE }
        assertEquals(FluxState.WAITING_FOR_STORAGE, parked.state)
        assertFalse("nothing written while parked", file.exists())
        assertEquals(0, server.requestCount) // no request before space check

        space = true
        m.resume(id)
        awaitRecord(id) { it.state == FluxState.COMPLETED }
        assertArrayEquals(data, file.readBytes())
    }

    // ---- duplicate execution guard (§05) ----

    @Test
    fun `repeated resume while active does not start duplicate runs`() = runBlocking {
        val data = payload(3 * 1024 * 1024, seed = 12)
        server.dispatcher = RangeDispatcher(
            data, throttleBytes = 128 * 1024, throttlePeriodMs = 50,
        )
        val m = manager()
        val file = dest("dup.bin")

        val id = m.enqueue(
            PersistentDownloadManager.EnqueueRequest(
                url = server.url("/f.bin").toString(), destination = file,
            )
        )
        awaitRecord(id) { it.bytesDownloaded > 0 }
        repeat(5) { m.resume(id) }
        assertEquals("exactly one active run", 1, m.activeCount())

        awaitRecord(id) { it.state == FluxState.COMPLETED }
        assertArrayEquals(data, file.readBytes())
        assertEquals(0, m.activeCount())
    }

    // ---- restart wipes identity (§11) ----

    @Test
    fun `restart clears validators and downloads fresh`() = runBlocking {
        val data = payload(2 * 1024 * 1024, seed = 13)
        server.dispatcher = RangeDispatcher(data)
        val m = manager()
        val file = dest("restart.bin")

        val id = m.enqueue(
            PersistentDownloadManager.EnqueueRequest(
                url = server.url("/f.bin").toString(), destination = file,
            )
        )
        awaitRecord(id) { it.state == FluxState.COMPLETED }
        assertTrue(store.get(id)!!.etag != null)

        m.restart(id)
        // Must observe the NEW completed run — the record is COMPLETED from
        // run 1 until restart actually starts, so predicate on generation.
        val fresh = awaitRecord(id) {
            it.state == FluxState.COMPLETED && it.generation > 1
        }
        assertTrue("generation moved", fresh.generation > 1)
        assertEquals(0, fresh.retryCount)
        assertArrayEquals(data, file.readBytes())
    }
}
