package com.fluxengine.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.os.StatFs
import android.util.Log
import androidx.core.content.ContextCompat
import com.fluxengine.app.background.TransferService
import com.fluxengine.app.data.FluxDatabase
import com.fluxengine.app.data.RoomDownloadStore
import com.fluxengine.app.settings.SettingsRepository
import com.fluxengine.engine.PersistentDownloadManager
import com.fluxengine.engine.SegmentedDownloader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

/**
 * Application wiring for checkpoint D: Room store, [PersistentDownloadManager],
 * notification channel, foreground-service hook and startup recovery (§11/§14).
 */
class FluxApp : Application() {

    companion object {
        const val CHANNEL_ID = "flux_transfers"
        const val MIN_FREE_BYTES = 64L * 1024 * 1024 // low-storage floor (§10)
        private const val TAG = "FluxApp"
    }

    lateinit var store: RoomDownloadStore
        private set
    lateinit var settings: SettingsRepository
        private set
    lateinit var manager: PersistentDownloadManager
        private set
    lateinit var downloader: SegmentedDownloader
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        store = RoomDownloadStore(FluxDatabase.get(this))
        settings = SettingsRepository(this)

        downloader = SegmentedDownloader(workers = 4)
        manager = PersistentDownloadManager(
            store = store,
            scope = appScope,
            downloader = downloader,
            storageCheck = { dir -> hasFreeSpace(dir) },
            onActiveChanged = { active -> updateForegroundService(active) },
        )

        // §09 workers mode: AUTO → adaptive controller, "N" → fixed N.
        // Takes effect for the next run of each download (safe: a running
        // transfer keeps the pool it started with).
        appScope.launch {
            runCatching {
                settings.workersMode.collect { mode ->
                    downloader.configureWorkers(mode)
                }
            }.onFailure { Log.w(TAG, "workers-mode apply failed", it) }
        }

        // Startup recovery (§11): classify persisted state, resume what the
        // user allows. Auto-resume preference is read asynchronously.
        appScope.launch {
            runCatching {
                val autoResume = settings.autoResumeNow()
                manager.recoverAll(autoResume = autoResume)
            }.onFailure { Log.w(TAG, "startup recovery failed", it) }
        }

        // Network transitions (§11): park on loss, restore on reconnect.
        val connectivity = getSystemService(ConnectivityManager::class.java)
        connectivity.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    notifyNetworkAvailable()
                }

                override fun onLost(network: Network) {
                    manager.parkActiveForNetwork()
                }
            }
        )
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_description)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** §10 low-storage protection: destination volume needs headroom. */
    private fun hasFreeSpace(dir: File): Boolean = try {
        val target = when {
            dir.exists() -> dir
            dir.parentFile?.exists() == true -> dir.parentFile!!
            else -> return true
        }
        val stat = StatFs(target.path)
        stat.availableBlocksLong * stat.blockSizeLong > MIN_FREE_BYTES
    } catch (e: Exception) {
        true // unknown storage state: do not block the transfer
    }

    /**
     * §14 background execution: promote to a foreground service while
     * transfers are active, release when idle. The service reads live state
     * from [manager].
     */
    private fun updateForegroundService(active: Boolean) {
        runCatching {
            // Always via startForegroundService: plain startService from the
            // background throws on API 26+, and the service always promotes
            // to foreground first (5s window) before deciding to stop.
            val intent = Intent(this, TransferService::class.java)
                .putExtra(TransferService.EXTRA_ACTIVE, active)
            ContextCompat.startForegroundService(this, intent)
        }.onFailure { Log.w(TAG, "foreground service update failed", it) }
    }

    /** Used by MainActivity on network restoration (§11). */
    fun notifyNetworkAvailable() {
        appScope.launch {
            runCatching {
                manager.resumeWaitingFor(
                    com.fluxengine.engine.FluxState.WAITING_FOR_NETWORK
                )
            }
        }
    }
}
