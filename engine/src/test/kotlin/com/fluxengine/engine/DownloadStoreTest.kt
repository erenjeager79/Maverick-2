package com.fluxengine.engine

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** §11 persistence semantics against the reference in-memory store. */
class DownloadStoreTest {

    private fun record(path: String = "/tmp/x.bin") = DownloadRecord(
        url = "https://example.com/f.bin",
        destinationPath = path,
        state = FluxState.QUEUED,
    )

    @Test
    fun `insert assigns id and get roundtrips`() = runBlocking {
        val store = InMemoryDownloadStore()
        val id = store.insert(record())
        val back = store.get(id)
        assertEquals(id, back?.id)
        assertEquals(FluxState.QUEUED, back?.state)
        assertEquals("https://example.com/f.bin", back?.url)
    }

    @Test
    fun `update persists state and validators`() = runBlocking {
        val store = InMemoryDownloadStore()
        val id = store.insert(record())
        store.update(
            store.get(id)!!.copy(
                state = FluxState.DOWNLOADING,
                etag = "\"abc\"",
                totalBytes = 12345L,
                generation = 3L,
            )
        )
        val back = store.get(id)!!
        assertEquals(FluxState.DOWNLOADING, back.state)
        assertEquals("\"abc\"", back.etag)
        assertEquals(12345L, back.totalBytes)
        assertEquals(3L, back.generation)
    }

    @Test
    fun `observeAll emits updates`() = runBlocking {
        val store = InMemoryDownloadStore()
        val id = store.insert(record())
        store.update(store.get(id)!!.copy(state = FluxState.DOWNLOADING))
        val list = store.observeAll().first()
        assertEquals(1, list.size)
        assertEquals(FluxState.DOWNLOADING, list[0].state)
    }

    @Test
    fun `segment replace and upsert keep exact committed ranges`() = runBlocking {
        val store = InMemoryDownloadStore()
        val id = store.insert(record())
        store.replaceSegments(
            id, listOf(
                SegmentRecord(id, 0, 100, 100),
                SegmentRecord(id, 100, 200, 40),
            )
        )
        var segs = store.segmentsFor(id)
        assertEquals(2, segs.size)
        assertTrue(segs[0].isDone)
        assertEquals(40L, segs[1].committed)

        // Upsert progresses the partial segment.
        store.upsertSegment(SegmentRecord(id, 100, 200, 200))
        segs = store.segmentsFor(id)
        assertTrue(segs.all { it.isDone })

        // Upsert of an unknown range appends (resume bookkeeping).
        store.upsertSegment(SegmentRecord(id, 200, 300, 0))
        assertEquals(3, store.segmentsFor(id).size)

        store.clearSegments(id)
        assertTrue(store.segmentsFor(id).isEmpty())
    }

    @Test
    fun `delete removes record and segments`() = runBlocking {
        val store = InMemoryDownloadStore()
        val id = store.insert(record())
        store.upsertSegment(SegmentRecord(id, 0, 10, 10))
        store.delete(id)
        assertNull(store.get(id))
        assertTrue(store.segmentsFor(id).isEmpty())
        assertTrue(store.observeAll().first().isEmpty())
    }

    @Test
    fun `update of unknown id fails fast`() = runBlocking {
        val store = InMemoryDownloadStore()
        try {
            store.update(record().copy(id = 999))
            throw AssertionError("expected failure")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
