package com.fluxengine.app.background

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.fluxengine.app.FluxApp
import com.fluxengine.engine.FluxState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Notification action entry points (§14 pause/resume/cancel actions):
 * PAUSE ALL / RESUME ALL / CANCEL ALL routed to the manager.
 */
class TransferActionReceiver : BroadcastReceiver() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? FluxApp ?: return
        val pending = goAsync()
        scope.launch {
            try {
                when (intent.action) {
                    "com.fluxengine.app.action.PAUSE_ALL" -> app.manager.pauseAll()
                    "com.fluxengine.app.action.RESUME_ALL" -> {
                        app.manager.resumeAll()
                        app.manager.resumeWaitingFor(FluxState.WAITING_FOR_NETWORK)
                        app.manager.resumeWaitingFor(FluxState.WAITING_FOR_STORAGE)
                    }
                    "com.fluxengine.app.action.CANCEL_ALL" -> {
                        val ids = app.manager.observeAll().first()
                            .filter {
                                it.state !in setOf(
                                    FluxState.COMPLETED, FluxState.CANCELLED,
                                )
                            }
                            .map { it.id }
                        ids.forEach { app.manager.cancel(it) }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
