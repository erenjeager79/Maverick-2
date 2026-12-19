package com.fluxengine.engine

/**
 * A byte range with exclusive end — internal representation per spec §08:
 * `[startInclusive, endExclusive)`. [httpRange] translates to HTTP's
 * inclusive syntax at the transport boundary.
 */
data class Segment(val start: Long, val endExclusive: Long) {
    init {
        require(endExclusive > start) { "empty segment [$start,$endExclusive)" }
    }

    val length: Long get() = endExclusive - start

    /** HTTP inclusive bounds: `bytes=start-(endExclusive-1)`. */
    val httpRange: LongRange get() = start until endExclusive

    /** Remaining segment after [committed] bytes were written from [start]. */
    fun progressed(committed: Long): Segment {
        require(committed in 0 until length)
        return Segment(start + committed, endExclusive)
    }
}

/**
 * Splits a range into small contiguous segments for dynamic assignment
 * (spec §08: prefer dynamically assigned bounded ranges over enormous fixed
 * chunks; exclusive ownership — no overlap, no gaps).
 */
object SegmentPlanner {

    /**
     * Splits `[start, endExclusive)` into at most [maxSegments] non-empty
     * segments whose union is exactly the input (contiguous, disjoint).
     * Never produces more segments than bytes (single-byte ranges allowed).
     */
    fun plan(start: Long, endExclusive: Long, maxSegments: Int): List<Segment> {
        val total = endExclusive - start
        require(total > 0) { "nothing to plan: [$start,$endExclusive)" }
        require(maxSegments > 0)
        val count = minOf(maxSegments.toLong(), total).toInt()
        val base = total / count
        val remainder = total % count
        val out = ArrayList<Segment>(count)
        var pos = start
        for (i in 0 until count) {
            val len = base + if (i < remainder) 1 else 0
            out.add(Segment(pos, pos + len))
            pos += len
        }
        return out
    }

    /**
     * Complement of [done] inside `[start, endExclusive)` (spec §11 resume
     * from exact committed ranges): merged, sorted gaps that exactly cover
     * what is NOT yet durable. Overlaps inside [done] are unioned first.
     */
    fun remaining(done: List<Segment>, start: Long, endExclusive: Long): List<Segment> {
        require(endExclusive > start)
        val clipped = done
            .mapNotNull { s ->
                val from = maxOf(s.start, start)
                val to = minOf(s.endExclusive, endExclusive)
                if (to > from) Segment(from, to) else null
            }
            .sortedBy { it.start }
        val gaps = ArrayList<Segment>()
        var cursor = start
        for (s in clipped) {
            if (s.start > cursor) gaps.add(Segment(cursor, s.start))
            cursor = maxOf(cursor, s.endExclusive)
        }
        if (cursor < endExclusive) gaps.add(Segment(cursor, endExclusive))
        return gaps
    }
}
