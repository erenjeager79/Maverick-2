# KNOWN_ISSUES (spec §23)

| # | Issue | Impact | Status |
|---|-------|--------|--------|
| K1 | ~~First CI build unproven~~ AGP 9.5.3 + Gradle 9.9.4 + Kotlin 2.5.0 pairing now verified green | — | CLOSED 2026-12-19 |
| K2 | ~~MockWebServer API drift~~ 18 tests compile & pass against 5.5.1 | — | CLOSED 2026-12-19 |
| K3 | ~~Lint hardcoded strings~~ lint passes (strings.xml used where needed) | — | CLOSED 2026-12-19 |
| K4 | No pause/resume yet (checkpoint D) | UX gap vs spec §05 | BY DESIGN until D |
| K5 | Instrumented/device tests impossible here (no emulator runner) | §20 Android tests UNVERIFIED | OPEN — needs user decision (macOS runner?) |
| K6 | Signing keystore not provided; debug APK only | No release/update APK | OPEN — needs user |
| K7 | `getSystemService(CLIPBOARD_SERVICE)` deprecated-ish pattern (works, suppressed) | minor | ACCEPTED for A; revisit in F |
| K8 | Single download at a time (controller supports one active job) | Multi-file queue comes with D | BY DESIGN until D |
| K9 | No Content-Disposition/HTML detection yet — downloading an HTML error page would "succeed" | Wrong files possible on bad URLs | OPEN → B4 (checkpoint B) |
