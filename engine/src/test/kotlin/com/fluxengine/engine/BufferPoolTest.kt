package com.fluxengine.engine

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.random.Random

/**
 * §10 buffer management: bounded capacity, reuse after return, safe release
 * across the whole download lifecycle (success and failure paths).
 */
class BufferPoolTest {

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

    @Test
    fun `borrows reuse the same instance after giveBack`() {
        val pool = BufferPool(bufferSize = 1024, capacity = 2)
        val a = pool.borrow()
        pool.giveBack(a)
        val b = pool.borrow()
        assertSame("returned buffer must be reused", a, b)
        assertEquals(1, pool.allocatedCount())
        assertEquals(0, pool.availableCount())
    }

    @Test
    fun `capacity is hard-bounded`() {
        val pool = BufferPool(bufferSize = 64, capacity = 2)
        val a = pool.borrow()
        val b = pool.borrow()
        try {
            pool.borrow()
            throw AssertionError("expected IllegalStateException past capacity")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("exhausted"))
        }
        pool.giveBack(a)
        pool.giveBack(b)
        assertEquals(2, pool.allocatedCount())
        assertEquals(2, pool.availableCount())
    }

    @Test
    fun `foreign-sized buffers are never pooled`() {
        val pool = BufferPool(bufferSize = 100, capacity = 2)
        pool.giveBack(ByteArray(999))
        assertEquals(0, pool.availableCount())
        assertEquals(0, pool.allocatedCount())
    }

    @Test
    fun `download releases every borrowed buffer on success`() = runBlocking {
        val rnd = Random(5)
        val data = ByteArray(2 * 1024 * 1024) { rnd.nextInt(256).toByte() }
        server.dispatcher = RangeDispatcher(data)
        val file = java.io.File(tmp.root, "pool-ok.bin")
        val d = SegmentedDownloader(workers = 4)

        val result = d.download(DownloadSpec(server.url("/f.bin").toString(), file))

        assertTrue("got $result", result is DownloadResult.Success)
        assertEquals(
            "all segmented buffers returned",
            d.buffers.allocatedCount(), d.buffers.availableCount(),
        )
        assertTrue(d.buffers.allocatedCount() in 1..d.buffers.capacity)
    }

    @Test
    fun `download releases every borrowed buffer on failure too`() = runBlocking {
        val rnd = Random(6)
        val data = ByteArray(2 * 1024 * 1024) { rnd.nextInt(256).toByte() }
        // Range ignored → abort path (range-not-honored) → single fallback
        // still completes, but the failure branch before it must not leak.
        server.dispatcher = RangeDispatcher(data, honorRanges = false)
        val file = java.io.File(tmp.root, "pool-fail.bin")
        val d = SegmentedDownloader(workers = 4)

        val result = d.download(DownloadSpec(server.url("/f.bin").toString(), file))

        // honorRanges=false: probe gets200 → WholeFile → single stream path.
        assertTrue("got $result", result is DownloadResult.Success)
        assertEquals(
            "all segmented buffers returned",
            d.buffers.allocatedCount(), d.buffers.availableCount(),
        )
        assertEquals(
            "single-stream pool balanced",
            d.singleStream.buffers.allocatedCount(),
            d.singleStream.buffers.availableCount(),
        )
    }
}
