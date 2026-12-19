# BUILD INSTRUCTIONS (spec §22/§23)

## CI (primary — see D-001)
Push to `arena/f292c452-maverick-2` → workflow `Build` runs
`./gradlew :engine:test :app:lintDebug :app:assembleDebug`.
Results: `docs/CI_REPORT.md`; APK: workflow artifact `flux-debug-apk`.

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
