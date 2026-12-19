package com.fluxengine.engine

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest
import kotlin.random.Random

/**
 * Checkpoint C — segmented parallel downloader (spec §08/§20 SCHEDULER TESTS).
 * All range semantics are served by [RangeDispatcher] so every mode
 * (206 parallel, Range ignored, If-Range version change, truncation, 416,
 * throttling) is deterministic.
 */
class SegmentedDownloaderTest {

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

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun dest(name: String) = java.io.File(tmp.root, name)

    // ---- §20: parallel download correctness ----

    @Test
    fun `parallel download matches content and checksum`() = runBlocking {
        val data = payload(4 * 1024 * 1024) // 4 MiB > 1 MiB probe window
        server.dispatcher = RangeDispatcher(data)
        val file = dest("par.bin")
        val progress = mutableListOf<DownloadProgress>()
        var headers: ResponseMetadata? = null

        val result = SegmentedDownloader(workers = 4).download(
            DownloadSpec(url = server.url("/f.bin").toString(), destination = file),
            onProgress = { progress.add(it) },
            onHeaders = { headers = it },
        )

        assertTrue("got $result", result is DownloadResult.Success)
        result as DownloadResult.Success
        assertArrayEquals("content must match byte-for-byte", data, file.readBytes())
        assertEquals(sha256(data), result.sha256)
        assertEquals(data.size.toLong(), result.bytesDownloaded)
        assertEquals(data.size.toLong(), headers?.contentLength)
        // Multiple ranged requests beyond the probe = real parallelism.
        assertTrue(
            "expected parallel range requests, saw ${server.requestCount()}",
            server.requestCount() > 4,
        )
        // Progress is monotonic and never exceeds total (§01 no double count).
        var prev = 0L
        for (p in progress) {
            assertTrue("progress went backwards", p.bytesDownloaded >= prev)
            assertTrue("progress exceeded total", p.bytesDownloaded <= data.size)
            prev = p.bytesDownloaded
        }
        assertTrue(result.timings != null)
    }

    // ---- §06/§08: Range ignored → reuse first response as single stream ----

    @Test
    fun `range ignored reuses probe response with single request`() = runBlocking {
        val data = payload(300 * 1024)
        server.dispatcher = RangeDispatcher(data, honorRanges = false)
        val file = dest("norange.bin")

        val result = SegmentedDownloader(workers = 4).download(
            DownloadSpec(url = server.url("/f.bin").toString(), destination = file),
        )

        assertTrue("got $result", result is DownloadResult.Success)
        assertArrayEquals(data, file.readBytes())
        assertEquals(
            "must reuse the first response — zero wasted requests",
            1, server.requestCount(),
        )
    }

    // ---- §08: resource version change aborts; never combine versions ----

    @Test
    fun `etag change mid download aborts and restarts single stream`() = runBlocking {
        val v1 = payload(2 * 1024 * 1024, seed = 1)
        val v2 = payload(2 * 1024 * 1024, seed = 2)
        // Probe (req 1) sees v1; from req 2 on the resource is v2 → If-Range
        // mismatch → 200 → abort → fresh single stream downloads v2 fully.
        server.dispatcher = RangeDispatcher(
            v1,
            etagInitial = "\"v1\"",
            switchAfterRequest = 2,
            nextData = v2,
            nextEtag = "\"v2\"",
        )
        val file = dest("changed.bin")

        val result = SegmentedDownloader(workers = 4).download(
            DownloadSpec(url = server.url("/f.bin").toString(), destination = file),
        )

        assertTrue("got $result", result is DownloadResult.Success)
        assertArrayEquals(
            "must contain ONLY the new version bytes",
            v2, file.readBytes(),
        )
        assertEquals(sha256(v2), (result as DownloadResult.Success).sha256)
    }

    // ---- §08: worker failure during reassignment ----

