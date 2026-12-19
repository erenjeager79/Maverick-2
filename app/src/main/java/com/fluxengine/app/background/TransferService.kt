package com.fluxengine.app.background

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.fluxengine.app.FluxApp
import com.fluxengine.app.MainActivity
import com.fluxengine.app.R
import com.fluxengine.engine.FluxState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Foreground transfer service (spec §14): keeps downloads alive with the
 * screen off, exposes PAUSE ALL / RESUME ALL / CANCEL ALL notification
 * actions. Never assumed sticky — [START_NOT_STICKY] (§14).
 */
class TransferService : Service() {

    companion object {
        const val EXTRA_ACTIVE = "active"
        private const val NOTIF_ID = 42
        private const val ACTION_PAUSE_ALL = "com.fluxengine.app.action.PAUSE_ALL"
        private const val ACTION_RESUME_ALL = "com.fluxengine.app.action.RESUME_ALL"
        private const val ACTION_CANCEL_ALL = "com.fluxengine.app.action.CANCEL_ALL"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val active = intent?.getBooleanExtra(EXTRA_ACTIVE, true) ?: true

        // Always promote first: started via startForegroundService, we must
        // call startForeground within the platform window even when the very
        // next step is stopping (idle).
        val notification = buildNotification(0, -1)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIF_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }

        if (!active) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        // Live progress updates while foregrounded.
        observeJob?.cancel()
        observeJob = scope.launch {
            (application as FluxApp).manager.observeAll().collectLatest { list ->
                val activeRecs = list.filter {
                    it.state in setOf(
                        FluxState.DOWNLOADING, FluxState.QUEUED, FluxState.RESOLVING,
                        FluxState.VERIFYING, FluxState.PUBLISHING, FluxState.RETRY_WAIT,
                        FluxState.PAUSING, FluxState.WAITING_FOR_NETWORK,
                        FluxState.WAITING_FOR_STORAGE, FluxState.WAITING_FOR_PERMISSION,
                    )
                }
                val bytes = activeRecs.sumOf { it.bytesDownloaded.coerceAtLeast(0L) }
                val total = activeRecs.map { it.totalBytes }.filter { it > 0 }
                    .takeIf { it.size == activeRecs.size && activeRecs.isNotEmpty() }
                    ?.sum()
                val manager = getSystemService(NOTIFICATION_SERVICE)
                    as android.app.NotificationManager
                manager.notify(NOTIF_ID, buildNotification(activeRecs.size, total ?: -1L, bytes))
            }
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(
        activeCount: Int, totalBytes: Long, bytes: Long = 0L,
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pause = actionIntent(ACTION_PAUSE_ALL, 1)
        val resume = actionIntent(ACTION_RESUME_ALL, 2)
        val cancel = actionIntent(ACTION_CANCEL_ALL, 3)

        val builder = NotificationCompat.Builder(this, FluxApp.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.notif_title))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (activeCount > 0) {
            builder.setContentText(
                getString(R.string.notif_progress, activeCount)
            )
            if (totalBytes > 0) {
                val pct = ((bytes * 100) / totalBytes).toInt().coerceIn(0, 100)
                builder.setProgress(100, pct, false)
            } else {
                builder.setProgress(0, 0, true)
            }
            builder.addAction(0, getString(R.string.action_pause_all), pause)
            builder.addAction(0, getString(R.string.action_resume_all), resume)
            builder.addAction(0, getString(R.string.action_cancel_all), cancel)
        } else {
            builder.setContentText(getString(R.string.notif_idle))
            builder.setAutoCancel(true)
        }
        return builder.build()
    }

    private fun actionIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            this, requestCode,
            Intent(this, TransferActionReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    override fun onDestroy() {
        observeJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }
}
