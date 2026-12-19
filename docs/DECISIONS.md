# DECISIONS — architecture decision record (spec §23)

## D-001 (2026-12-19) Build runs only in GitHub Actions
Local sandbox has no JDK/Android SDK and blocks dl.google.com, Maven Central,
services.gradle.org. Verified by CI probe (docs/PROBE_RESULT.md).
Consequence: every compile/test cycle is a CI run (~1–3 min). Micro-tasks are
batched per push but still independently verifiable via unit tests inside one
run. All version choices are pre-verified by stable-probe (docs/DEPENDENCY_VERSIONS.md).

## D-002 (2026-12-19) Pinned toolchain
Gradle 9.9.4 (wrapper, SHA-256 pinned), AGP 9.5.3, Kotlin 2.5.0, JDK 21 in CI,
compileSdk/targetSdk 36, minSdk 26. All versions verified from official
metadata 2026-12-19 — never invented (§03).

## D-003 (2026-12-19) Checkpoint A = single-stream, .part + rename
No preallocation, no direct-to-destination writes. Publication only after
SHA-256 verification. Rationale: integrity is priority #1 (§01); parallelism
arrives in C with ownership tests first.

## D-004 (2026-12-19) Progress throttled to ~5 Hz in engine
UI recomposition cost (§15). Final progress always emitted unthrottled so
completion never shows stale numbers.

## D-005 (2026-12-19) OkHttp default redirect handling in A; explicit policy in B
OkHttp caps at 20 redirects internally; cross-origin header stripping and
sensitive-URL log hygiene become explicit in Checkpoint B (§06).

## D-006 (2026-12-19) No pause/resume in Checkpoint A
Resume needs persisted ranges (Room) = Checkpoint D. A supports cancel/retry
only; states PAUSED/QUEUED exist in the enum but are unused until D.
