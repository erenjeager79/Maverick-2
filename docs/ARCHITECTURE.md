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

---

# Checkpoint C: transport layering + segmented scheduler (complete)

### C1 — HttpTransport abstraction

```kotlin
interface HttpTransport {
    fun execute(url, headers, rangeInclusive: LongRange? = null, job: Job? = null): TransportResponse
}
class TransportResponse : Closeable  // code/message/headers/body/finalUrl/redirects
```

- `OkHttpTransport` owns ALL redirect logic (moved from SingleStreamDownloader):
  limit 10, http(s) scheme check, cross-origin credential strip, plus
  `Accept-Encoding: identity`, optional `Range:` header, and the
  `Job`-completion → `Call.cancel()` hook (§17).
- `SingleStreamDownloader` refactored onto the interface — the redirect
  implementation exists exactly once and Cronet (G) swaps in behind the same
  seam without touching scheduler/storage/recovery (§07).
- `ContentRangeParser` translates `bytes a-b/c` (inclusive) into internal
  exclusive ranges; out-of-bounds claims rejected.

### C2 — SegmentPlanner

- Internal representation `[start, endExclusive)` (exclusive end avoids the
  +1/−1 class of bugs); HTTP inclusive syntax only at the transport boundary.
- `plan(start, end, maxSegments)`: contiguous, disjoint, non-empty, exact
  coverage, ≤ maxSegments, never more segments than bytes (single-byte OK).
- Property tests: even/uneven division, single-byte, non-zero start,
  >4 GiB offsets (Long), 200 randomized (start, length, count) triples.

### C3 — SegmentedDownloader (FLUX SCHEDULER)

1. **Probe** `Range: bytes=0-(1MiB-1)`:
   - `200` → server ignores ranges → stream this response as single (§06,
     zero wasted bytes/requests);
   - `206` covering the whole file → same reuse (small files);
   - `206` partial → write the window sequentially, learn `total` + validators
     (`ETag`/`Last-Modified`), `onHeaders` fired;
   - `416` / invalid Content-Range / short body → safe fallback: fresh
     single-stream GET.
2. **Workers** (default 4 × 4 segments): pull bounded ranges from a
   `ConcurrentLinkedQueue`; each response must echo exact bounds + total
   (`Content-Range`) and honors `If-Range`; positional
   `FileChannel.write(bb, position)` into ONE shared `.part`
   (`RandomAccessFile`); `AtomicLong` bytes + 200 ms progress emitter.
3. **Version safety**: any 200-instead-of-206 / 416 / bounds mismatch →
   `abortReason` → all workers stop → fresh single stream. Bytes of two
   resource versions are never combined (§08).
4. **Failure**: IOException/429/503 → requeue only the *uncommitted
   remainder* with `retries+1` (budget 3), `Retry-After` honored (cap 30 s);
   exhausted budget aborts with a structured message (§11 budgets expand in D).
5. **Completion**: `bytesDone == total` coverage → sequential re-read
   SHA-256 (§01) → `fsync` → publish rename (§10). Cancellation throws before
   the coverage check so `.part` survives for resume (§11).
6. `workers <= 1` → plain single stream (no probe overhead).

### C4 — Tests & benchmark (60 total)

- `SegmentPlannerTest` (10) — planner properties above.
- `SegmentedDownloaderTest` (9) via `RangeDispatcher` fault-injection double:
  byte-exact 4 MiB parallel + monotonic progress; Range-ignored → 1-request
  reuse; If-Range version switch → final bytes are ONLY the new version;
  one-shot truncation → requeue → complete; 416 probe → fallback (2 requests);
  expected-SHA mismatch → no publish; cancellation → no publish; uneven tail;
  single-worker → exactly 1 plain GET.
- `SegmentedBenchmarkTest` (1) — 4 MiB throttled (256 KiB/100 ms) serial vs
  4-worker: writes `engine/build/benchmark-results.txt`; `collect_report.py`
  folds it into `docs/CI_REPORT.md` (§12 benchmark channel).

### Decisions (C)

- Probe window = 1 MiB; 4 segments/worker; segment retry budget = 3.
- Every post-abort fallback issues a FRESH single request (probe bytes may be
  stale/foreign — never reused across an abort).
- `If-Range` = ETag, else Last-Modified; absent validators → rely on
  bounds/total + 200-detection only.
- Benchmark baseline uses `workers=1` (delegates to single stream) so the
  comparison has no probe overhead asymmetry.

---

# Checkpoint D: persistent engine (Room + queue + recovery + background)

### D1 — persistence core (engine, JVM-tested)

- `DownloadStore` interface + `DownloadRecord` (identity, generation,
  validators, exact ranges, retry info, state) + `SegmentRecord`
  (`[start,endExclusive)` + committed) — the §11 recovery contract.
  Reference impl `InMemoryDownloadStore`; Android impl `RoomDownloadStore`.
