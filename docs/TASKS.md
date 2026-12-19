# TASKS — micro-task board (spec §18)

Rule: one objective per task; INSPECT→…→CHECKPOINT cycle; never stack new
features on unresolved defects.

## Checkpoint A — first working APK (§21) ✅ DONE 2026-12-19
- [x] A0 Gradle wrapper + version catalog (versions verified via stable-probe)
- [x] A1 :engine/:app module skeletons, manifest, theme/palette
- [x] A2 UrlValidator (validation, sanitize, fallback name)
- [x] A3 SingleStreamDownloader (streamed GET, .part, SHA-256, publish)
- [x] A4 DownloadViewModel state controller + generation guard
- [x] A5 Compose Screen 1 (URL field, paste&download, progress, actions)
- [x] A6 MockWebServer tests (valid/empty/chunked/404/500/truncated/redirect/
      cancel/refused/headers) + UrlValidator tests — 18/18 green
- [x] A7 CI: test + lint + assemble + report + APK artifact
- [x] A8 First green CI run — 11 defects found & fixed surgically
- [x] A9 Checkpoint A review + PROGRESS update

## Checkpoint B — correct HTTP engine (IN PROGRESS — awaiting CI)
- [x] B1 Content-Disposition filename + conflict resolution (§06)
- [x] B2 Range capability probe: validate real 206/Content-Range (§06/§08)
- [x] B3 ETag/Last-Modified validators captured (§06)
- [x] B4 HTML/error page detection — never treat webpage as file (§06)
- [x] B5 Redirect policy: safe limits, strip Authorization cross-origin (§06)
- [x] B6 Timing instrumentation: monotonic TTFB/resolve/transfer (§13)
- [x] B7 Expired-URL / authorized-header handling (§06)
- [ ] B8 Checkpoint B tests + green CI + docs update

## Checkpoint C — parallel engine
- [ ] C1 HttpTransport interface extraction (OkHttp behind it)
- [ ] C2 Range planner [start,end) → HTTP inclusive; exclusive ownership
- [ ] C3 Worker pool + positional writes per range
- [ ] C4 Single-stream fallback when Range ignored (never append 200 to partial)
- [ ] C5 Slow-worker detection + safe redistribution
- [ ] C6 Property tests: no overlap, no gaps, 64-bit offsets, stale workers
- [ ] C7 Fixed-worker benchmarks (2/4/8/16) → docs/BENCHMARKS.md

## Checkpoint D — persistent engine (Room, recovery, background)
## Checkpoint E — adaptive engine
## Checkpoint F — optimized engine
## Checkpoint G — dual transport (Cronet)
## Checkpoint H — intelligent engine (FLUX LEARN)
## Checkpoint I — competitive delivery + audit
