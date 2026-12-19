# ARCHITECTURE (spec §04/§23)

Two Gradle modules only (§02):

```
:engine  (pure Kotlin JVM — no Android/Compose/Activity deps)
  com.fluxengine.engine
    FluxState            — 16 explicit states, terminal flags (§05)
    DownloadSpec         — url, destination, expectedSha256
    DownloadProgress     — bytesDownloaded/totalBytes(-1 unknown)/rate (Long)
    DownloadResult       — Success | Failed | Cancelled
    UrlValidator         — direct http(s) validation, filename sanitize (§06)
    SingleStreamDownloader — streamed GET, 64KiB buffer, FileChannel writes,
                             .part + SHA-256 + rename publish, structured
                             cancellation via Call.cancel (§07/§10)

:app    (Compose Material 3, palette per §15)
  com.fluxengine.app
    MainActivity         — Screen 1, share-intent intake, FileProvider open/share
    DownloadViewModel    — authoritative controller, generation guard (§05)
    ui/Theme             — #090B10/#151922/#4388FF/#42D6A4/#F1F5F9
```

Target layering (later checkpoints, logical subsystems §04 — NOT modules):
RESOLVE/LEARN/ADAPTIVE/SCHEDULER/TRANSPORT/BUFFER/STORAGE/RECOVERY/BENCH as
packages inside :engine; `HttpTransport` interface lands in C, Cronet in G.

Data flow (A):
URL → ViewModel.start → validate → generation++ → downloader.downloadCatching
→ progress callbacks (generation-checked) → Success/Failed/Cancelled → StateFlow → Compose.

Invariants:
1. Bytes land in `.part` only; publish = verify + rename (§10).
2. Generation mismatch ⇒ callback/result discarded (§05 stale workers).
3. Cancellation ⇒ Call.cancel + ensureActive in every loop (§17).
4. Sizes/rates/offsets are Long (§08).
5. Unknown length stays -1 — never fake 0 (§10/§15).
