# PROGRESS — checkpoint log (spec §23/§26)

## 2026-12-19 — CHECKPOINT B COMPLETE ✅
- CHECKPOINT: B — Correct HTTP engine (FLUX RESOLVE, §06)
- MICRO-TASK: B1–B8 (all)
- OBJECTIVE: Content-Disposition, range-hint capture, validators, HTML
  detection, redirect policy, timing instrumentation, conflict resolution
- IMPLEMENTED: manual redirect loop (limit 10, http(s)-only, cross-origin
  Authorization/Cookie/Proxy-Authorization stripping), metadata from same GET
  (no extra probe), RFC 5987 filename*, DestinationResolver conflicts,
  HTML rejection (Content-Type + body sniff), TransferTimings (monotonic),
  DownloadSpec.headers for authorized downloads, ViewModel wiring
- RISKS: none new; K5/K6/K8/K9 remain (K9 now CLOSED — HTML detection done)
- TESTS EXECUTED: 40/40 pass (run 50537598970), lint pass, APK 13,760,871 B
- DEFECTS FOUND: #12 trailing-lambda rebinding (self-caught pre-push review
  found 3 more: Content-Length assertion, URLDecoder '+' corruption,
  response-closed-before-Location-read)
- CORRECTIONS: see CHANGELOG
- BUILD STATUS: BUILD SUCCESSFUL
- APK STATUS: debug APK, SHA-256 0e79a8c0a2ad0b3524652ff04928a3bbe486406f2c04e44eadb0c7aca27537af
- NEXT TASK: Checkpoint C — parallel engine (HttpTransport, range planner,
  worker pool, fallback, property tests, fixed-worker benchmarks)

## 2026-12-19 — CHECKPOINT A COMPLETE ✅
- CHECKPOINT: A — First working APK (§21)
- MICRO-TASK: A0–A9 (all)
- OBJECTIVE: minimal Android project, Gradle, GitHub Actions, Compose UI,
  paste URL, single-stream OkHttp download, progress, cancellation, save and
  open file, integrity fixture test
- IMPLEMENTED: as listed in docs/TASKS.md (A0–A9 checked)
- RISKS: see docs/KNOWN_ISSUES.md (device tests, signing still open)
- TESTS EXECUTED: 18/18 unit tests pass (MockWebServer suite + URL validator);
  Android lint pass; assembleDebug pass
- DEFECTS FOUND: 11 total across 6 CI runs (all self-discovered, no user input)
- CORRECTIONS: see CHANGELOG + git history (AGP9 built-in Kotlin, create(),
  matchingFallbacks val, isActive import, compileSdk 37.1 DSL, filename
  parsing, truncation test, clipboard API)
- BUILD STATUS: **COMPILED — BUILD SUCCESSFUL (run 50529361591)**
- APK STATUS: **debug APK produced** — `app-debug.apk`, 13,744,487 bytes,
  SHA-256 `a289f9763c6b50864aede9e204def28f0a06a3093d191c795c0c9a5e7893b0a4`,
  artifact `flux-debug-apk` (13,253,405 bytes zipped)
- NEXT TASK: Checkpoint B — FLUX RESOLVE (Content-Disposition, range probe,
  validators, HTML detection, redirect policy, timing instrumentation)

## 2026-12-19 — Phase 0 + Checkpoint A coding
- Environment verified (docs/PROBE_RESULT.md, docs/DEPENDENCY_VERSIONS.md).
- All versions from official metadata (AGP 9.5.3, Kotlin 2.5.0, Gradle 9.9.4,
  OkHttp 5.5.1, Compose BOM 2026.12.00, coroutines 1.11.0, JUnit 4.13.2).
- Build runs only in GitHub Actions (D-001).

### 2026-12-19 — Checkpoint C complete (segmented parallel engine)
- C1: `HttpTransport`/`OkHttpTransport`/`TransportResponse`/`ContentRangeParser`;
  `SingleStreamDownloader` refactored onto the interface — redirects now live
  only in `OkHttpTransport` (the Cronet swap point for checkpoint G).
- C2: `Segment` + `SegmentPlanner` with exclusive internal ranges (HTTP
  inclusive only at the transport boundary); planner property tests include
  200 randomized triples and >4 GiB offsets.
- C3: `SegmentedDownloader` — probe-window mode selection (reuse §06 /
  partial write + validators / fresh-single fallback), 4×4 segment workers
  from a concurrent queue, If-Range + per-response bounds/total validation
  (version mismatch aborts → fresh single, never mixes versions), requeue of
  only the uncommitted remainder with budget 3 + Retry-After (cap 30 s),
  positional writes into one shared `.part`, AtomicLong + 200 ms progress,
  coverage → sequential SHA-256 re-read → fsync → publish; workers ≤ 1 →
  plain single stream; cancellation preserves `.part` (§11).
- C4: `RangeDispatcher` fault-injection test double; 20 new tests (60 total);
  `SegmentedBenchmarkTest` (4 MiB throttled serial vs parallel) writes
  `engine/build/benchmark-results.txt`, folded into `docs/CI_REPORT.md` by
  `collect_report.py` (§12 benchmark channel opened).
