package com.fluxengine.engine

/**
 * Authoritative task states (spec §05). Transitions are validated by
 * [StateMachine]; one controller owns all transitions.
 *
 * Checkpoint A uses: CREATED -> DOWNLOADING -> VERIFYING -> PUBLISHING -> COMPLETED,
 * with FAILED / CANCELLED terminal exits. Remaining states are introduced by
 * later checkpoints (D: queue/pause/retry, E: waiting states).
 */
enum class FluxState {
    CREATED,
    QUEUED,
    RESOLVING,
    DOWNLOADING,
    PAUSING,
    PAUSED,
    WAITING_FOR_NETWORK,
    WAITING_FOR_STORAGE,
    WAITING_FOR_PERMISSION,
    RETRY_WAIT,
    VERIFYING,
    PUBLISHING,
    COMPLETED,
    FAILED,
    CANCELLED;

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELLED
}
