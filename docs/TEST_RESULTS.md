# TEST_RESULTS (spec §23)

## 2026-12-19 — Checkpoint A (CI run 50529361591, commit 570ce2c7)
- **Engine unit tests: 18/18 PASS** (tests=18 failures=0 errors=0 skipped=0)
  - SingleStreamDownloaderTest (10): valid+sha256, sha mismatch, zero-byte,
    chunked/unknown-length, 404, 500, truncated, redirect chain, mid-transfer
    cancel, connection refused, identity-encoding headers
  - UrlValidatorTest (8): schemes, rejection, filename extraction, percent
    decoding, traversal sanitization, fallback, length cap
- **Android lint (lintDebug): PASS** — report
  `app/build/reports/lint-results-debug.{html,sarif}` (CI artifact)
- **assembleDebug: PASS** — APK 13,744,487 bytes
  SHA-256 `a289f9763c6b50864aede9e204def28f0a06a3093d191c795c0c9a5e7893b0a4`
- Evidence: `docs/CI_REPORT.md` (regenerated each run), Actions artifact
  `flux-debug-apk`.

## Historical (development runs 2026-12-19)
| Run | Result | Defects |
|-----|--------|---------|
| 50526121894 | BUILD_FAILURE | #1 AGP9 built-in Kotlin (kotlin-android plugin fatal) |
| 50526336379 | BUILD_FAILURE | #2 custom build type needs create() |
| 50526535885 | BUILD_FAILURE | #3 matchingFallbacks is val |
| 50526769949 | BUILD_FAILURE | #4 missing isActive import |
| 50526903429 | BUILD_FAILURE | #5 compileSdk 37.1 required by Compose BOM |
| 50528115286 | TEST_FAILURE (APK built!) | #6-8 filename parsing, truncation test, warnings |
| 50529020994 | BUILD_FAILURE | #9-10 clipboard getText doesn't exist |
| 50529361591 | **SUCCESS** | #11 platform ClipboardManager — GREEN |

## Pending / UNVERIFIED
- Instrumented & on-device tests: UNVERIFIED (no emulator/device runner — K5).
- Real-network downloads: UNVERIFIED (MockWebServer only so far).


## Final checkpoint runs (branch `arena/f292c452-maverick-2`)

| Checkpoint | Run | Commit | Tests | APK bytes | SHA-256 (prefix) |
|---|---|---|---|---|---|
| E | 50567015636 | e893e93 | 116/116 | 15,203,985 | 2cfa30224be5 |
| F | 50583916040 | 14970bc | 123/123 | 15,203,985 | 1c44d2bcdd36 |
| G | 50591340065 | 5e7a5e6 | 139/139 | 16,120,295 | 48c9f8ac72c8 |
| H | 50594256266 | db6b08c | 155/155 | 16,153,063 | aea36c8d9d28 |
| I | 50595392085 | c33ff8c | 155/155 | 16,153,063 (debug) + 2,564,780 (benchmark) | 9321a0b388b1 / ad63f4192594 |

Status labels (§25): engine logic = UNIT TESTED (CI);
Cronet/learning on device = UNVERIFIED; competitor benchmarks =
UNVERIFIED (user device required).
