# FLUX ENGINE

Personal Android download manager built to `FLUX_ENGINE_V5.0_FULL_SPECIFICATION-2.txt`.
Competitive goal: highest sustained average download speed vs ADM, 1DM, Gopeed,
aria2, Chrome — measured as verified useful bytes / total elapsed time.

## Status
Checkpoint A (first working APK) — see `docs/PROGRESS.md` for the latest and
`docs/REQUIREMENTS.md` for requirement-by-requirement status.

## Build
```bash
./gradlew :engine:test :app:lintDebug :app:assembleDebug
```
APK: `app/build/outputs/apk/debug/app-debug.apk`
CI: pushes to the working branch run `.github/workflows/build.yml`.

## Docs
`AGENTS.md` (session protocol) · `docs/` — REQUIREMENTS, ARCHITECTURE, TASKS,
PROGRESS, DECISIONS, KNOWN_ISSUES, TEST_RESULTS, BENCHMARKS, BUILD_INSTRUCTIONS,
CHANGELOG, DEPENDENCY_VERSIONS, CI_REPORT.
