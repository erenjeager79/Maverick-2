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
import com.fluxengine.app.transport.CronetTransport
import com.google.android.gms.net.CronetProviderInstaller
import org.chromium.net.CronetEngine
import com.fluxengine.engine.HttpTransport
import com.fluxengine.engine.OkHttpTransport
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

    /** §12 local learning core (pure JVM) + its Room-backed store. */
    lateinit var learning: com.fluxengine.engine.LearningCore
        private set
    lateinit var learningRepo: com.fluxengine.app.settings.LearningRepository
        private set

    /** Checkpoint G: lazily built Cronet transport (OkHttp stays fallback). */
    @Volatile
    private var cronetTransport: CronetTransport? = null

    /** True while any transfer runs — transport swaps defer until idle (§16). */
    @Volatile
    private var anyActive = false

    @Volatile
    private var pendingTransport: HttpTransport? = null

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        val db = FluxDatabase.get(this)
        store = RoomDownloadStore(db)
        settings = SettingsRepository(this)
        learning = com.fluxengine.engine.LearningCore()
        learningRepo = com.fluxengine.app.settings.LearningRepository(db, learning)
        appScope.launch {
            learningRepo.load().onFailure {
                Log.w(TAG, "learning load failed (starting fresh)", it)
            }
        }

        downloader = SegmentedDownloader(workers = 4)
        manager = PersistentDownloadManager(
            store = store,
            scope = appScope,
            downloader = downloader,
            storageCheck = { dir -> hasFreeSpace(dir) },
            onActiveChanged = { active ->
                anyActive = active
                if (!active) {
                    // Idle again: apply a transport swap the user chose
                    // during an active transfer (§16 — never mid-response).
                    pendingTransport?.let {
                        pendingTransport = null
                        downloader.useTransport(it)
                        Log.i(TAG, "pending transport applied when idle")
                    }
                }
                updateForegroundService(active)
            },
        )

        // Checkpoint G: prepare the Play-services Cronet provider early
        // (async, best-effort). Failure is fine — the transport factory
        // falls back to OkHttp (§16 fallback).
        CronetProviderInstaller.installProvider(this)
            .addOnFailureListener { e ->
                Log.w(TAG, "Cronet provider unavailable, OkHttp fallback", e)
            }

        // §16 transport selection: OKHTTP / CRONET / AUTO. Applies only
        // while idle — an active response never switches transport; the
        // swap is parked and applied when the last transfer finishes.
        appScope.launch {
            runCatching {
                settings.transportMode.collect { mode ->
                    val transport = buildTransport(mode)
                    if (!anyActive) {
                        downloader.useTransport(transport)
                    } else {
                        pendingTransport = transport
                    }
                }
            }.onFailure { Log.w(TAG, "transport-mode apply failed", it) }
        }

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
    /**
     * §16 transport factory: CRONET (and AUTO) build the Cronet transport
     * once; any failure — no Play services, provider not installed —
     * falls back to OkHttp, which remains a functional fallback.
     */
    private fun buildTransport(mode: String): HttpTransport = when (mode) {
        "cronet" -> ensureCronet() ?: OkHttpTransport()
        "auto" -> when (learning.preferredTransport()) {
            // Learned, confident preference wins (§H); otherwise Cronet
            // when available, OkHttp as the ever-present fallback (§16).
            "okhttp" -> OkHttpTransport()
            else -> ensureCronet() ?: OkHttpTransport()
        }
        else -> OkHttpTransport()
    }

    private fun ensureCronet(): CronetTransport? {
        cronetTransport?.let { return it }
        synchronized(this) {
            cronetTransport?.let { return it }
            return runCatching {
                // HTTP/2 + HTTP/3 (QUIC) are enabled by Cronet defaults —
                // §16 HTTP/3 evaluation happens against real h3 endpoints
                // on device (UNVERIFIED in CI, §25).
                CronetEngine.Builder(this).build()
                    .let { CronetTransport(it) }
            }.onFailure { Log.w(TAG, "Cronet engine unavailable, OkHttp fallback", it) }
                .getOrNull()
                ?.also { cronetTransport = it }
        }
    }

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
