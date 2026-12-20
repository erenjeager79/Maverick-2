package com.fluxengine.engine

/**
 * §10 bounded reusable transfer buffers.
 *
 * One fixed-size buffer per concurrent user (workers, probe writer, hash
 * reader, single-stream fallback), allocated lazily up to [capacity] and
 * reused forever after — no per-segment allocation, no unbounded growth.
 *
 * Release discipline: every borrow site wraps its whole usage in
 * try/finally so buffers come back on success, failure and cancellation
 * alike (§10 "release buffers safely").
 */
internal class BufferPool(
    val bufferSize: Int,
    val capacity: Int,
) {
    init {
        require(bufferSize > 0) { "bufferSize must be positive" }
        require(capacity > 0) { "capacity must be positive" }
    }

    private val lock = Any()
    private val free = ArrayDeque<ByteArray>()
    private var allocated = 0

    /**
     * Borrow a buffer. Allocates on demand up to [capacity]; exceeding the
     * capacity is a programming error (more concurrent users than the pool
     * was sized for) and fails loudly rather than growing silently.
     */
    fun borrow(): ByteArray = synchronized(lock) {
        free.removeFirstOrNull()?.let { return it }
        check(allocated < capacity) {
            "BufferPool exhausted: $allocated/$capacity buffers in use"
        }
        allocated++
        ByteArray(bufferSize)
    }

    /** Return a buffer. Foreign sizes are dropped (never pooled). */
    fun giveBack(buffer: ByteArray) {
        if (buffer.size != bufferSize) return
        synchronized(lock) { free.addLast(buffer) }
    }

    /** Test/diagnostic counters. */
    fun allocatedCount(): Int = synchronized(lock) { allocated }

    fun availableCount(): Int = synchronized(lock) { free.size }
}
