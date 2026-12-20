# CHANGELOG (spec §23)

## 0.1.0-a1 — 2026-12-19 — CHECKPOINT A ✅
### Added
- Phase 0: environment probe, verified dependency versions, project memory docs.
- Checkpoint A: :engine single-stream downloader (streamed, 64 KiB buffer,
  FileChannel partial-write handling, `.part` + SHA-256 + rename publication,
  structured cancellation via Call.cancel); UrlValidator; FluxState enum (16
  states); :app Compose Screen 1 (paste & download, progress, live speed,
  cancel/retry/open/share/remove, share-intent intake), spec palette theme.
- 18 unit tests (MockWebServer fault injection + URL validation).
- CI: test + lint + assembleDebug + CI_REPORT.md + APK artifact.
### Fixed (defects found by CI, all surgical)
1. AGP 9 built-in Kotlin: removed fatal kotlin-android plugin.
2. Custom build type: `create("benchmark")` instead of accessor.
3. `matchingFallbacks` is a val list — mutate, don't assign.
4. Missing `kotlinx.coroutines.isActive` import.
5. compileSdk must be 37.1 (Compose BOM) — verified `compileSdk { version =
   release(37) { minorApiLevel = 1 } }` DSL from official docs.
6. `fileNameFromUrl` returned host as filename for pathless URLs.
7. Truncation test: transport IOException is a valid failure classification.
8-10. Lint warnings: okhttp `api()` exposure, platform clipboard, try/catch.
11. Clipboard read: `getText()` doesn't exist on new Clipboard API — used
   platform ClipboardManager (verified stable API).

## Unreleased — CHECKPOINT B (2026-12-19)
### Added
- FLUX RESOLVE: manual redirects (limit 10, scheme allowlist, cross-origin
  credential stripping), metadata capture from the transfer GET, Content-Disposition
  (quoted/bare/RFC 5987 with correct percent-decoding), HTML rejection
  (Content-Type + first-bytes sniff), TransferTimings (§13), destination
  conflict suffixes, authorized-download headers.
- 22 new tests → 40/40 green.
### Fixed
- #12 trailing lambda rebound to onHeaders after signature change.
- (nothing pending)

### [Unreleased]

### Checkpoint I — Competitive delivery — GREEN (run 50595392085)
- §24 nine-perspective audit: findings K10–K15; defect K14
  (LearningCore races) fixed with `@Synchronized`; no release-blocking
  defect open.
- §22: CI assembles + uploads debug AND R8-minified non-debuggable
  benchmark APKs with SHA-256 in CI_REPORT.
- §25: delivery docs completed (install/update, UNVERIFIED benchmark
  repro instructions, status labels).

### Checkpoint H — Intelligent engine (§12 FLUX LEARN) — GREEN (run 50594256266)
- New: `LearningCore` (engine, pure JVM) — hostname-keyed profiles
  (signed URLs structurally impossible), §12 guardrail filtering,
  confidence/expiry, regression rollback, transport auto-selection
  (+15% threshold), no ML framework.
- New: Room `perf_profiles` (v1→v2 additive migration),
  `LearningRepository`, one-shot completion hook with measured values
  only, learned worker prior into AUTO gap planning, AUTO-mode learned
  transport preference.
- Tests: `LearningTest` (16) — 155/155 green; APK 16,153,063 B,
  SHA-256
  `aea36c8d9d2853a82ad2feaffb7a6279be6a20d99abd7d0f52f073dca9fdae6e`.
- Defect #28: hard minimum-observation gate (confidence alone leaked).

### Checkpoint G — Dual transport (Cronet) — GREEN (run 50591340065)
- New: `CronetTransport` (app module, spec §07/§16) — manual redirects
  identical to OkHttpTransport, streaming body via `CronetBodyStream`
  (engine, JVM-tested),30 s header/body timeouts, job cancellation.
- New: transport selection setting (OKHTTP/CRONET/AUTO) on Screen 2;
  swaps deferred while transfers are active; OkHttp fallback everywhere.
- Deps (§03 probed): play-services-cronet 18.1.1 + cronet-api 500.1.0;
  embedded cronet-bundled (+~10 MB) evaluated and excluded pending
  measurable benefit (§16).
- Tests: +16 (CronetBodyStreamTest, HttpTransportContractTest) —
  139/139 green; APK 16,120,295 B (+895 KB measured Cronet cost),
  SHA-256
  `48c9f8ac72c801dc348353b48c9cb994e1f0bbc3b7bd105aa4a9b18c0906a44d`.
- CI: collector now extracts lint `Error:` lines (diagnosability).
- Defects #20–#27 fixed (see PROGRESS). — Checkpoint C (green: run 50542122840, 60/60, 4.12× bench)

