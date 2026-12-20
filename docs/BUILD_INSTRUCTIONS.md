# BUILD INSTRUCTIONS (spec §22/§23)

## CI (primary — see D-001)
Push to `arena/f292c452-maverick-2` → workflow `Build` runs
`./gradlew :engine:test :app:lintDebug :app:assembleDebug`.
Results: `docs/CI_REPORT.md`; APKs: workflow artifacts
`flux-debug-apk` and `flux-benchmark-apk` (both with SHA-256 in the
report). Install: `adb install -r <apk>`; update in place with the same
applicationId (versionCode 1 / versionName 0.1.0-a1 — bump versionCode
for any future update).

## Local (any machine with JDK 21 + network to Google Maven/Maven Central)
```bash
./gradlew :engine:test          # unit tests
./gradlew :app:lintDebug        # android lint
./gradlew :app:assembleDebug    # debug APK → app/build/outputs/apk/debug/
./gradlew :app:assembleBenchmark # optimized non-debuggable APK (release-based)
```

## Version verification
`gh workflow run stable-probe.yml --ref <branch>` → updates
`docs/DEPENDENCY_VERSIONS.md`. Never edit versions without re-running it.

## Signing (NOT YET — needs user keystore)
Release signing config goes in `keystore.properties` (git-ignored) + CI secrets.
Never commit keys (§22).
