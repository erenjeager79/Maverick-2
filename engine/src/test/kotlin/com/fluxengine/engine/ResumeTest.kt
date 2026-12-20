package com.fluxengine.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import java.io.File
import java.security.MessageDigest
import kotlin.random.Random

/**
 * Checkpoint D — durable resume (spec §11): exact committed ranges,
 * If-Range identity validation, gap-only downloads, safe restart when
 * identity cannot be established, publish-without-network when complete.
 */
class ResumeTest {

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

    private fun payload(size: Int, seed: Int = 11): ByteArray {
        val rnd = Random(seed)
        return ByteArray(size) { rnd.nextInt(256).toByte() }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun dest(name: String) = File(tmp.root, name)
    private fun partOf(file: File) = File(file.parentFile, file.name + ".part")

    /** Simulates a crashed run: .part holds the first [doneBytes] durable. */
    private fun seedPart(file: File, data: ByteArray, doneBytes: Int) {
        partOf(file).writeBytes(data.copyOfRange(0, doneBytes))
    }

    @Test
    fun `resume fetches only the remaining ranges and publishes correct bytes`() = runBlocking {
        val data = payload(3 * 1024 * 1024)
        val done = 1024 * 1024 // 1 MiB durable (e.g. probe window from run 1)
        server.dispatcher = RangeDispatcher(data, etagInitial = "\"v1\"")
        val file = dest("resume.bin")
        seedPart(file, data, done)

        val result = SegmentedDownloader(workers = 4).download(
            DownloadSpec(url = server.url("/f.bin").toString(), destination = file),
            resume = ResumeState(
                totalBytes = data.size.toLong(),
                etag = "\"v1\"", lastModified = null,
                doneSegments = listOf(Segment(0L, done.toLong())),
            ),
        )

        assertTrue("got $result", result is DownloadResult.Success)
        assertArrayEquals(data, file.readBytes())
        assertEquals(sha256(data), (result as DownloadResult.Success).sha256)

        // Identity probe (bytes=0-0) + gap ranges only — no refetch of [0,1MiB).
        val ranged = (server.dispatcher as RangeDispatcher).requestedRanges()
        assertTrue("expected identity probe", ranged.any { it == "bytes=0-0" })
        assertFalse(
            "must not refetch durable [0,$done)",
            ranged.any { r ->
                r != "bytes=0-0" && r.startsWith("bytes=0-") &&
                    r.substringAfter("bytes=0-").toInt() >= done
            },
        )
    }

    @Test
    fun `identity change discards durable state and restarts fresh`() = runBlocking {
        val v1 = payload(2 * 1024 * 1024, seed = 21)
        val v2 = payload(2 * 1024 * 1024, seed = 22)
        val done = 1024 * 1024
        // Resource is v2 now while resume claims v1 → If-Range mismatch (200).
        server.dispatcher = RangeDispatcher(v2, etagInitial = "\"v2\"")
        val file = dest("resume-changed.bin")
        seedPart(file, v1, done) // stale v1 bytes on disk

        val result = SegmentedDownloader(workers = 4).download(
            DownloadSpec(url = server.url("/f.bin").toString(), destination = file),
            resume = ResumeState(
                totalBytes = v1.size.toLong(),
                etag = "\"v1\"", lastModified = null,
                doneSegments = listOf(Segment(0L, done.toLong())),
            ),
        )

        assertTrue("got $result", result is DownloadResult.Success)
        assertArrayEquals(
            "must contain only the new version",
            v2, file.readBytes(),
        )
    }

    @Test
    fun `resume without validators restarts fresh`() = runBlocking {
        val data = payload(2 * 1024 * 1024, seed = 31)
        val done = 512 * 1024
        server.dispatcher = RangeDispatcher(data)
        val file = dest("resume-noval.bin")
        seedPart(file, data, done)

        val result = SegmentedDownloader(workers = 4).download(
            DownloadSpec(url = server.url("/f.bin").toString(), destination = file),
            resume = ResumeState(
                totalBytes = data.size.toLong(),
                etag = null, lastModified = null, // identity NOT establishable
                doneSegments = listOf(Segment(0L, done.toLong())),
            ),
        )

        assertTrue("got $result", result is DownloadResult.Success)
        assertArrayEquals(data, file.readBytes())
        // Fresh restart (durable bytes discarded): never sends If-Range —
        // identity cannot be established without validators (§11).
        val req = server.takeRequest()
        assertEquals(null, req.getHeader("If-Range"))
    }

    @Test
    fun `fully durable download publishes without any network request`() = runBlocking {
        val data = payload(1024 * 1024 + 7, seed = 41)
        server.dispatcher = RangeDispatcher(data) // would fail if contacted… but
        val file = dest("resume-done.bin")
        seedPart(file, data, data.size) // everything already on disk

        val result = SegmentedDownloader(workers = 4).download(
            DownloadSpec(url = server.url("/f.bin").toString(), destination = file),
            resume = ResumeState(
                totalBytes = data.size.toLong(),
                etag = "\"v1\"", lastModified = null,
                doneSegments = listOf(Segment(0L, data.size.toLong())),
            ),
        )

        assertTrue("got $result", result is DownloadResult.Success)
        assertArrayEquals(data, file.readBytes())
        assertEquals("no network needed", 0, server.requestCount)
    }

    @Test
    fun `missing part with full-coverage claim fails instead of publishing garbage`() = runBlocking {
        val data = payload(1024 * 1024, seed = 51)
        server.dispatcher = RangeDispatcher(data)
        val file = dest("resume-missing.bin") // .part never created

        val result = SegmentedDownloader(workers = 4).download(
            DownloadSpec(url = server.url("/f.bin").toString(), destination = file),
            resume = ResumeState(
                totalBytes = data.size.toLong(),
                etag = "\"v1\"", lastModified = null,
                doneSegments = listOf(Segment(0L, data.size.toLong())),
            ),
        )

        assertTrue("got $result", result is DownloadResult.Failed)
        assertFalse(file.exists())
    }

    @Test(timeout = 180_000)
    fun `file larger than 4 GiB resumes and publishes from durable ranges`() = runBlocking {
        // §10: >4 GB files where supported — Long offsets end-to-end. The
        // .part is a sparse file of zeros (no real4 GB write in CI); the
        // gaps-empty path must verify, hash and publish it unchanged.
        val total = 4L * 1024 * 1024 * 1024 + 123
        val file = dest("huge-sparse.bin")
        val part = java.io.File(file.parentFile, file.name + ".part")
        java.io.RandomAccessFile(part, "rw").use { it.setLength(total) }
        assertEquals("sparse part seeded", total, part.length())

        val result = SegmentedDownloader(workers = 2).download(
            DownloadSpec(url = server.url("/never-requested.bin").toString(), destination = file),
            resume = ResumeState(
                totalBytes = total,
                etag = "\"v1\"", lastModified = null,
                doneSegments = listOf(Segment(0L, total)),
            ),
        )

        assertTrue("got $result", result is DownloadResult.Success)
        assertFalse("part must be gone after publish", part.exists())
        assertEquals("published length", total, file.length())
        // Sparse zeros: spot-check both ends survived the round trip.
        java.io.RandomAccessFile(file, "r").use { r ->
            r.seek(0); assertEquals(0, r.read())
            r.seek(total - 1); assertEquals(0, r.read())
        }
    }

    @Test
    fun `onSegmentDone fires for probe and every worker segment exactly once`() = runBlocking {
        val data = payload(3 * 1024 * 1024, seed = 61)
        server.dispatcher = RangeDispatcher(data)
        val file = dest("segments.bin")
        // Workers report concurrently — the list must be synchronized or
        // ArrayList.add races silently lose reports (flaky coverage holes).
        val reported = mutableListOf<Segment>()

        val result = SegmentedDownloader(workers = 4).download(
            DownloadSpec(url = server.url("/f.bin").toString(), destination = file),
            onSegmentDone = { seg -> synchronized(reported) { reported.add(seg) } },
        )

        assertTrue("got $result", result is DownloadResult.Success)
        // Reported segments are disjoint and cover [0, total) exactly.
        val sorted = synchronized(reported) { reported.toList() }.sortedBy { it.start }
        var cursor = 0L
        for (s in sorted) {
            assertEquals("contiguous coverage", cursor, s.start)
            cursor = s.endExclusive
        }
        assertEquals("full coverage", data.size.toLong(), cursor)
        assertEquals("no duplicates", sorted.size, sorted.toSet().size)
    }

    @Test
    fun `resume after simulated crash continues from persisted ranges`() = runBlocking {
        val data = payload(3 * 1024 * 1024, seed = 71)
        server.dispatcher = RangeDispatcher(data)
        val file = dest("crash.bin")

        // Run 1: collect durable segments, then "crash" (cancel the job).
        // Throttled so the transfer cannot finish before the cancel lands.
        // Heavy throttle: run 1 must still be mid-flight when the crash
        // lands (a completed run would publish and remove .part, racing the
        // resume path this test exercises).
        server.dispatcher = RangeDispatcher(
            data, throttleBytes = 32 * 1024, throttlePeriodMs = 100,
        )
        val durable = mutableListOf<Segment>()
        val job = CoroutineScope(Dispatchers.IO).launch {
            SegmentedDownloader(workers = 4).download(
                DownloadSpec(url = server.url("/f.bin").toString(), destination = file),
                onSegmentDone = { synchronized(durable) { durable.add(it) } },
            )
        }
        // Wait until some segments are durable, then crash.
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            val n = synchronized(durable) { durable.size }
            if (n >= 3) break
            delay(50)
        }
        job.cancel()
        job.join()
        assertTrue(
            "expected some durable segments before crash",
            synchronized(durable) { durable.size } >= 1,
        )

        // Run 2 (fresh process): resume from persisted ranges.
        val beforeResume = server.requestCount
        val result = SegmentedDownloader(workers = 4).download(
            DownloadSpec(url = server.url("/f.bin").toString(), destination = file),
            resume = ResumeState(
                totalBytes = data.size.toLong(),
                etag = "\"v1\"", lastModified = null,
                doneSegments = synchronized(durable) { durable.toList() },
            ),
        )

        assertTrue("got $result", result is DownloadResult.Success)
        assertArrayEquals(data, file.readBytes())
        // Resume must never need MORE than a fresh run (identity probe +
        // gaps only; a fresh run is 1 probe + 16 segments = 17 requests).
        // 0 extra requests is valid when the file was already published.
        val extra = server.requestCount - beforeResume
        assertTrue("resume made $extra requests (fresh run = 17)", extra <= 17)
    }
}
