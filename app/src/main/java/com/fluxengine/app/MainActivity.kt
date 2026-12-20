package com.fluxengine.app

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.material3.Switch
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fluxengine.app.ui.FluxSpeed
import com.fluxengine.app.ui.FluxTheme
import com.fluxengine.engine.FluxState
import java.io.File
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val postNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Foreground-service notifications need runtime approval on 33+ (§14).
        if (Build.VERSION.SDK_INT >= 33) {
            postNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // Launch intent (share-into-app): only when explicitly shared (§15 —
        // no passive clipboard monitoring).
        val sharedText = if (intent?.action == Intent.ACTION_SEND) {
            intent.getStringExtra(Intent.EXTRA_TEXT)
        } else null

        setContent {
            FluxTheme {
                DownloadsScreen(
                    sharedUrl = sharedText,
                    onSharedUrlHandled = { intent.removeExtra(Intent.EXTRA_TEXT) },
                )
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "—"
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble() / 1024.0
    var unit = 0
    while (value >= 1024.0 && unit < units.size - 1) {
        value /= 1024.0
        unit++
    }
    return String.format(Locale.US, "%.1f %s", value, units[unit])
}

private fun formatSpeed(bps: Long): String = "${formatBytes(bps)}/s"

private fun formatEta(remaining: Long, bps: Long): String {
    if (remaining <= 0 || bps <= 0) return "—"
    val secs = remaining / bps
    return when {
        secs < 60 -> "${secs}s"
        secs < 3600 -> "${secs / 60}m ${secs % 60}s"
        else -> "${secs / 3600}h ${(secs % 3600) / 60}m"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    sharedUrl: String?,
    onSharedUrlHandled: () -> Unit,
    viewModel: DownloadViewModel = viewModel(),
) {
    val state by viewModel.ui.collectAsState()
    var urlInput by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    val context = LocalContext.current

    // §09 Screen 1: live worker target while a transfer runs.
    LaunchedEffect(state.isActive) {
        if (state.isActive) {
            while (true) {
                viewModel.refreshWorkerTarget()
                delay(500)
            }
        }
    }

    // Consume a shared URL exactly once (§15 receive shared URLs).
    remember(sharedUrl) {
        if (!sharedUrl.isNullOrBlank()) {
            urlInput = sharedUrl
            viewModel.onSharedUrl(sharedUrl)
            onSharedUrlHandled()
        }
        true
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("FLUX", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    TextButton(onClick = { showSettings = !showSettings }) {
                        Text(if (showSettings) "Done" else "Settings")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (showSettings) {
            SettingsPanel(
                state = state,
                onModeChange = viewModel::setWorkersMode,
                onAutoResumeChange = viewModel::setAutoResume,
                onTransportChange = viewModel::setTransportMode,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            )
            return@Scaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ---- URL input + paste & download (§15 Screen 1) ----
            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                label = { Text(stringResourceCompat("url_hint")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.surface,
                    focusedTextColor = MaterialTheme.colorScheme.onBackground,
                    unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        // Explicit user action only — never passive monitoring (§15).
                        // Platform ClipboardManager: stable API, no deprecation (the
                        // Compose LocalClipboard getText path does not exist).
                        @Suppress("DEPRECATION")
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE)
                            as ClipboardManager
                        val text = cm.primaryClip
                            ?.getItemAt(0)
                            ?.coerceToText(context)
                            ?.toString()
                            ?.trim()
                        if (!text.isNullOrEmpty()) {
                            urlInput = text
                            viewModel.start(text)
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResourceCompat("paste_download"))
                }
                Button(
                    onClick = { viewModel.start(urlInput) },
                    enabled = !state.isActive,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResourceCompat("download"))
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.surface)

            // ---- Active / finished download card ----
            if (state.state == FluxState.CREATED && state.fileName.isEmpty()) {
                Text(
                    text = stringResourceCompat("empty_downloads"),
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                DownloadCard(
                    state = state,
                    onPauseClick = viewModel::pause,
                    onResumeClick = viewModel::resume,
                    onCancel = viewModel::cancel,
                    onRetry = viewModel::retry,
                    onClear = viewModel::clear,
                    onOpen = { openFile(context, state.filePath) },
                    onShare = { shareFile(context, state.filePath) },
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** §15 Screen 2 — settings that are functional in this checkpoint. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsPanel(
    state: DownloadUiState,
    onModeChange: (String) -> Unit,
    onAutoResumeChange: (Boolean) -> Unit,
    onTransportChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "Settings",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(top = 8.dp),
        )

        Text("Workers", style = MaterialTheme.typography.titleMedium)
        Text(
            text = "AUTO adapts the worker count from measured throughput " +
                "(±1 trials, backoff on server throttling).",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("AUTO", "1", "2", "4", "8", "16").forEach { mode ->
                FilterChip(
                    selected = state.workersMode == mode,
                    onClick = { onModeChange(mode) },
                    label = { Text(mode) },
                )
            }
        }

        HorizontalDivider()

        Text("Transport", style = MaterialTheme.typography.titleMedium)
        Text(
            text = "Cronet uses HTTP/2 + HTTP/3 (QUIC) when Play services " +
                "provides it; otherwise FLUX falls back to OkHttp. Applied " +
                "between transfers — never mid-download.",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("okhttp", "cronet", "auto").forEach { mode ->
                FilterChip(
                    selected = state.transportMode == mode,
                    onClick = { onTransportChange(mode) },
                    label = { Text(mode.uppercase()) },
                )
            }
        }

        HorizontalDivider()

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Resume on start", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Continue unfinished transfers after a restart.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(
                checked = state.autoResume,
                onCheckedChange = onAutoResumeChange,
            )
        }

        HorizontalDivider()
        Text(
            text = "Destination folder, speed limits, Wi-Fi-only and " +
                "learning controls arrive with their checkpoints.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun DownloadCard(
    state: DownloadUiState,
    onPauseClick: () -> Unit,
    onResumeClick: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onClear: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = state.fileName.ifBlank { state.url },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stateLabel(state.state),
                style = MaterialTheme.typography.bodySmall,
                color = when (state.state) {
                    FluxState.COMPLETED -> FluxSpeed
                    FluxState.FAILED -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.primary
                },
            )

            // Progress: deterministic when total known, indeterminate when not (§15 no fake progress).
            val fraction = state.progressFraction
            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.background,
                )
            } else if (state.isActive) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.background,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${formatBytes(state.bytesDownloaded)} / " +
                        if (state.totalBytes >= 0) formatBytes(state.totalBytes) else "?",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (state.state == FluxState.DOWNLOADING) {
                    // Live speed in spec accent color (§15).
                    Text(
                        text = formatSpeed(state.bytesPerSecond),
                        style = MaterialTheme.typography.bodySmall,
                        color = FluxSpeed,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }

            if (state.state == FluxState.DOWNLOADING && state.totalBytes > 0) {
                val remaining = state.totalBytes - state.bytesDownloaded
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = "avg ${formatSpeed(state.averageBytesPerSecond)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = FluxSpeed,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        text = "ETA ${formatEta(remaining, state.bytesPerSecond)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = "workers ${state.workerTarget}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            if (state.state == FluxState.FAILED && state.errorMessage != null) {
                Text(
                    text = state.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (state.state == FluxState.COMPLETED && state.sha256 != null) {
                Text(
                    text = "SHA-256 ${state.sha256.take(16)}…",
                    style = MaterialTheme.typography.bodySmall,
                    color = FluxSpeed,
                    fontFamily = FontFamily.Monospace,
                )
            }

            // Actions (§15: pause/resume/cancel/retry, open/share, remove).
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    state.canPause -> {
                        OutlinedButton(onClick = onPauseClick) {
                            Text(stringResourceCompat("pause"))
                        }
                        OutlinedButton(onClick = onCancel) {
                            Text(stringResourceCompat("cancel"))
                        }
                    }
                    state.canResume -> {
                        OutlinedButton(onClick = onResumeClick) {
                            Text(stringResourceCompat("resume"))
                        }
                        OutlinedButton(onClick = onCancel) {
                            Text(stringResourceCompat("cancel"))
                        }
                    }
                    state.isActive -> OutlinedButton(onClick = onCancel) {
                        Text(stringResourceCompat("cancel"))
                    }
                    state.state == FluxState.FAILED -> {
                        OutlinedButton(onClick = onRetry) { Text(stringResourceCompat("retry")) }
                        TextButton(onClick = onClear) { Text(stringResourceCompat("remove")) }
                    }
                    state.state == FluxState.COMPLETED -> {
                        OutlinedButton(onClick = onOpen) { Text(stringResourceCompat("open")) }
                        OutlinedButton(onClick = onShare) { Text(stringResourceCompat("share")) }
                        TextButton(onClick = onClear) { Text(stringResourceCompat("remove")) }
                    }
                    state.state == FluxState.CANCELLED -> {
                        OutlinedButton(onClick = onRetry) { Text(stringResourceCompat("retry")) }
                        TextButton(onClick = onClear) { Text(stringResourceCompat("remove")) }
                    }
                }
            }
        }
    }
}

private fun stateLabel(state: FluxState): String = when (state) {
    FluxState.CREATED -> "Ready"
    FluxState.QUEUED -> "Queued"
    FluxState.RESOLVING -> "Resolving…"
    FluxState.DOWNLOADING -> "Downloading"
    FluxState.PAUSING -> "Pausing…"
    FluxState.PAUSED -> "Paused"
    FluxState.WAITING_FOR_NETWORK -> "Waiting for network"
    FluxState.WAITING_FOR_STORAGE -> "Waiting for storage"
    FluxState.WAITING_FOR_PERMISSION -> "Waiting for permission"
    FluxState.RETRY_WAIT -> "Retrying…"
    FluxState.VERIFYING -> "Verifying…"
    FluxState.PUBLISHING -> "Publishing…"
    FluxState.COMPLETED -> "Completed"
    FluxState.FAILED -> "Failed"
    FluxState.CANCELLED -> "Cancelled"
}

private fun openFile(context: Context, path: String?) {
    if (path.isNullOrBlank()) return
    val file = File(path)
    if (!file.exists()) return
    val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val mime = android.webkit.MimeTypeMap.getSingleton()
        .getMimeTypeFromExtension(file.extension.lowercase(Locale.US)) ?: "application/octet-stream"
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(Intent.createChooser(intent, "Open with"))
    } catch (_: Exception) {
        // No handler installed — silently ignore (user sees nothing actionable).
    }
}

private fun shareFile(context: Context, path: String?) {
    if (path.isNullOrBlank()) return
    val file = File(path)
    if (!file.exists()) return
    val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "application/octet-stream"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(Intent.createChooser(intent, "Share file"))
    } catch (_: Exception) {
        // No handler installed — silently ignore.
    }
}

// --- small helpers keeping the composable code readable ---

@Composable
private fun stringResourceCompat(name: String): String = when (name) {
    "url_hint" -> "Paste download URL"
    "paste_download" -> "Paste & Download"
    "download" -> "Download"
    "cancel" -> "Cancel"
    "retry" -> "Retry"
    "open" -> "Open"
    "share" -> "Share"
    "remove" -> "Remove"
    "empty_downloads" -> "No downloads yet"
    else -> name
}
