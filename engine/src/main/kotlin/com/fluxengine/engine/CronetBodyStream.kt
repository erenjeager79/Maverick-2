package com.fluxengine.engine

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Blocking bridge from an async producer (Cronet read callbacks) to the
 * engine's blocking [InputStream] contract — spec §07: streaming bodies,
 * backpressure, never load entire files into memory.
 *
 * This class deliberately contains **no Cronet types**: it is the
 * JVM-testable core of the app-side `CronetTransport` (checkpoint G), so
 * the equivalence behaviour (ordering, EOF, errors, cancellation wake-up,
 * backpressure gating) is covered by `:engine:test` on every CI run.
 *
 * Backpressure: at most [capacity] chunks sit in the queue. The producer
 * asks [onChunk] whether another read may be issued (it returns false when
 * the queue is full) and is notified via [onConsumed] once the consumer
 * drained an event — the transport only issues the next async read when
 * allowed, so a slow consumer stops producer reads instead of growing
 * memory.
 */
class CronetBodyStream(
    capacity: Int = 4,
    /** Stall timeout for a single blocking read (mirrors OkHttp read timeout). */
    private val stallTimeoutMs: Long = 30_000,
) : InputStream() {

    private sealed class Event {
        class Chunk(val bytes: ByteArray) : Event()
        object End : Event()
        class Fail(val error: Throwable) : Event()
    }

    private val queue = ArrayBlockingQueue<Event>(capacity.coerceAtLeast(1))

    @Volatile
    private var closed = false

    /** Sticky EOF: once [Event.End] is delivered, every later read is -1. */
    @Volatile
    private var ended = false

    private var current: ByteArray? = null
    private var offset = 0

    /** Invoked (on the consumer thread) after an event left the queue. */
    @Volatile
    var onConsumed: (() -> Unit)? = null

    /**
     * Producer: offer a body chunk.
     *
     * @return true when the chunk was queued; false when it was NOT (stream
     *   closed) — the producer must retry or stop. Room for the *next* read
     *   is queried separately via [hasRoom] (conflating the two caused
     *   duplicate offers under producer-retry backpressure, defect #24).
     */
    fun onChunk(bytes: ByteArray): Boolean {
        if (closed) return false
        return queue.offer(Event.Chunk(bytes))
    }

    /** Producer: body finished normally (FIFO keeps it after all chunks). */
    fun onEnd() {
        // Terminal events must not be dropped on a full queue: wait for the
        // consumer to drain (bounded — if the consumer abandoned the stream,
        // its own stall timeout surfaces the failure instead).
        queue.offer(Event.End, 30, TimeUnit.SECONDS)
    }

    /** Producer: request failed, timed out or was cancelled. */
    fun onError(error: Throwable) {
        if (closed) return
        queue.offer(Event.Fail(error), 30, TimeUnit.SECONDS)
    }

    /** True while another chunk can be queued without blocking. */
    fun hasRoom(): Boolean = queue.remainingCapacity() > 0

    override fun read(): Int {
        val one = ByteArray(1)
        val n = read(one, 0, 1)
        return if (n < 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(dst: ByteArray, off: Int, len: Int): Int {
        require(off >= 0 && len >= 0 && off + len <= dst.size) {
            "bad range off=$off len=$len size=${dst.size}"
        }
        if (len == 0) return 0
        if (ended) return -1 // sticky EOF (defect #25)
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(stallTimeoutMs)

        current?.let { cur ->
            return copyOut(cur, dst, off, len)
        }

        while (true) {
            val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())
            if (remainingMs <= 0) throw IOException("read timed out after ${stallTimeoutMs}ms")
            val ev = try {
                queue.poll(remainingMs.coerceAtLeast(1), TimeUnit.MILLISECONDS)
            } catch (ie: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("read interrupted", ie)
            }
            when (ev) {
                is Event.Chunk -> {
                    current = ev.bytes // keep remainder for subsequent reads
                    val n = copyOut(ev.bytes, dst, off, len)
                    onConsumed?.invoke()
                    return n
                }
                is Event.End -> {
                    ended = true
                    return -1
                }
                is Event.Fail -> throw asIo(ev.error)
                null -> continue // stall check happens at loop top
            }
        }
    }

    private fun copyOut(src: ByteArray, dst: ByteArray, off: Int, len: Int): Int {
        val n = minOf(len, src.size - offset)
        if (n <= 0) { // exhausted current chunk (0-length chunk edge case)
            current = null
            offset = 0
            onConsumed?.invoke()
            return read(dst, off, len)
        }
        System.arraycopy(src, offset, dst, off, n)
        offset += n
        if (offset >= src.size) {
            current = null
            offset = 0
        }
        return n
    }

    override fun close() {
        if (closed) return
        closed = true
        queue.clear()
        // Wake any blocked reader so close() never leaves a thread hanging.
        queue.offer(Event.Fail(IOException("stream closed")))
    }

    private fun asIo(t: Throwable): IOException =
        t as? IOException ?: IOException(t.message ?: t.javaClass.simpleName, t)
}
