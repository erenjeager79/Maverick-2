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