- Status: **CI GREEN** run `50542122840` (commit `a3e0473`) — tests **60/60**, lint pass, APK 13,777,255 B,
  SHA-256 `066505c1f83425292d7347fa48a9cdaadd0524bea62d4ea090712cc1be1d7c78`.
- Benchmark (throttled 256KiB/100ms, 4 MiB): serial 1525 ms → parallel 370 ms = **4.12× speedup**
  (first measured useful-win datapoint, §12/§14; CI-published via collect_report.py).

### 2026-12-19 — Checkpoint D (persistent engine) — CI iteration log
- D1–D4 implemented (see ARCHITECTURE §24): engine persistence core +
  durable resume + PersistentDownloadManager; app Room/WorkManager/
  DataStore/foreground-service layer.
- CI defects fixed on the way: #14 withLock Unit returns; #15 suspend
  callback types + substringAfter(null); #16 missing KSP plugin alias in
  app; restart-test observation bug; crash-test writer-race (join scope).
- Tests: 97 total. Failure triage 4 → 3 → 2 → 1 → 0 across runs
  50547987566 → 50549587523 → 50550869262 → 50555398548 → 50562684837.
- Root causes found (all real defects, not flakes):
  1. restart test observed the stale run-1 record (needed generation>1);
  2. crash test raced two writers on one .part (join the scope job);
  3. truncation requeued only the remainder → unreported prefix = hole in
     reported coverage (requeue the whole segment now);
  4. full-coverage resume with .part already renamed away failed instead
     of accepting the published destination (kill-after-publish window);
  5. **`Retry-After: 0` made OkHttp transparently re-issue the injected
     503 before FLUX's RetryPolicy ever saw it** — the transient-retry
     test now serves `Retry-After: 1`, the probe HardFail message carries
     `retry-after=` (spec §11 honor), and transient identity-probe errors
     keep the .part instead of discarding durable state.
- **Status: CHECKPOINT D GREEN — run `50562684837` / `cbc6156`,
  97/97 tests, lint pass, APK 15,171,217 B, SHA-256
  `7d49860160b6a6db7d9269d6ab646402df41a182a276ac5ec7be1cb70c546bf0`**.

### 2026-12-19 — Checkpoint E (adaptive engine) — GREEN
- E1–E3 implemented (ARCHITECTURE §25): AdaptiveController, dynamic
  segment-boundary-rebalanced pool, AUTO mode wiring + settings UI.
- CI defects fixed on the way: E1 clamp-vs-require (#17b); material-icons
  not on classpath → TextButton (#18); **workers exiting after a bounded
  requeue could drain the pool to zero → worker keeps looping** (real D-era
  bug exposed by the backpressure test).
- **Status: CHECKPOINT E GREEN — run `50567015636` / `e893e93`,
  116/116 tests, lint ✓, APK 15,203,985 B, SHA-256
  `2cfa30224be532519e889c94fc6edb78e8383506124018eaf72850bba5e59210`.**
- §09 partial (honest): CPU/memory/thermal + per-worker idle telemetry
  not instrumented; adaptive-vs-fixed throughput claims deferred to the
  controlled benchmark suite (no numbers fabricated).

### 2026-12-19 — Checkpoint F (optimized engine) — iteration
- Fixed a flaky test (not an engine bug): `onSegmentDone` test mutated a
  raw `mutableListOf` from 4 worker threads — lost `ArrayList.add` reads
  as phantom coverage holes; list is now synchronized (both flake
  variants explained).
- F1 buffer pool + benchmark, F2 >4 GiB test, F3–F5 audits implemented.
- CI defect: #19 Kotlin `ArrayDeque` has `removeFirstOrNull`, not
  `pollFirst`.
- **Measured §10 buffer table (run 50583916040, median of 5 × 64 MiB,
  chunk copy + SHA-256):** 16 KB 1823.3 · 32 KB 1814.8 · **64 KB
  1812.8** · 128 KB 1810.3 · 256 KB 1811.7 · 512 KB 1807.7 MiB/s —
  spread < 1% (SHA-bound); chosen 64 KiB = 99.4% of the measured best
  → configuration kept, now backed by numbers (§10). Also re-measured
  segmented speedup: 4.73× (serial 1517 ms → parallel 321 ms).
- **Status: CHECKPOINT F GREEN — run `50583916040` / `14970bc`,
  123/123 tests, lint ✓, APK 15,203,985 B, SHA-256
  `1c44d2bcdd36f04a5ecfd2af7046ba93c09ad497b7c5de9ce6c23e73654a167e`.**

## Checkpoint G — Dual Transport (§07/§16)

- G0 §03 probes: cronet-embedded NOT on Maven Central (404);
  play-services-cronet 18.1.1, cronet-api 500.1.0, cronet-bundled
  500.1.0 (all Google Maven); fragment latest 1.9.2.
- G1 `CronetTransport` (app) + `CronetBodyStream` (engine) + idle-only
  transport swap + OKHTTP/CRONET/AUTO setting + OkHttp fallback.
- CI defects fixed: #20 Boolean idle flag; #21 Cronet `addHeader` (not
  `setRequestHeaders`); #22 cascade; #23 sealed class not allowed in
  inner class; #24 `onChunk` queued-vs-room conflation (duplicate
  offers); #25 sticky EOF; #26 brace lost in Result move; #27 Cronet
  tree surfaced androidx.fragment <1.3.0 → pin 1.8.5. Also: collector
  now extracts lint `Error:` lines (was kotlinc `e:` only).
