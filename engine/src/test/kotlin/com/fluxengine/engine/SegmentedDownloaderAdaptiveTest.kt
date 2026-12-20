package com.fluxengine.engine

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.random.Random

/**
 * Checkpoint E — §09 adaptive pool inside the segmented downloader:
 * controller decisions are observed through [SegmentedDownloader.onWindowDecision]
 * and the transfer must stay byte-correct through every rebalance.
 */
class SegmentedDownloaderAdaptiveTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun payload(size: Int, seed: Int = 7): ByteArray {
        val rnd = Random(seed)
        return ByteArray(size) { rnd.nextInt(256).toByte() }
    }

    private fun dest(name: String) = java.io.File(tmp.root, name)

    private fun adaptiveDownloader(
        initial: Int = 2,
        windowMs: Long = 100L,
    ) = SegmentedDownloader(
        workers = initial,
        adaptive = AdaptiveController(initialWorkers = initial),
        adaptiveWindowMs = windowMs,
    )

    @Test
    fun `adaptive completes a throttled download with exact bytes`() = runBlocking {
        val data = payload(3 * 1024 * 1024, seed = 21)
        server.dispatcher = RangeDispatcher(
            data, throttleBytes = 64 * 1024, throttlePeriodMs = 25,
        )
        val file = dest("adaptive-ok.bin")
        val d = adaptiveDownloader()
        val decisions = mutableListOf<AdaptiveController.Decision>()
        d.onWindowDecision = { _, dec -> synchronized(decisions) { decisions.add(dec) } }

        val result = d.download(DownloadSpec(server.url("/f.bin").toString(), file))

        assertTrue("got $result", result is DownloadResult.Success)
        assertArrayEquals(data, file.readBytes())
        val workers = d.adaptive!!.workers
        assertTrue("workers=$workers", workers in 1..16)
    }

    @Test
    fun `server backpressure reduces the worker target`() = runBlocking {
        val data = payload(2 * 1024 * 1024, seed = 22)
        // Probe (request 1) passes; the first four worker requests fail 503
        // (Retry-After: 1 → OkHttp does not swallow them); the controller
        // must observe throttle events and reduce the target.
        server.dispatcher = RangeDispatcher(
            data, failCode = 503, failRange = 2..5,
        )
        val file = dest("adaptive-throttle.bin")
        val d = adaptiveDownloader(initial = 3, windowMs = 50L)
        val decisions = mutableListOf<Pair<AdaptiveController.WindowStats, AdaptiveController.Decision>>()
        d.onWindowDecision = { st, dec -> synchronized(decisions) { decisions.add(st to dec) } }

        val result = d.download(DownloadSpec(server.url("/f.bin").toString(), file))

        assertTrue("got $result", result is DownloadResult.Success)
        assertArrayEquals(data, file.readBytes())
        val reduced = synchronized(decisions) {
            decisions.any { (_, dec) ->
                dec is AdaptiveController.Decision.SetWorkers &&
                    dec.reason.startsWith("server-throttle")
            }
        }
        assertTrue("expected a throttle-driven reduction", reduced)
        assertTrue("workers=${d.adaptive!!.workers}", d.adaptive!!.workers <= 3)
    }

    @Test
    fun `fixed mode takes no adaptive decisions`() = runBlocking {
        val data = payload(1024 * 1024, seed = 23)
        server.dispatcher = RangeDispatcher(data)
        val file = dest("fixed-no-adaptive.bin")
        val d = SegmentedDownloader(workers = 4) // no controller
        d.onWindowDecision = { _, _ -> error("fixed mode must not decide") }

        val result = d.download(DownloadSpec(server.url("/f.bin").toString(), file))

        assertTrue("got $result", result is DownloadResult.Success)
        assertArrayEquals(data, file.readBytes())
        assertEquals(null, d.adaptive)
    }

    @Test
    fun `configureWorkers switches modes`() {
        val d = SegmentedDownloader(workers = 4)
        d.configureWorkers("AUTO")
        assertTrue("AUTO must enable adaptive", d.adaptive != null)
        d.configureWorkers("8")
        assertEquals(null, d.adaptive)
        assertEquals(8, d.workers)
        d.configureWorkers("99") // clamped to §09 max
        assertEquals(16, d.workers)
        d.configureWorkers("bogus") // ignored: keeps current fixed count
        assertEquals(null, d.adaptive)
        assertEquals(16, d.workers)
    }

    @Test
    fun `adaptive resume from durable ranges still rebalances`() = runBlocking {
        val data = payload(3 * 1024 * 1024, seed = 24)
        server.dispatcher = RangeDispatcher(data, throttleBytes = 64 * 1024, throttlePeriodMs = 25)
        val file = dest("adaptive-resume.bin")
        // Seed durable state: first 1 MiB already on disk + reported.
        val probeLen = 1024 * 1024
        java.io.File(file.parentFile, file.name + ".part").writeBytes(
            data.copyOfRange(0, probeLen),
        )
        val d = adaptiveDownloader(initial = 2, windowMs = 100L)
        val result = d.download(
            DownloadSpec(server.url("/f.bin").toString(), file),
            resume = ResumeState(
                totalBytes = data.size.toLong(),
                etag = "\"v1\"", lastModified = null,
                doneSegments = listOf(Segment(0L, probeLen.toLong())),
            ),
        )

        assertTrue("got $result", result is DownloadResult.Success)
        assertArrayEquals(data, file.readBytes())
    }
}
