package com.fluxengine.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** §11 startup / process-death / device-restart recovery rules. */
class RecoveryPlannerTest {

    private fun rec(id: Long, state: FluxState) = DownloadRecord(
        id = id, url = "https://example.com/$id",
        destinationPath = "/tmp/$id.bin", state = state,
    )

    @Test
    fun `interrupted states resume when auto resume is on`() {
        val records = listOf(
            rec(1, FluxState.DOWNLOADING),
            rec(2, FluxState.QUEUED),
            rec(3, FluxState.RETRY_WAIT),
            rec(4, FluxState.WAITING_FOR_NETWORK),
            rec(5, FluxState.PAUSING),
            rec(6, FluxState.VERIFYING),
            rec(7, FluxState.PUBLISHING),
        )
        val plan = RecoveryPlanner.plan(records, autoResume = true)
        assertTrue(plan.all { it.action == RecoveryPlanner.Action.RESUME })
        assertTrue(plan.all { it.state == FluxState.QUEUED })
    }

    @Test
    fun `terminal and user intent states are left alone`() {
        val records = listOf(
            rec(1, FluxState.COMPLETED),
            rec(2, FluxState.FAILED),
            rec(3, FluxState.CANCELLED),
            rec(4, FluxState.PAUSED), // explicit pause must never auto-resume
            rec(5, FluxState.CREATED),
        )
        val plan = RecoveryPlanner.plan(records, autoResume = true)
        assertTrue(plan.all { it.action == RecoveryPlanner.Action.LEAVE })
        // States untouched.
        assertEquals(FluxState.PAUSED, plan[3].state)
    }

    @Test
    fun `auto resume off marks interrupted as failed`() {
        val records = listOf(rec(1, FluxState.DOWNLOADING), rec(2, FluxState.QUEUED))
        val plan = RecoveryPlanner.plan(records, autoResume = false)
        assertTrue(plan.all { it.action == RecoveryPlanner.Action.MARK_INTERRUPTED })
        assertTrue(plan.all { it.state == FluxState.FAILED })
    }

    @Test
    fun `every record gets exactly one decision with its id`() {
        val records = (1L..20L).map { rec(it, FluxState.DOWNLOADING) }
        val plan = RecoveryPlanner.plan(records, autoResume = true)
        assertEquals(20, plan.size)
        assertEquals((1L..20L).toList(), plan.map { it.id })
    }
}