    @Test
    fun `truncated range is requeued and download still completes`() = runBlocking {
        val data = payload(4 * 1024 * 1024, seed = 3)
        // Request #2 (first worker range after probe) gets a cut body.
        server.dispatcher = RangeDispatcher(data, truncateAtRequest = 2)
        val file = dest("trunc-range.bin")

        val result = SegmentedDownloader(workers = 4).download(
            DownloadSpec(url = server.url("/f.bin").toString(), destination = file),
        )

        assertTrue("got $result", result is DownloadResult.Success)
        assertArrayEquals(data, file.readBytes())
        // Original + requeued request(s)
        assertTrue(server.requestCount() >= 3)
    }

    // ---- §08/§20: 416 on probe → safe fallback ----

    @Test
    fun `416 on probe falls back to plain single stream`() = runBlocking {
        val data = payload(500 * 1024, seed = 4)
        server.dispatcher = RangeDispatcher(data, force416OnRange = true)
        val file = dest("r416.bin")

        val result = SegmentedDownloader(workers = 4).download(
            DownloadSpec(url = server.url("/f.bin").toString(), destination = file),
        )

        assertTrue("got $result", result is DownloadResult.Success)
        assertArrayEquals(data, file.readBytes())
        // probe(range) → 416, fallback plain GET → 200
        assertEquals(2, server.requestCount())
    }

    // ---- §01: integrity on the parallel path ----

    @Test
    fun `wrong expected sha fails and does not publish`() = runBlocking {
        val data = payload(2 * 1024 * 1024, seed = 5)
        server.dispatcher = RangeDispatcher(data)
        val file = dest("badsha.bin")

        val result = SegmentedDownloader(workers = 4).download(
            DownloadSpec(
                url = server.url("/f.bin").toString(),
                destination = file,
                expectedSha256 = "0".repeat(64),
            ),
        )

        assertTrue("got $result", result is DownloadResult.Failed)
        assertFalse("must not publish", file.exists())
        assertFalse(
            "part must be cleaned on integrity failure",
            java.io.File(tmp.root, "badsha.bin.part").exists(),
        )
    }

    // ---- §20: cancellation during writes ----

    @Test
    fun `cancellation during parallel transfer does not publish`() = runBlocking {
        val data = payload(4 * 1024 * 1024, seed = 6)
        server.dispatcher = RangeDispatcher(
            data, throttleBytes = 128 * 1024, throttlePeriodMs = 100,
        )
        val file = dest("cancel-par.bin")

        val job = launch {
            SegmentedDownloader(workers = 4).download(
                DownloadSpec(url = server.url("/f.bin").toString(), destination = file),
            )
        }
        delay(400) // land somewhere in probe/early-parallel phase
        job.cancelAndJoin()

        assertFalse("cancelled download must not publish", file.exists())
    }

    // ---- uneven remainder coverage ----

    @Test
    fun `non aligned size covers every byte exactly`() = runBlocking {
        // 1 MiB probe + 300 007 remaining → 16 segments with an uneven tail.
        val data = payload(1024 * 1024 + 300_007, seed = 8)
        server.dispatcher = RangeDispatcher(data)
        val file = dest("uneven.bin")

        val result = SegmentedDownloader(workers = 4).download(
            DownloadSpec(url = server.url("/f.bin").toString(), destination = file),
        )

        assertTrue("got $result", result is DownloadResult.Success)
        assertArrayEquals(data, file.readBytes())
    }

    // ---- workers <= 1 delegates to single stream (no probe) ----

    @Test
    fun `single worker mode skips probe entirely`() = runBlocking {
        val data = payload(2 * 1024 * 1024, seed = 9)
        server.dispatcher = RangeDispatcher(data)
        val file = dest("single.bin")

        val result = SegmentedDownloader(workers = 1).download(
            DownloadSpec(url = server.url("/f.bin").toString(), destination = file),
        )

        assertTrue("got $result", result is DownloadResult.Success)
        assertArrayEquals(data, file.readBytes())
        // Exactly one plain GET — no ranged probe in single mode.
        assertEquals(1, server.requestCount())
    }
}
