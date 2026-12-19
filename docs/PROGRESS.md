# PROGRESS — checkpoint log (spec §23/§26)

## 2026-12-19 — Phase 0 + Checkpoint A coding complete
- CHECKPOINT: Phase 0 (env, memory, version verification) → Checkpoint A (code)
- MICRO-TASK: A0–A7
- OBJECTIVE: minimal project compiling toward first APK (§21 A)
- IMPLEMENTED: wrapper+catalog; :engine (UrlValidator, SingleStreamDownloader,
  FluxState, DownloadSpec); :app (manifest, palette theme, ViewModel, Screen 1);
  10 MockWebServer tests; CI workflow (test/lint/assemble/report/artifact);
  docs set (REQUIREMENTS/TASKS/DECISIONS/…)
- RISKS: AGP 9.5.3 + Gradle 9.9.4 untested pairing (first CI run will prove);
  MockWebServer 5.x API drift (`setChunkedBody`, `throttleBody` signatures);
  Compose compiler version coupling to Kotlin 2.5.0.
- TESTS EXECUTED: none yet locally (impossible — see D-001); pending CI run.
- DEFECTS FOUND: 3 self-caught pre-CI (tee masking exit codes; missing step ids;
  stale collectAsState helper) — corrected before first push.
- CORRECTIONS: see git history.
- BUILD STATUS: UNVERIFIED (first CI run pending)
- APK STATUS: NOT STARTED
- NEXT TASK: A8 — push, watch CI, surgically fix until green.
