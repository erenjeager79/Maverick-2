# FLUX ENGINE — Requirements Matrix

Source: `FLUX_ENGINE_V5.0_FULL_SPECIFICATION-2.txt` (Parts 1+2 = one spec).
Status labels per §25: NOT STARTED / IN PROGRESS / IMPLEMENTED / COMPILED /
UNIT TESTED / INTEGRATION TESTED / DEVICE VERIFIED / BENCHMARKED / BLOCKED /
KNOWN LIMITATION / UNVERIFIED.

| ID | Spec § | Requirement | Status | Tests |
|----|--------|-------------|--------|-------|
| REQ-01 | §01 | Integrity first: SHA-256 verify before publish; `.part` → rename | IMPLEMENTED | SingleStreamDownloaderTest (mismatch, truncation, empty) |
| REQ-02 | §01 | Useful-bytes metric (no duplicate/discarded counting) | NOT STARTED | — (Bench, ckpt C+) |
| REQ-03 | §05 | Explicit states + authoritative controller + generations | IMPLEMENTED (subset A) | ViewModel logic; full matrix ckpt D |
| REQ-04 | §05 | enqueue/pause/resume/cancel/retry/observe APIs | IN PROGRESS (start/cancel/retry done) | — |
| REQ-05 | §06 | URL validation, filename sanitize, identity encoding | IMPLEMENTED | UrlValidatorTest, header test |
| REQ-06 | §06 | Content-Disposition, range probing, HTML detection | NOT STARTED | — (ckpt B) |
| REQ-07 | §07 | HttpTransport interface, OkHttp impl, body close, pooling | IMPLEMENTED (OkHttp direct) | downloader tests |
| REQ-08 | §07 | Cronet transport | NOT STARTED | — (ckpt G) |
| REQ-09 | §08 | Segmented parallel scheduler, exclusive ranges, Long offsets | NOT STARTED | — (ckpt C) |
| REQ-10 | §09 | Adaptive worker modes AUTO/1/2/4/8/16 | NOT STARTED | — (ckpt E) |
| REQ-11 | §10 | Bounded buffers, FileChannel positional writes, sync | IMPLEMENTED (64KiB fixed) | valid-download test |
| REQ-12 | §10 | MediaStore/SAF/>4GB/low-storage | NOT STARTED | — (ckpt D) |
| REQ-13 | §11 | Room persistence, recovery, retry budgets | NOT STARTED | — (ckpt D) |
| REQ-14 | §12 | FLUX LEARN local profiles | NOT STARTED | — (ckpt H) |
| REQ-15 | §13 | FLUX BENCH monotonic metrics | NOT STARTED | — (ckpt C+) |
| REQ-16 | §14 | Foreground service, notifications, background rules | NOT STARTED | — (ckpt D) |
| REQ-17 | §15 | Compose M3 UI, exact palette, 3 screens | IN PROGRESS (Screen 1 basic) | — |
| REQ-18 | §15 | No fake progress / no clipboard monitoring | IMPLEMENTED | (indeterminate bar when unknown length; paste reads clipboard only on button tap) |
| REQ-19 | §20 | MockWebServer fault-injection suite | IMPLEMENTED (18 tests) | SingleStreamDownloaderTest + UrlValidatorTest — 18/18 green |
| REQ-20 | §21 | Checkpoint A first APK | **COMPILED + UNIT TESTED** | CI run 50529361591: SUCCESS; APK artifact `flux-debug-apk` |
| REQ-21 | §22 | Gradle wrapper, pinned versions, CI, APK artifacts | IMPLEMENTED | CI runs on push |
| REQ-22 | §23 | Persistent docs/memory | IMPLEMENTED | this file |
| REQ-23 | §25 | Honest status labels, no fabrication | ACTIVE | — |