- §16 measured: **APK 16,120,295 B = +916,310 B (+895 KB)** vs F — the
  play-services provider path; embedded `cronet-bundled` (+~10 MB class)
  evaluated and excluded pending measurable benefit.
- **Status: CHECKPOINT G GREEN — run `50591340065` / `5e7a5e6`,
  139/139 tests, lint ✓, APK 16,120,295 B, SHA-256
  `48c9f8ac72c801dc348353b48c9cb994e1f0bbc3b7bd105aa4a9b18c0906a44d`.**
  UNVERIFIED (§25, device required): Cronet on-device equivalence run,
  HTTP/3 (QUIC) real-world performance, Cronet vs OkHttp throughput
  benchmarks, provider availability without Play services (fallback
  path exercised only by code review in CI).

## Checkpoint H — Intelligent Engine (§12 FLUX LEARN)

- H1 `LearningCore` (engine, pure JVM): hostname-only profile keys
  (signed URLs structurally rejected), §12 guardrail filtering
  (failed/cancelled/throttled/too-small/too-short/bad-ranges),
  hard minimum-sample gate, confidence + 30 d expiry with 10 d decay,
  regression rollback to last-good with confidence cool-down,
  per-host transport auto-selection (+15 % threshold) and aggregate
  AUTO-mode `preferredTransport()`.
- H2 Room `perf_profiles` (v1→v2 additive migration), one-shot
  completion hook from measured values only (unknown metrics passed as
  0/false → never learned), `setLearningPrior` → AUTO gap planning,
  AUTO transport consult in FluxApp.
- CI defect: #28 confidence0.667 with 2 samples passed the0.5 threshold
  → hard `observations ≥ minObservations` gate added to all three
  recommendation paths.
- Honest limits (§25): server throttling and init latency are not
  observable from the UI — those fields never influence learning until
  an engine-side hook exists; range-size guidance only when measurable.
- **Status: CHECKPOINT H GREEN — run `50594256266` / `db6b08c`,
  155/155 tests, lint ✓, APK 16,153,063 B, SHA-256
  `aea36c8d9d2853a82ad2feaffb7a6279be6a20d99abd7d0f52f073dca9fdae6e`.**
  UNVERIFIED (§25): on-device learned-vs-unlearned throughput gains,
  real transport-switch decisions (need device traffic on both
  transports).

## Checkpoint I — Competitive Delivery (§22/§24/§25) — final

- §24 independent audit executed (9 perspectives, findings K10–K15 in
  KNOWN_ISSUES): one defect found & fixed (K14 LearningCore
  thread-safety → `@Synchronized`); no release-blocking defect open.
- §22: CI now assembles **both** `assembleDebug` and
  `assembleBenchmark` (non-debuggable, minified) and uploads
  `flux-benchmark-apk` + `flux-debug-apk`; report carries size+SHA-256
  for both.
- §25 final deliverables: repo ✓, Gradle wrapper ✓, GitHub Actions ✓,
  debug APK ✓, benchmark APK ✓ (this run), checksums ✓ (CI_REPORT),
  package/version (`com.fluxengine.app`, versionCode 1,
  versionName 0.1.0-a1, minSdk 26 / targetSdk 36) ✓, sizes ✓,
  install/update instructions (BUILD_INSTRUCTIONS) ✓, UNVERIFIED tests
  with reproducible instructions (BENCHMARKS) ✓.
- Device-only items remain labelled UNVERIFIED: physical-device
  verification, competitor benchmarks, long-duration runs, HTTP/3,
  migration runtime validation (K10).
- **Status: CHECKPOINT I GREEN — run `50595392085` / `c33ff8c`,
  155/155 tests, lint ✓,**
  **debug APK 16,153,063 B SHA-256
  `9321a0b388b14b3aa6920cbfeb250e94c508138b2949ab22fb8d067f95ef67aa`,**
  **benchmark APK (R8, non-debuggable, unsigned — keystore is user-held,
  K6) 2,564,780 B SHA-256
  `ad63f4192594522455b6a1ea4bdb6064e8d9f5d89321b0067d9553b59fd9f2a9`.**

### FINAL DELIVERY SUMMARY (§25)
Checkpoints A–I all GREEN on GitHub Actions (155 unit tests, lint,
debug + benchmark APKs, artifacts uploaded, checksums published in
`docs/CI_REPORT.md`). Labels: engine = UNIT TESTED/COMPILED;
device behaviour, HTTP/3, learning gains, competitor and long-duration
benchmarks = UNVERIFIED (reproducible instructions in
`docs/BENCHMARKS.md`); release signing = BLOCKED on user keystore (K6).
