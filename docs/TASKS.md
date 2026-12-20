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

## Checkpoint B — correct HTTP engine ✅ DONE 2026-12-19
- [x] B1 Content-Disposition filename + conflict resolution (§06)
- [x] B2 Range capability probe: validate real 206/Content-Range (§06/§08)
- [x] B3 ETag/Last-Modified validators captured (§06)
- [x] B4 HTML/error page detection — never treat webpage as file (§06)
- [x] B5 Redirect policy: safe limits, strip Authorization cross-origin (§06)
- [x] B6 Timing instrumentation: monotonic TTFB/resolve/transfer (§13)
- [x] B7 Expired-URL / authorized-header handling (§06)
- [x] B8 Checkpoint B tests (40/40) + green CI + docs update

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

---

# Checkpoint C — Parallel engine (engine core)

- [x] C1 `HttpTransport` interface + `OkHttpTransport` (redirects, identity,
      Range header, Job cancellation hook) — `SingleStreamDownloader`
      refactored onto it; redirect logic exists exactly once.
- [x] C2 `SegmentPlanner` — internal `[start,endExclusive)`, HTTP inclusive
      translation at the transport boundary; property tests for coverage /
      no-overlap / 64-bit (>4 GiB) / randomized allocation.
- [x] C3 `SegmentedDownloader` — 1 MiB probe (200/whole-206 reuse, partial
      window write, 416/invalid fallback), worker pool over dynamic bounded
      segments from a concurrent queue, `If-Range` + bounds/total validation
      (never mix versions), uncommitted-remainder requeue with bounded retries
      + Retry-After, positional writes into shared `.part`, AtomicLong progress
      with 200 ms emitter, coverage → re-read SHA-256 → rename; structured
      cancellation via transport job hook.
- [x] C4 Tests: `RangeDispatcher` fault-injection helper (honor/ignore ranges,
      etag change, truncation, 416, throttle) + fixed-worker benchmark writing
      `engine/build/benchmark-results.txt` (collect_report.py includes it).
- [x] C5 CI green (60 tests) + benchmark results present in CI_REPORT. — DONE: run `50542122840`,
  60/60, benchmark serial 1525 ms / parallel 370 ms / 4.12×.

---

# Checkpoint D — Persistent engine

- [x] D1 `DownloadStore` + `InMemoryDownloadStore` + `RetryPolicy` +
      `RecoveryPlanner` + `SegmentPlanner.remaining` with property tests.
- [x] D2 SegmentedDownloader resume: identity probe, gap-only workers,
      force-before-report checkpoints, publish-without-network, safe
      restart on lost identity; ResumeTest (7).
- [x] D3 `PersistentDownloadManager`: §05 ops, generations, duplicate-run
      guard, pause/cancel/park taxonomy, retry scheduling, storage check;
      manager tests incl. crash→recover across instances.
- [x] D4 Room (`RoomDownloadStore`), FluxApp wiring, TransferService +
      notification actions, BootReceiver/RecoveryWorker, DataStore
      settings, ViewModel on the record stream, manifest/permissions,
      network park/restore.
- [x] D5 CI green — run `50562684837` (`cbc6156`): 97/97, lint ✓,
      APK 15,171,217 B, SHA-256
      `7d49860160b6a6db7d9269d6ab646402df41a182a276ac5ec7be1cb70c546bf0`.

---

# Checkpoint E — Adaptive engine

- [x] E1 `AdaptiveController`: rolling windows, EMA, trial hysteresis,
      throttle/storage backoff, cooldowns, small-download guard,
      slow-tail convergence + 14 deterministic tests.
- [x] E2 dynamic pool: segment-boundary gating, window monitor, live
      target, throttle/storage measurement; fixed path unchanged; 5 tests
      (throttled completion, backpressure reduction, fixed-mode no-op,
      mode switching, adaptive resume).
- [x] E3 app wiring: DataStore workers_mode → configureWorkers (AUTO/N),
      Screen 1 live worker count, Screen 2 settings panel (workers mode +
      resume-on-start).
- [x] E4 CI green (116 tests) + docs.

---

# Checkpoint F — Optimized engine

- [x] F1 `BufferPool` (bounded, reusable, try/finally release at all 4
      sites) + `BufferPoolTest` (5) + `BufferBenchmarkTest` (§10
      16–512 KiB table → CI report, default-within-60%-of-best guard).
- [x] F2 >4 GiB sparse resume/publish test (Long offsets end-to-end);
      storage-feature audit (MediaStore/SAF honestly deferred, UNVERIFIED
      until device work).
- [x] F3–F5 startup/DB/UI overhead audits (findings in ARCHITECTURE §26).
- [x] F6 CI green — run `50583916040` (`14970bc`): 123/123, lint ✓,
      APK 15,203,985 B, SHA-256
      `1c44d2bcdd36f04a5ecfd2af7046ba93c09ad497b7c5de9ce6c23e73654a167e`;
      buffer table published in CI_REPORT (§10).

## Checkpoint G — Dual Transport (§16)

- [x] G0 §03 research: CI probes for cronet-embedded (Maven Central → 404),
      play-services-cronet (18.1.1), cronet-api (500.1.0), cronet-bundled
      (500.1.0) on Google Maven.
- [x] G1 `CronetTransport` (app) + `CronetBodyStream` (engine) + Segmented
      `useTransport` swap hook + FluxApp factory with idle-only swaps and
      OkHttp fallback + Settings/Screen-2 transport chips
      (OKHTTP/CRONET/AUTO).
- [x] G2 equivalence tests: `CronetBodyStreamTest` (8) +
      `HttpTransportContractTest` (8, OkHttp concrete run).
- [x] G3 CI green — run `50591340065` (`5e7a5e6`): 139/139, lint ✓,
      APK 16,120,295 B (+916,310 B vs F — measured Cronet provider
      cost), SHA-256
      `48c9f8ac72c801dc348353b48c9cb994e1f0bbc3b7bd105aa4a9b18c0906a44d`;
      HTTP/3 + on-device equivalence + benchmarks labelled UNVERIFIED
      (§25 device required).

## Checkpoint H — Intelligent Engine (§12)

- [x] H1 `LearningCore` (filtering, confidence, expiry, regression +
      rollback, transport selection, no-URL keys) + `LearningTest` (16).
- [x] H2 Room `perf_profiles` (v1→v2 migration) + `LearningRepository` +
      completion hook (once per transfer, measured values only) +
      `setLearningPrior` gap-planning guidance + AUTO transport consult.
- [x] H3 CI green — run `50594256266` (`db6b08c`): 155/155, lint ✓,
      APK 16,153,063 B, SHA-256
      `aea36c8d9d2853a82ad2feaffb7a6279be6a20d99abd7d0f52f073dca9fdae6e`;
      on-device learning gains labelled UNVERIFIED (§25).