#### Added
- `HttpTransport` interface, `OkHttpTransport` (manual redirects, credential
  hygiene, identity encoding, Range header, Job→Call cancellation hook),
  `TransportResponse` (Closeable), `ContentRangeParser`.
- `Segment`/`SegmentPlanner` (exclusive ranges, property-tested planning).
- `SegmentedDownloader`: 1 MiB probe mode selection, dynamic bounded segment
  workers, If-Range/version safety, bounded requeue with Retry-After,
  coverage→SHA-256→publish pipeline, single-worker delegation.
- Tests: SegmentPlannerTest, SegmentedDownloaderTest, RangeDispatcher fault
  injection, SegmentedBenchmarkTest (60 total tests); benchmark results now
  published in CI_REPORT.

#### Changed
- `SingleStreamDownloader` now runs on `HttpTransport` (redirect loop moved to
  `OkHttpTransport`); preopened-response mode added for probe reuse (§06).

### [Unreleased] — Checkpoint D (persistent engine)

#### Added
- Engine: DownloadStore/InMemoryDownloadStore, RetryPolicy,
  RecoveryPlanner, SegmentPlanner.remaining, ResumeState + gap-only
  resume with If-Range identity probe, PersistentDownloadManager (§05
  ops, generations, retry scheduling, park/restore).
- App: Room (downloads/segments, RoomDownloadStore), FluxApp wiring,
  TransferService foreground notifications with PAUSE/RESUME/CANCEL ALL,
  BootReceiver + RecoveryWorker, SettingsRepository (DataStore),
  network park/restore callback, ViewModel on persisted stream,
  Pause/Resume UI, POST_NOTIFICATIONS runtime request.
- Build: KSP 2.3.16, Room 2.8.5, WorkManager 2.10.1, DataStore 1.3.0;
  CI dependency-metadata probe step; full test-failure traces in
  CI_REPORT.

#### Fixed (during Checkpoint D hardening)
- Reported-coverage holes: failed segments now requeue whole (segments
  are only ever reported after force; partial prefixes were invisible).
- Resume with full durable coverage but .part already renamed accepts the
  published destination (kill-between-rename-and-record-update, §11).
- Transient identity-probe errors (408/425/429/5xx) keep the .part and
  surface `retry-after=`; only version changes discard durable state.
- OkHttp transparently re-issues 503s that carry `Retry-After: 0` —
  engine tests inject `Retry-After: 1` so FLUX's own bounded backoff is
  what gets exercised; the probe failure message now carries the server
  directive for RetryPolicy (§11).
- Green: run `50562684837` (`cbc6156`) — 97/97, lint ✓, APK
  15,171,217 B, SHA-256
  `7d49860160b6a6db7d9269d6ab646402df41a182a276ac5ec7be1cb70c546bf0`.

### [Unreleased] — Checkpoint E (adaptive engine)

#### Added
- Engine: `AdaptiveController` (§09 — trials with hysteresis, EMA,
  throttle/storage backoff, cooldowns, small-download guard, slow-tail),
  dynamic worker pool with segment-boundary rebalancing, window monitor,
  throttle/storage telemetry, `configureWorkers(AUTO|N)`.
- App: workers-mode wiring from DataStore, Screen 1 live worker count,
  Screen 2 settings panel (workers mode + resume-on-start).

#### Fixed
- Workers no longer exit after a bounded requeue (pool could drain to
  zero with work still queued → premature "Incomplete coverage").
- Green: run `50567015636` (`e893e93`) — 116/116, lint ✓, APK
  15,203,985 B, SHA-256
  `2cfa30224be532519e889c94fc6edb78e8383506124018eaf72850bba5e59210`.

### [Unreleased] — Checkpoint F (optimized engine)

#### Added
- Engine: `BufferPool` (§10 bounded reusable buffers) wired into worker
  loops, probe writer, hash re-read and single-stream fallback;
  `BufferBenchmarkTest` (16–512 KiB table published to CI report);
  >4 GiB sparse resume/publish test.
- Tests: `BufferPoolTest`, flake fix (synchronized report list in
  ResumeTest).

#### Measured (§10, run `50583916040`)
- Buffer table (MiB/s): 16 KB 1823.3 · 32 KB 1814.8 · 64 KB 1812.8 ·
  128 KB 1810.3 · 256 KB 1811.7 · 512 KB 1807.7 — spread < 1%,
  SHA-bound; keep 64 KiB (99.4% of best). Green: 123/123, lint ✓,
  APK 15,203,985 B, SHA-256
  `1c44d2bcdd36f04a5ecfd2af7046ba93c09ad497b7c5de9ce6c23e73654a167e`.
