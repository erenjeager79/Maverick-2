# KNOWN_ISSUES (spec §23)

| # | Issue | Impact | Status |
|---|-------|--------|--------|
| K1 | First CI build never run — AGP 9.5.3/Gradle 9.9.4/Kotlin 2.5.0 pairing unproven | May block all builds | OPEN (A8) |
| K2 | MockWebServer 5.5.1 API may differ from 4.x in tests (`setChunkedBody(Buffer,int)`, `throttleBody`) | Test compile errors | OPEN (A8) |
| K3 | Lint may flag hardcoded strings in `stringResourceCompat` | Lint failure | OPEN (A8) |
| K4 | No pause/resume yet (checkpoint D) | UX gap vs spec §05 | BY DESIGN until D |
| K5 | Instrumented/device tests impossible in this environment (no emulator runner) | §20 Android tests stay UNVERIFIED unless macOS runner added | OPEN — needs user decision |
| K6 | Signing keystore not provided; debug APK only | No release/update APK | OPEN — needs user |
