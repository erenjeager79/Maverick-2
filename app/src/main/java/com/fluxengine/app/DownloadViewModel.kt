package com.fluxengine.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fluxengine.engine.DestinationResolver
import com.fluxengine.engine.DownloadRecord
import com.fluxengine.engine.FluxState
import com.fluxengine.engine.UrlValidator
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/** UI-visible snapshot of one download (single active download, §15). */
data class DownloadUiState(
    val state: FluxState = FluxState.CREATED,
    val url: String = "",
    val fileName: String = "",
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L, // -1 = unknown, never fake 0 (§15 no fake progress)
    val bytesPerSecond: Long = 0L,
    val averageBytesPerSecond: Long = 0L,
    val sha256: String? = null,
    val filePath: String? = null,
    val errorMessage: String? = null,
    /** Resource validator persisted with the record for resume (§06/§11). */
    val etag: String? = null,
    /** §09/§15 Screen 2: selected workers mode (AUTO or a fixed count). */
    val workersMode: String = "AUTO",
    /** §16 Screen 2: transport selection OKHTTP/CRONET/AUTO. */
    val transportMode: String = "okhttp",
    /** §09 Screen 2: automatic resume on start preference. */
    val autoResume: Boolean = true,
    /** §09 Screen 1: live worker target of the running transfer. */
    val workerTarget: Int = 1,
) {
    val progressFraction: Float?
        get() = if (totalBytes > 0) {
            (bytesDownloaded.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        } else null

    val isActive: Boolean
        get() = state == FluxState.DOWNLOADING ||
            state == FluxState.RESOLVING ||
            state == FluxState.VERIFYING ||
            state == FluxState.PUBLISHING ||
            state == FluxState.QUEUED ||
            state == FluxState.PAUSING ||
            state == FluxState.RETRY_WAIT

    val canPause: Boolean
        get() = state == FluxState.DOWNLOADING ||
            state == FluxState.QUEUED ||
            state == FluxState.RESOLVING

    val canResume: Boolean
        get() = state == FluxState.PAUSED ||
            state == FluxState.RETRY_WAIT ||
            state == FluxState.WAITING_FOR_NETWORK ||
            state == FluxState.WAITING_FOR_STORAGE
}

/**
 * Checkpoint D: the UI observes the persisted [DownloadRecord] stream from
 * [PersistentDownloadManager] (§05 operations enqueue/pause/resume/cancel/
 * retry route through the manager; the store is the single source of truth
 * and survives process death).
 */
class DownloadViewModel(app: Application) : AndroidViewModel(app) {

    private val manager: com.fluxengine.engine.PersistentDownloadManager
        get() = (getApplication<Application>() as FluxApp).manager

    /** §12 learning: frozen avg speed of the last active window. */
    private var lastActiveAvgBps = 0L

    /** Transition detection so a record is learned exactly once (§12). */
    private var lastRecordState = FluxState.CREATED

    private val _ui = MutableStateFlow(DownloadUiState())
    val ui: StateFlow<DownloadUiState> = _ui.asStateFlow()

    private var observedId: Long? = null
    private var observeJob: Job? = null

    init {
        viewModelScope.launch {
            val app = getApplication<Application>() as FluxApp
            app.settings.workersMode.collect { mode ->
                _ui.update { it.copy(workersMode = mode) }
            }
        }
        viewModelScope.launch {
            val app = getApplication<Application>() as FluxApp
            app.settings.transportMode.collect { mode ->
                _ui.update { it.copy(transportMode = mode) }
            }
        }
        viewModelScope.launch {
            val app = getApplication<Application>() as FluxApp
            app.settings.autoResumeOnStart.collect { enabled ->
                _ui.update { it.copy(autoResume = enabled) }
            }
        }
    }

    /** §09 Screen 2: manual worker selection or AUTO. */
    fun setWorkersMode(mode: String) {
        viewModelScope.launch {
            (getApplication<Application>() as FluxApp).settings.setWorkersMode(mode)
        }
    }

    fun setTransportMode(mode: String) {
        viewModelScope.launch {
            (getApplication<Application>() as FluxApp).settings.setTransportMode(mode)
        }
    }

    /** §15 Screen 2: automatic resume on start. */
    fun setAutoResume(enabled: Boolean) {
        viewModelScope.launch {
            (getApplication<Application>() as FluxApp).settings.setAutoResumeOnStart(enabled)
        }
    }

    /** §09 Screen 1: refresh the live worker target (called while active). */
    fun refreshWorkerTarget() {
        _ui.update { it.copy(workerTarget = manager.workerTarget()) }
    }

    // Speed bookkeeping (transient — never persisted, §13 honest metrics).
    private var lastBytes = 0L
    private var lastAtMs = 0L
    private var firstActiveAtMs = 0L

    fun start(rawUrl: String) {
        val url = rawUrl.trim()
        if (!UrlValidator.isValidDirectUrl(url)) {
            _ui.update {
                it.copy(state = FluxState.FAILED, errorMessage = "Enter a valid http(s) URL")
            }
            return
        }
        // Prevent duplicate execution of an active download (§05).
        if (_ui.value.isActive) return

        val fileName = UrlValidator.fileNameFromUrl(url)
        // Conflict resolution before download starts (§06): never silently
        // overwrite an existing completed file.
        val downloadsDir = File(getApplication<Application>().filesDir, "downloads")
        val dest = DestinationResolver.resolve(downloadsDir, fileName)

        _ui.update {
            DownloadUiState(
                state = FluxState.RESOLVING,
                url = url,
                fileName = dest.name,
            )
        }
        resetSpeedBookkeeping()

        viewModelScope.launch {
            val id = manager.enqueue(
                com.fluxengine.engine.PersistentDownloadManager.EnqueueRequest(
                    url = url,
                    destination = dest,
                )
            )
            observedId = id
            observeRecord(id)
        }
    }

    private fun observeRecord(id: Long) {
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            manager.observeAll().collect { list ->
                val rec = list.find { it.id == id } ?: return@collect
                applyRecord(rec)
            }
        }
    }

    /** Map a persisted record onto the UI snapshot (§15 honest values). */
    private fun applyRecord(rec: DownloadRecord) {
        val now = System.currentTimeMillis()
        var instantSpeed = 0L
        var avgSpeed = 0L

        if (rec.state == FluxState.DOWNLOADING) {
            if (firstActiveAtMs == 0L) firstActiveAtMs = now
            val dtSec = (now - lastAtMs) / 1000.0
            if (lastAtMs > 0 && dtSec in 0.0..5.0) {
                instantSpeed = ((rec.bytesDownloaded - lastBytes) / dtSec).toLong()
            }
            val activeSec = (now - firstActiveAtMs) / 1000.0
            if (activeSec > 0.5) {
                avgSpeed = (rec.bytesDownloaded / activeSec).toLong()
            }
            if (avgSpeed > 0) lastActiveAvgBps = avgSpeed
            lastBytes = rec.bytesDownloaded
            lastAtMs = now
        } else if (rec.state != FluxState.DOWNLOADING && lastAtMs > 0) {
            // Leaving active transfer: freeze the last known speed at 0.
            lastAtMs = 0L
            instantSpeed = 0L
            if (rec.state == FluxState.COMPLETED) firstActiveAtMs = 0L
        }

        _ui.update {
            it.copy(
                state = rec.state,
                url = rec.url,
                fileName = rec.fileName ?: it.fileName,
                bytesDownloaded = rec.bytesDownloaded,
                totalBytes = rec.totalBytes,
                bytesPerSecond = instantSpeed.coerceAtLeast(0L),
                averageBytesPerSecond = avgSpeed.coerceAtLeast(0L),
                sha256 = rec.sha256,
                filePath = if (rec.state == FluxState.COMPLETED) {
                    rec.destinationPath
                } else null,
                errorMessage = rec.errorMessage,
                etag = rec.etag,
            )
        }

        // §12 FLUX LEARN: record the finished transfer exactly once, from
        // measured values only (never fabricated — §13).
        if (rec.state == FluxState.COMPLETED &&
            lastRecordState != FluxState.COMPLETED
        ) {
            learnFrom(rec, lastActiveAvgBps)
            lastActiveAvgBps = 0L
        }
        if (rec.state != FluxState.COMPLETED &&
            rec.state != FluxState.DOWNLOADING
        ) {
            lastActiveAvgBps = 0L // failed/cancelled → nothing to learn (§12)
        }
        lastRecordState = rec.state
    }

    /**
     * Build a [TransferSample] from honest fields only: throughput from
     * the engine-measured active-window average, workers from the live
     * target, transport from the active transport. Unknown metrics
     * (init latency, range size, server throttling) are passed as
     * 0/false — [LearningCore] treats them as "not learned from".
     */
    private fun learnFrom(rec: DownloadRecord, avgBps: Long) {
        if (avgBps <= 0 || rec.bytesDownloaded <= 0) return
        val app = getApplication<FluxApp>()
        val host = runCatching {
            java.net.URI(rec.url).host
        }.getOrNull() ?: return
        val transportName = when (app.downloader.transport) {
            is com.fluxengine.engine.OkHttpTransport -> "okhttp"
            is com.fluxengine.app.transport.CronetTransport -> "cronet"
            else -> return
        }
        val key = com.fluxengine.engine.ProfileKey(
            hostname = host,
            sizeCategory = com.fluxengine.engine.ProfileKey
                .sizeCategory(rec.bytesDownloaded),
            networkCategory = networkCategory(app),
            transport = transportName,
        )
        val sample = com.fluxengine.engine.TransferSample(
            key = key,
            payloadBytes = rec.bytesDownloaded,
            elapsedMs = rec.bytesDownloaded * 1000 / avgBps,
            workers = manager.workerTarget(),
            rangeBytes = 0L,      // unknown — not learned (§13)
            initLatencyMs = 0L,   // unknown — not learned (§13)
            completed = true,
            throttled = false,    // not observable here — documented limit
            rangeReliability = true, // COMPLETED ⇒ integrity verified
            observedAtMs = System.currentTimeMillis(),
        )
        app.learning.record(sample)
        app.downloader.setLearningPrior(app.learning.recommend(key)?.workers)
        viewModelScope.launch { app.learningRepo.save() }
    }

    private fun networkCategory(app: FluxApp): String {
        val cm = app.getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
            as android.net.ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "unknown"
        return when {
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
            else -> "other"
        }
    }

    private fun resetSpeedBookkeeping() {
        lastBytes = 0L
        lastAtMs = 0L
        firstActiveAtMs = 0L
    }

    fun pause() {
        val id = observedId ?: return
        if (!_ui.value.canPause) return
        manager.pause(id)
    }

    fun resume() {
        val id = observedId ?: return
        if (!_ui.value.canResume) return
        manager.resume(id)
    }

    fun cancel() {
        val id = observedId ?: return
        // Terminal states have nothing to stop; anything else may be
        // abandoned (running, paused, queued, waiting…).
        val s = _ui.value.state
        if (s == FluxState.COMPLETED || s == FluxState.CANCELLED) return
        manager.cancel(id)
    }

    fun clear() {
        if (_ui.value.isActive) return
        observeJob?.cancel()
        observeJob = null
        observedId = null
        resetSpeedBookkeeping()
        _ui.update { DownloadUiState() }
    }

    /** Retry the same resource: prefer the persisted task (§11 retry). */
    fun retry() {
        if (_ui.value.isActive) return
        val id = observedId
        val url = _ui.value.url
        viewModelScope.launch {
            val rec = id?.let { manager.get(it) }
            if (rec != null && rec.state == FluxState.FAILED) {
                manager.retry(rec.id)
                observeRecord(rec.id)
            } else if (url.isNotBlank()) {
                start(url)
            }
        }
    }

    fun onSharedUrl(url: String) {
        if (!_ui.value.isActive) start(url)
    }
}