- `RetryPolicy`: bounded (5), exponential + full jitter, Retry-After
  override (clamp 1 h), `nextRetryAtMs` — §11 no storms.
- `RecoveryPlanner`: DOWNLOADING/PAUSING/VERIFYING/PUBLISHING/QUEUED/
  RETRY_WAIT/WAITING_* → RESUME (or MARK_INTERRUPTED when auto-resume
  off); COMPLETED/FAILED/CANCELLED/**PAUSED** (explicit intent) → LEAVE.
- `SegmentPlanner.remaining(done, start, end)`: complement of durable
  ranges (union, clip, gaps) — resume fetches ONLY the gaps.

### D2 — durable resume (SegmentedDownloader)

- `ResumeState(total, etag, lastModified, doneSegments)`; `canResume()`
  requires validators — identity must be establishable (§11).
- Resume flow: gaps empty → verify+publish **with zero network**;
  otherwise `bytes=0-0` + `If-Range` identity probe → mismatch/200/416
  discards `.part` and restarts fresh single (never mix versions);
  workers fetch gaps only; `onSegmentDone` fires **after
  `FileChannel.force`** (persisted ranges are durable, never optimistic).
- Coverage is checked against **on-disk `.part` length**, then sequential
  SHA-256 re-read → fsync → rename (§01/§10).

### D3 — FLUX CONTROLLER (PersistentDownloadManager)

- enqueue / pause / resume / cancel / retry / restart / observeAll /
  recoverAll / resumeAll / parkActiveForNetwork / resumeWaitingFor (§05).
- One active job per id (`ConcurrentHashMap.compute` guard), generation
  bump per run + `updateRecordIfCurrent` stale-write rejection, single
  record read-modify-write mutex (no lost updates).
- Cancellation taxonomy: PAUSE keeps `.part`+ranges; CANCEL stops writers
  **first**, then deletes; scope death leaves in-flight state for
  `recoverAll` (§11 process death); park → WAITING_FOR_NETWORK (§11).
- Failures → `RetryPolicy` (RETRY_WAIT → bounded wakeup → re-run);
  permanent codes (404/410/403…) go straight to FAILED.
- Storage precheck hook → WAITING_FOR_STORAGE, re-checked every attempt.

### D4 — Android app layer

- Room: `downloads`/`segments` tables (FK cascade), DAOs with
  `@Transaction` replace, `FluxDatabase`, `RoomDownloadStore`
  (org.json header codec; entity↔model mapping).
- `FluxApp`: notification channel, manager wiring (workers=4, StatFs
  64 MB floor, foreground-service hook), startup recovery honoring the
  DataStore auto-resume flag, `ConnectivityManager` callback
  (onLost → park, onAvailable → resumeWaitingFor).
- `TransferService` (foreground `dataSync`, START_NOT_STICKY, always
  startForeground-first): live progress notification + PAUSE/RESUME/
  CANCEL ALL actions → `TransferActionReceiver`.
- `BootReceiver` → `RecoveryWorker` (WorkManager unique KEEP) — device
  restart recovery (§11) without assuming sticky services (§14).
- `SettingsRepository` (DataStore): auto-resume + workers mode
  AUTO/1/2/4/8/16 (§09, consumed in E).
- `DownloadViewModel` now observes the persisted record stream (store =
  single source of truth); Pause/Resume on the card; honest transient
  speed (delta-based, never persisted).
- Manifest: FOREGROUND_SERVICE(_DATA_SYNC), POST_NOTIFICATIONS (runtime
  request on 33+), RECEIVE_BOOT_COMPLETED, ACCESS_NETWORK_STATE,
  service typed `dataSync`, receivers.

### Decisions (D)

- KSP 2.3.16 (KSP2 — Kotlin-version-independent, verified google/ksp
  releases), Room 2.8.5, WorkManager 2.10.1, DataStore 1.3.0 (probe
  output published in CI_REPORT §03).
- No Hilt — manual wiring in `FluxApp` (spec does not mandate DI
  framework; fewer moving parts).
- Resume without validators → full fresh restart (§11 restart safely
  when identity cannot be established).
- Expired-URL replacement is MANUAL in D (user pastes a fresh URL;
  automated refresh tracked as a known issue).

---

# Checkpoint E: adaptive engine (§09)

### E1 — AdaptiveController (pure, JVM-tested)

- Inputs: per-window `WindowStats` (useful bytes, elapsed, remaining,
  active workers, throttle events, storage-busy ms). Output: `Hold` or
  `SetWorkers(n, reason)`.
- Conservative initialization (default 2), EMA smoothing, **trial-based
  hysteresis**: +1 worker at a time must prove ≥ +12% useful throughput
  within 3 windows or it reverts (−5% reverts immediately).
- Automatic backoff: server throttle (429/503/Retry-After) and storage
  bottleneck (writes > 40% of the window) reduce the target immediately.
- Cooldowns between changes; small downloads (< 8 MiB remaining) never
  experiment; the slow tail (< 512 KiB) converges to the minimum count.
- Bounds always enforced: 1..16 (§09 modes).

### E2 — dynamic pool inside SegmentedDownloader

- Segment-boundary safe rebalancing: workers gate themselves with
  `slot < target` **before claiming** the next segment — an in-flight
  segment is never lost; the monitor relaunches freed slots on growth.
- The monitor samples windows (default 1 s, injectable for tests), feeds
  the controller and applies `SetWorkers` (grow immediately; shrink by
  the gate). Throttle events and storage-write time are measured in the
  worker loop.
- Fixed mode (no controller) keeps the exact pre-E code path: no
  monitor, no gating, same planning granularity.
- Adaptive planning uses `maxWorkers * SEGMENTS_PER_WORKER` ranges so
  mid-run growth always has work to claim (resume: per gap).

### E3 — app wiring (§09/§15)

- `FluxApp` collects the DataStore `workers_mode` and calls
  `configureWorkers`: `AUTO` → AdaptiveController, `N` → fixed N
  (clamped 1..16). Changes apply from the next run of each transfer.
- Screen 1 shows the live worker target (`workers N`, refreshed twice a
  second while active). Screen 2 (settings gear): workers-mode chips
  (AUTO/1/2/4/8/16) + resume-on-start switch — both backed by DataStore.
  Remaining Screen 2 items (destination, limits, Wi-Fi-only, learning)
  arrive with their checkpoints (F/H) — honest partial UI.

### Decisions (E)

- Trials (+1 with proof) instead of greedy scaling: §09 requires
  increases only when useful throughput *improves*.
- Backoff decisions bypass trials and cooldowns (backpressure must act
  immediately); trials are dropped when a throttle window arrives.
- Worker idle time / per-worker throughput / CPU / memory / thermal are
  NOT yet instrumented (§09 partial — JVM tests have no thermal/CPU
  signals; Android-side sensors deferred, labeled UNVERIFIED until a
  device benchmark exists).
- Adaptive-vs-fixed benchmark numbers: deferred to the controlled
  benchmark suite (F/I, §20) — CI runners are too noisy to publish
  throughput claims from.

---

# Checkpoint F: optimized engine (§10)

### F1 — bounded reusable buffers

- `BufferPool` (engine): fixed size, lazy allocation up to a hard
  capacity, borrow/giveBack with loud failure on exhaustion — sized
  maxWorkers(16) + probe + hash headroom (18 × 64 KiB ≈ 1.1 MiB worst
  case, far less allocated in practice).
- Wired with try/finally at every use: worker loops (one buffer per
  worker lifetime), probe writer, SHA-256 re-read, single-stream
  fallback — released on success, failure and cancellation (§10).
- Buffer benchmark (§10): `BufferBenchmarkTest` measures 16/32/64/128/
  256/512 KiB over the real hot path (chunk copy + SHA-256), median of
  5 × 64 MiB samples, publishes the table to the CI report
  (`Buffer benchmark (§10)` section) and asserts the chosen default
  stays within 60% of the measured best (robust to runner noise).
  Configuration remains 64 KiB unless the measured table says otherwise.
- `BufferPoolTest`: reuse, hard capacity, foreign-buffer rejection,
  full-download release on success AND failure paths.

### F2 — storage & large files

- `file larger than 4 GiB resumes and publishes from durable ranges`:
  sparse 4 GiB + 123 B `.part`, full durable coverage → zero-network
  verify → SHA-256 → rename. Proves Long offsets end-to-end without
  writing 4 GiB in CI. Timeout 180 s.
- Existing (D): StatFs 64 MB floor, `.part`+rename (no full-file
  duplication), positional `FileChannel` writes, safe temp cleanup on
  cancel (`cleanupPartial`), filename conflict resolution
  (`DestinationResolver` base (1).ext).
- NOT implemented yet (honest): MediaStore Downloads export, SAF custom
  folders, interrupted-export resume of a partially copied export,
  permission-loss handling — all require a device/emulator; labeled
  UNVERIFIED until checkpoint I device work.

### F3–F5 — startup / database / UI overhead (audit)

- Startup: `FluxApp.onCreate` is allocation-light — Room builds lazily
  (first actual query runs on IO inside `recoverAll`), settings/DataStore
  open async, network callback registration is cheap. No work on the
  main thread beyond object construction.
- Database: tables are tiny (downloads ≤ hundreds of rows, segments ≤ 64
  per download); queries are PK lookups or `ORDER BY id` — Room's
  default PK index covers them. Adding a `downloadId` index would cost a
  schema version bump for a sub-microsecond scan: **skipped with
  measurement-based reasoning**, revisited only if row counts grow.
- UI: one immutable `DownloadUiState` per snapshot, progress throttled
  to ≤5 Hz by the engine (200 ms), single active card — recomposition
  cost is negligible. No continuous clipboard monitoring (§15).

---

## Checkpoint G — Dual Transport (Cronet) — §16

### Design
- `HttpTransport` (C) stays the seam: `CronetTransport` (app module) is a
  second implementation; the scheduler, storage and recovery layers are
  untouched (§07 "design for later Cronet without rewriting").
- **Manual redirects on both transports**: Cronet's `onRedirectReceived`
  cancels the request and hands Location to the same loop as
  OkHttpTransport — identical redirect limit (10), scheme checks and
  cross-origin sensitive-header stripping (§16 equivalence).
- **Streaming + backpressure**: `CronetBodyStream` (engine, JVM-testable)
  bridges async callbacks to the blocking InputStream contract; one async
  read in flight, next issued only when the queue reports room — never
  whole files in memory (§07).
- **Timeouts**: Cronet has no per-request timeout API → headers latch
  (30 s) + body stall deadline (30 s), matching the OkHttp client.
- **Cancellation**: job completion cancels the in-flight UrlRequest;
  blocked reads fail immediately.
- **No mid-response switching**: FluxApp swaps transports only while
  `activeCount == 0`; a swap requested during activity is parked in
  `pendingTransport` and applied when the last transfer finishes (§16).
  Identity is revalidated per download by the existing probe (freshFlow)
  and resume identity check (§16 "revalidate between requests").
- **Fallback**: `buildTransport` returns OkHttp whenever Cronet engine
  creation or provider install fails — OkHttp remains a functional
  fallback (§16).

### Dependencies (§03 probed via CI, runs 50585433013/50586301374)
- `com.google.android.gms:play-services-cronet:18.1.1` (provider, ~30 KB)
  + `org.chromium.net:cronet-api:500.1.0` (API classes).
- **Evaluated and excluded**: `org.chromium.net:cronet-bundled:500.1.0`
  (embedded, +~10 MB native) — §16: permanent inclusion requires
  measurable benefit; benefit needs a device benchmark → UNVERIFIED (§25).

### Testing (§16 "same correctness tests against both transports")
- `CronetBodyStreamTest` (8): ordering, EOF, partial reads, backpressure
  gate + rearm, error propagation, close wake-up, stall timeout,
  multithreaded producer/consumer — runs in `:engine:test` every CI run.
- `HttpTransportContractTest` (8): range/206, redirect chain + limit,
  error surfacing, identity encoding, cross-origin header stripping,
  same-origin header retention — concrete run on OkHttpTransport; the
  identical cases are the Cronet on-device contract (device run
  UNVERIFIED in CI — no emulator on GitHub runners, §25).
- CronetTransport itself cannot load its native library on JVM — its
  policy core is the shared contract + the stream bridge tests above.

---

## Checkpoint H — Intelligent Engine (§12 FLUX LEARN)

### Design
- `LearningCore` (engine, pure JVM — no ML framework, no cloud): profiles
  keyed by **hostname + size/network category + transport** — `ProfileKey`
  rejects any hostname containing `/ ? &`, so signed URLs can never be
  stored (§12, tested).
- Remembered fields per §12: throughput EMA (+ per-worker EMAs), init
  latency (only when measured), failure rate, range reliability,
  observation/ignored counts, recommended workers/range, last-good
  rollback targets, regression streak, first/last timestamps, confidence
  and expiry (30 d, 10 d decay window).
- Guardrails (each a unit test): failed/cancelled/corrupt, throttled,
  <256 KiB, <1 s and unreliable-range samples are never learned;
  recommendations need ≥3 observations and confidence ≥0.5; regression =
  2 consecutive samples <70 % of EMA → rollback to last-good + confidence
  reset (conservative re-exploration); expiry sweep drops stale profiles.
- **Starting guidance**: `SegmentedDownloader.setLearningPrior()` feeds
  the learned worker count into gap planning for AUTO-mode transfers —
  the adaptive scheduler keeps governing live slots (guidance, not
  override).
- **Automatic transport selection (§H)**: `recommendTransport(host,…)`
  switches only when both transports have confident samples and one is
  ≥15 % faster; AUTO mode uses the aggregate `preferredTransport()`
  (null → default behaviour: Cronet-if-available, OkHttp fallback).
- Persistence: Room `perf_profiles` (v1→v2 additive migration),
  `LearningRepository` loads at startup and saves after each recorded
  completion.
- Honest limits (§25): UI cannot observe server throttling or init
  latency — those sample fields are passed as false/0 and therefore never
  learned from; range-size guidance is learned only when measurable.
