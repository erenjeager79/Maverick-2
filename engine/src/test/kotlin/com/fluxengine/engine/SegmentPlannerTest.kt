package com.fluxengine.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Range planner property tests (spec §20 SCHEDULER TESTS: uneven division,
 * single-byte ranges, large 64-bit offsets, no overlapping ownership,
 * no missing intervals, randomized allocation).
 */
class SegmentPlannerTest {

    private fun assertCoversExactly(
        segments: List<Segment>, start: Long, endExclusive: Long,
    ) {
        assertTrue("must produce segments", segments.isNotEmpty())
        assertEquals("first segment starts at range start", start, segments.first().start)
        assertEquals("last segment ends at range end", endExclusive, segments.last().endExclusive)
        var prevEnd = start
        for (s in segments) {
            assertEquals("contiguous — no gap/overlap", prevEnd, s.start)
            assertTrue("non-empty", s.length > 0)
            prevEnd = s.endExclusive
        }
        assertEquals("total covered", endExclusive - start, segments.sumOf { it.length })
    }

    @Test
    fun `even division`() {
        val segs = SegmentPlanner.plan(0, 100, 4)
        assertCoversExactly(segs, 0, 100)
        assertEquals(listOf(25L, 25L, 25L, 25L), segs.map { it.length })
    }

    @Test
    fun `uneven division distributes remainder`() {
        val segs = SegmentPlanner.plan(0, 10, 3)
        assertCoversExactly(segs, 0, 10)
        assertEquals(listOf(4L, 3L, 3L), segs.map { it.length })
    }

    @Test
    fun `more segments than bytes yields single-byte ranges`() {
        val segs = SegmentPlanner.plan(0, 3, 100)
        assertCoversExactly(segs, 0, 3)
        assertEquals(3, segs.size)
        assertTrue(segs.all { it.length == 1L })
    }

    @Test
    fun `single byte total`() {
        val segs = SegmentPlanner.plan(10, 11, 8)
        assertEquals(1, segs.size)
        assertEquals(Segment(10, 11), segs[0])
    }

    @Test
    fun `nonzero start offset`() {
        val segs = SegmentPlanner.plan(1000, 2000, 3)
        assertCoversExactly(segs, 1000, 2000)
    }

    @Test
    fun `large 64-bit offsets`() {
        // > 4 GiB range — Long arithmetic must not overflow/truncate (§08).
        val start = 4_000_000_000L
        val end = 9_000_000_000L
        val segs = SegmentPlanner.plan(start, end, 64)
        assertCoversExactly(segs, start, end)
        assertEquals(64, segs.size)
        assertTrue(segs.all { it.length >= 1L })
    }

    @Test
    fun `http range translation is inclusive`() {
        val seg = Segment(5, 10) // [5,10) → bytes=5-9
        assertEquals(5L, seg.httpRange.first)
        assertEquals(9L, seg.httpRange.last)
        assertEquals(5L, seg.length)
    }

    @Test
    fun `progressed requeues only the remainder`() {
        val seg = Segment(100, 200)
        val next = seg.progressed(40)
        assertEquals(Segment(140, 200), next)
        assertEquals(60L, next.length)
    }

    @Test
    fun `randomized planner properties`() {
        val rnd = Random(42) // deterministic seed
        repeat(200) {
            val start = rnd.nextLong(0, 1_000_000_000_000L)
            val len = rnd.nextLong(1, 5_000_000_000L)
            val maxSeg = rnd.nextInt(1, 64)
            val segs = SegmentPlanner.plan(start, start + len, maxSeg)
            assertCoversExactly(segs, start, start + len)
            assertTrue(segs.size <= maxSeg)
            assertTrue(segs.size <= len) // never more segments than bytes
        }
    }

    @Test
    fun `progressed rejects out of bounds`() {
        val seg = Segment(0, 10)
        try {
            seg.progressed(10)
            throw AssertionError("expected require failure")
        } catch (_: IllegalArgumentException) {
            // expected
        }
        try {
            seg.progressed(-1)
            throw AssertionError("expected require failure")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
