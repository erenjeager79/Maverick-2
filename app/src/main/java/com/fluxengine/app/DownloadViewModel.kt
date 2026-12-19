package com.fluxengine.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fluxengine.engine.DestinationResolver
import com.fluxengine.engine.DownloadProgress
import com.fluxengine.engine.DownloadResult
import com.fluxengine.engine.DownloadSpec
import com.fluxengine.engine.FluxState
import com.fluxengine.engine.SingleStreamDownloader
import com.fluxengine.engine.UrlValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/** UI-visible snapshot of one download (checkpoint A: single active download). */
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
    /** ETag captured from the response — persisted for resume in checkpoint D (§06). */
    val etag: String? = null,
) {
    val progressFraction: Float?
        get() = if (totalBytes > 0) {
            (bytesDownloaded.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        } else null

    val isActive: Boolean
        get() = state == FluxState.DOWNLOADING ||
            state == FluxState.RESOLVING ||
            state == FluxState.VERIFYING ||
            state == FluxState.PUBLISHING
}

/**
 * Single authoritative controller for the active download (spec §05).
 * Checkpoint A covers CREATED -> RESOLVING -> DOWNLOADING -> VERIFYING ->
 * PUBLISHING -> COMPLETED / FAILED / CANCELLED with generation guarding so a
 * cancelled job can never publish state afterwards.
 */
class DownloadViewModel(app: Application) : AndroidViewModel(app) {

    private val downloader = SingleStreamDownloader()

    private val _ui = MutableStateFlow(DownloadUiState())
    val ui: StateFlow<DownloadUiState> = _ui.asStateFlow()

    private var activeJob: Job? = null
    /** Generation id: bumped on every start/cancel to invalidate stale callbacks (§05). */
    private var generation: Long = 0L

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

        val gen = ++generation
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

        activeJob = viewModelScope.launch {
            val startedAt = System.nanoTime()
            val result = try {
                downloader.downloadCatching(
                    DownloadSpec(url = url, destination = dest),
                    onProgress = { p -> onProgress(gen, p, startedAt) },
                    onHeaders = { meta -> onHeaders(gen, meta) },
                )
            } catch (e: CancellationException) {
                // Job cancelled (user action or scope end): mark cancelled only
                // if this generation is still current (§05 stale-worker guard).
                if (gen == generation) {
                    _ui.update {
                        it.copy(state = FluxState.CANCELLED, bytesPerSecond = 0L)
                    }
                }
                throw e
            }
            if (gen != generation) return@launch // stale worker: discard result
            applyResult(result)
        }
        activeJob?.invokeOnCompletion { cause ->
            if (cause is CancellationException && gen == generation) {
                _ui.update { it.copy(state = FluxState.CANCELLED, bytesPerSecond = 0L) }
            }
        }
    }

    /** Metadata resolved from response headers (§06) — filename wins over URL guess. */
    private fun onHeaders(gen: Long, meta: com.fluxengine.engine.ResponseMetadata) {
        if (gen != generation) return // stale callback
        _ui.update { state ->
            state.copy(
                fileName = meta.fileName?.takeIf { it.isNotBlank() } ?: state.fileName,
                etag = meta.etag,
                totalBytes = if (state.totalBytes < 0 && meta.contentLength >= 0) {
                    meta.contentLength
                } else {
                    state.totalBytes
                },
            )
        }
    }

    private fun onProgress(gen: Long, p: DownloadProgress, startedAtNs: Long) {
        if (gen != generation) return // stale callback after cancel/restart
        val elapsedSec = (System.nanoTime() - startedAtNs) / 1e9
        val avg = if (elapsedSec > 0) (p.bytesDownloaded / elapsedSec).toLong() else 0L
        _ui.update {
            it.copy(
                state = FluxState.DOWNLOADING,
                bytesDownloaded = p.bytesDownloaded,
                totalBytes = p.totalBytes,
                bytesPerSecond = p.bytesPerSecond,
                averageBytesPerSecond = avg,
            )
        }
    }

    private fun applyResult(result: DownloadResult) {
        when (result) {
            is DownloadResult.Success -> _ui.update {
                it.copy(
                    state = FluxState.COMPLETED,
                    bytesDownloaded = result.bytesDownloaded,
                    totalBytes = if (result.totalBytes >= 0) result.totalBytes
                    else result.bytesDownloaded,
                    bytesPerSecond = 0L,
                    sha256 = result.sha256,
                    filePath = result.file.absolutePath,
                    errorMessage = null,
                )
            }
            is DownloadResult.Failed -> _ui.update {
                it.copy(
                    state = FluxState.FAILED,
                    bytesPerSecond = 0L,
                    errorMessage = result.message,
                )
            }
            DownloadResult.Cancelled -> _ui.update {
                it.copy(state = FluxState.CANCELLED, bytesPerSecond = 0L)
            }
        }
    }

    fun cancel() {
        if (!_ui.value.isActive) return
        generation++ // invalidate in-flight callbacks before cancelling
        activeJob?.cancel()
        _ui.update { it.copy(state = FluxState.CANCELLED, bytesPerSecond = 0L) }
    }

    fun clear() {
        if (_ui.value.isActive) return
        generation++
        _ui.update { DownloadUiState() }
    }

    /** Reset after failure so the user can retry the same URL (§05 retry). */
    fun retry() {
        val url = _ui.value.url
        if (url.isNotBlank() && !_ui.value.isActive) start(url)
    }

    fun onSharedUrl(url: String) {
        if (!_ui.value.isActive) start(url)
    }
}
