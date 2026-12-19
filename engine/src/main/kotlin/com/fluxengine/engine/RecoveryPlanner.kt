package com.fluxengine.engine

/**
 * Startup / reboot recovery classification (spec §11: crash and
 * process-death recovery, device restart recovery, interrupted publication
 * recovery). Pure function — no I/O — so every rule is JVM-testable.
 */
object RecoveryPlanner {

    /** States that mean "a transfer was in flight when we died". */
    val INTERRUPTED_STATES = setOf(
        FluxState.DOWNLOADING,
        FluxState.PAUSING,
        FluxState.VERIFYING,
        FluxState.PUBLISHING,
        FluxState.QUEUED,
        FluxState.RESOLVING,
        FluxState.RETRY_WAIT,
        FluxState.WAITING_FOR_NETWORK,
        FluxState.WAITING_FOR_STORAGE,
        FluxState.WAITING_FOR_PERMISSION,
    )

    /** Terminal states: nothing to recover. */
    val TERMINAL_STATES = setOf(
        FluxState.COMPLETED,
        FluxState.FAILED,
        FluxState.CANCELLED,
        FluxState.PAUSED, // explicit user intent — never auto-resume
    )

    enum class Action { RESUME, MARK_INTERRUPTED, LEAVE }

    data class Decision(val id: Long, val action: Action, val state: FluxState)

    /**
     * @param autoResume when false, interrupted tasks are marked FAILED with
     *   an interruption message instead of being resumed (user setting).
     */
    fun plan(records: List<DownloadRecord>, autoResume: Boolean): List<Decision> =
        records.map { r ->
            when {
                r.state in TERMINAL_STATES -> Decision(r.id, Action.LEAVE, r.state)
                r.state == FluxState.COMPLETED -> Decision(r.id, Action.LEAVE, r.state)
                r.state == FluxState.CREATED -> Decision(r.id, Action.LEAVE, r.state)
                !autoResume -> Decision(
                    r.id, Action.MARK_INTERRUPTED,
                    if (r.state == FluxState.FAILED) FluxState.FAILED
                    else FluxState.FAILED,
                )
                // Interrupted mid-flight (or queued/retrying): bump generation
                // so any stale worker from before death is invalidated (§05),
                // then resume.
                else -> Decision(r.id, Action.RESUME, FluxState.QUEUED)
            }
        }

    /** Message stored when a transfer is marked interrupted instead of resumed. */
    const val INTERRUPTED_MESSAGE = "Interrupted by process death or device restart"
}
