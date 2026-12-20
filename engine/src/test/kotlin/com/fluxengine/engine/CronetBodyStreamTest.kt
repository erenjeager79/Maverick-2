package com.fluxengine.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Checkpoint G equivalence core (§16): the async→blocking bridge used by
 * CronetTransport is exercised here on the JVM — ordering, EOF, error
 * propagation, backpressure gating and cancellation wake-ups — so the same
 * correctness guarantees are tested on every CI run, independent of the
 * Cronet native library (which needs a device).
 */
class CronetBodyStreamTest {

    @Test
    fun `chunks are delivered in order and bytes in order`() {
        val stream = CronetBodyStream(capacity = 4)
        stream.onChunk("hello ".toByteArray())
        stream.onChunk("world".toByteArray())
        stream.onEnd()

        val out = stream.readBytes()
        assertEquals("hello world", String(out))
    }

    @Test
    fun `read returns -1 after end`() {
        val stream = CronetBodyStream(capacity = 2)
        stream.onChunk(byteArrayOf(1))
        stream.onEnd()
        assertEquals(1, stream.read())
        assertEquals(-1, stream.read())
        assertEquals(-1, stream.read()) // stable EOF
    }

    @Test
    fun `partial reads preserve chunk remainder`() {
        val stream = CronetBodyStream(capacity = 2)
        stream.onChunk(byteArrayOf(10, 20, 30, 40))
        stream.onEnd()

        val first = ByteArray(3)
        assertEquals(3, stream.read(first))
        assertArrayEquals(byteArrayOf(10, 20, 30), first)
        val second = ByteArray(8) // asks for more than remains
        assertEquals(1, stream.read(second))
        assertEquals(40, second[0].toInt())
        assertEquals(-1, stream.read())
    }

    @Test
    fun `backpressure gate closes when the queue is full and reopens on consume`() {
        val stream = CronetBodyStream(capacity = 2)
        assertTrue(stream.onChunk(ByteArray(4))) // queued #1
        assertTrue(stream.onChunk(ByteArray(4))) // queued #2 — queue full
        assertFalse(stream.hasRoom()) // gate closed: no further reads

        var rearmed = false
        stream.onConsumed = { rearmed = true }
        // Consumer drains one event:
        val sink = ByteArray(4)
        stream.read(sink) // takes chunk #1 → frees a slot
        assertTrue(rearmed)

        // Cycle reopens, then closes as it refills:
        assertTrue(stream.hasRoom())
        assertTrue(stream.onChunk(ByteArray(4))) // fills the freed slot
        assertFalse(stream.hasRoom())
    }

    @Test
    fun `producer error propagates as IOException on read`() {
        val stream = CronetBodyStream(capacity = 2)
        stream.onError(IOException("boom"))
        try {
            stream.read()
            fail("expected IOException")
        } catch (e: IOException) {
            assertTrue(e.message?.contains("boom") == true)
        }
    }

    @Test
    fun `close wakes a blocked reader`() {
        val stream = CronetBodyStream(capacity = 2, stallTimeoutMs = 60_000)
        val started = CountDownLatch(1)
        val finished = CountDownLatch(1)
        var caught: Throwable? = null
        val t = thread {
            started.countDown()
            try {
                stream.read()
            } catch (e: Throwable) {
                caught = e
            } finally {
                finished.countDown()
            }
        }
        started.await(2, TimeUnit.SECONDS)
        Thread.sleep(50) // let the reader block in poll()
        stream.close()
        assertTrue("reader must wake on close", finished.await(2, TimeUnit.SECONDS))
        t.join(1_000)
        assertTrue("closed stream must fail the reader", caught is IOException)
    }

    @Test
    fun `stall timeout fires when the producer never delivers`() {
        val stream = CronetBodyStream(capacity = 2, stallTimeoutMs = 150)
        val start = System.nanoTime()
        try {
            stream.read()
            fail("expected timeout")
        } catch (e: IOException) {
            assertTrue(e.message?.contains("timed out") == true)
        }
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
        assertTrue("timeout should be near 150ms, was $elapsedMs", elapsedMs in 100..2_000)
    }

    @Test
    fun `multi-thread producer consumer preserves byte stream`() {
        val stream = CronetBodyStream(capacity = 2, stallTimeoutMs = 10_000)
        val chunks = 200
        val chunk = ByteArray(997) { (it % 251).toByte() }
        val producer = thread {
            for (i in 0 until chunks) {
                while (!stream.onChunk(chunk)) Thread.sleep(1)
            }
            stream.onEnd()
        }
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (true) {
            val n = stream.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        producer.join(5_000)
        val expected = ByteArray(chunks * 997)
        for (i in 0 until chunks) {
            System.arraycopy(chunk, 0, expected, i * 997, 997)
        }
        assertArrayEquals(expected, out.toByteArray())
    }
}
