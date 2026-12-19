# AGENTS.md — FLUX ENGINE / Maverick-2

## What this repository is
A personal Android download manager APK ("FLUX ENGINE") built to
`FLUX_ENGINE_V5.0_FULL_SPECIFICATION-2.txt` (both parts = one spec).
Primary metric: verified useful file bytes / total elapsed time.

## Session start protocol (§23) — EVERY new AI session must:
1. Read this file, `docs/PROGRESS.md`, `docs/DECISIONS.md`, `docs/KNOWN_ISSUES.md`.
2. Inspect actual repository state: `git status`, `git log --oneline -5`, current branch.
3. Identify the last successful checkpoint (see PROGRESS.md).
   **CURRENT: Checkpoint A COMPLETE (2026-12-19). Next: Checkpoint B (FLUX
   RESOLVE) — start at task B1 in docs/TASKS.md.**
4. Continue from the next incomplete micro-task in `docs/TASKS.md`.
5. NEVER regenerate working components because conversation context was lost.
6. NEVER overwrite unrelated user changes.

## Hard rules (from spec)
- §17/§18: micro-task cycle; predict mistakes; smallest complete change; compile+test
  after every task; surgical debugging; after 3 similar failed attempts STOP and
  re-verify against docs.
- §25: NEVER fabricate results. Status labels: NOT STARTED / IN PROGRESS /
  IMPLEMENTED / COMPILED / UNIT TESTED / INTEGRATION TESTED / DEVICE VERIFIED /
  BENCHMARKED / BLOCKED / KNOWN LIMITATION / UNVERIFIED.
- §03: verify real APIs and versions; never invent versions or APIs.
- Priority: 1 integrity, 2 throughput, 3 pause/resume/recovery, 4 init speed,
  5 background reliability, 6 efficiency, 7 auto-opt, 8 minimal UI, 9 small APK.
- Scope: ONLY :app and :engine. No browser/sniffer/HLS/torrent/player/cloud.
- Logs: never leak URLs with credentials, cookies, or auth headers.

## Build environment (verified 2026-12-19, see docs/PROBE_RESULT.md)
- Local sandbox: NO JDK, NO Android SDK, and dl.google.com / Maven Central /
  services.gradle.org are BLOCKED locally. Local compilation is impossible.
- GitHub Actions `ubuntu-latest`: full Android SDK (platforms 34–38beta,
  build-tools 34–37, NDK), Temurin JDK 25, Gradle 9.9.4, all repos reachable.
- Therefore: ALL compile/test/lint/apk happens in GitHub Actions.
  Workflow: edit locally → push → CI → results published back to docs/ via
  Contents API (job logs are NOT downloadable from this sandbox).
- Dependency versions: query via `.github/workflows/dependency-probe.yml`
  (manual dispatch) → `docs/DEPENDENCY_VERSIONS.md`. Do not guess.

## Layout
- `:engine` — pure Kotlin engine (no Activity/Compose/WebView deps).
- `:app` — Compose Material 3 UI (colors: bg #090B10, cards #151922,
  primary #4388FF, live speed #42D6A4, text #F1F5F9).
- `docs/` — REQUIREMENTS, ARCHITECTURE, TASKS, PROGRESS, DECISIONS,
  KNOWN_ISSUES, TEST_RESULTS, BENCHMARKS, BUILD_INSTRUCTIONS, CHANGELOG.

## Progress reporting format (§26)
CHECKPOINT: / MICRO-TASK: / OBJECTIVE: / IMPLEMENTED: / RISKS: /
TESTS EXECUTED: / DEFECTS FOUND: / CORRECTIONS: / BUILD STATUS: /
APK STATUS: / NEXT TASK:
