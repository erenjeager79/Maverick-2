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
| K9 | ~~No HTML detection~~ Content-Type + body-sniff rejection implemented | — | CLOSED 2026-12-19 (B) |

## §24 Final independent audit (checkpoint I) — findings

| # | Issue | Perspective | Status |
|---|-------|-------------|--------|
| K10 | Room v1→v2 migration SQL cannot be executed in CI (needs Android runtime) — reviewed column-by-column against `PerfProfileEntity`, but runtime schema validation is UNVERIFIED | Storage integrity | OPEN — first device run validates; failure mode = app start error, no download data touched (additive table) |
| K11 | Server throttling and probe→first-byte latency are not observable from the UI layer — `LearningCore` receives `throttled=false`, `initLatency=0` and therefore never learns them (honest zeros, §13) | Performance / QA | OPEN — engine-side hook would be needed; documented as KNOWN LIMITATION |
| K12 | Transport exception messages *may* embed a request URL in rare cases (e.g. malformed-URL errors); query strings with signed tokens could appear in the user-visible error line. No logging of URLs exists in app code (audited), and headers/cookies are never included | Security & privacy | OPEN — low likelihood; sanitization hook documented, not yet implemented |
| K13 | Dependency locking / verification (§22 mentions) not enabled — pins live in `libs.versions.toml` + `DEPENDENCY_VERSIONS.md` with CI probes instead | Android build | ACCEPTED — locking would fight the probe-driven pin workflow; documented deviation |
| K14 | `LearningCore` shared across coroutines → added `@Synchronized` to every public method in this audit (startup `load()` on IO could race a completion `record()` on main) | Concurrent programming | CLOSED in I (regression: `LearningTest` runs green post-fix) |
| K15 | Cronet on-device equivalence, HTTP/3, learned-vs-unlearned gains, competitor and long-duration benchmarks need a physical device | QA / ordinary user | OPEN — UNVERIFIED (§25) with reproducible instructions in `docs/BENCHMARKS.md` |

Audit coverage: Android build (K1/K13, CI green ×6 checkpoints), HTTP
correctness (`HttpTransportContractTest`, redirect/header policy parity
G), concurrency (E worker-loop, F buffer try/finally, stream tests, K14),
storage integrity (D crash/truncation suite, K10), performance (§10
buffer table, C segmented 4.7×, honest labels), lifecycle (foreground
service, DCL Room, generation counters), security (header stripping,
no-URL keys, K12), QA (155 unit tests, flake fixed), ordinary user
(install instructions below). No release-blocking defect found open
(§24: none remaining that blocks delivery of the debug/benchmark APKs —
device-only items are labelled UNVERIFIED, not hidden).
