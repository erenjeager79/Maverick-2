# BENCHMARKS (spec §13/§23)

No benchmark results yet. Rules when they arrive:
- Monotonic clock; useful bytes only; median of ≥5 trials; randomized order;
  cold/warm separated; tied to git commit + app version (§13).
- Baselines: single-stream OkHttp → fixed 2/4/8/16 → adaptive → Cronet → learned.
- Sizes: 1 MB, 10 MB, 100 MB, 500 MB, 1 GB (5/10 GB with user approval).
- Never accept an optimization on one lucky run (§13).

## §25 UNVERIFIED benchmarks — reproducible instructions

These require a physical device (GitHub runners have no Android
runtime, emulator, or QUIC endpoints). Reproduce on-device:

1. **Segmented vs single-stream (throttled)** — CI proxy exists
   (run C: 4.12–4.73×, see TEST_RESULTS). On device: serve4 MiB at
   256 KiB/100 ms (e.g. `python3 -m http.server` + `trickle`), start
   download with workers 1 vs 4, compare elapsed time in the UI.
2. **Cronet vs OkHttp** — set Transport=CRONET, download a ~100 MB
   file, note avg speed; switch to OKHTTP, repeat on the same network.
   Repeat ≥3× (learning needs ≥3 samples before it prefers a transport).
3. **HTTP/3 (QUIC)** — Transport=CRONET against an h3-enabled host
   (e.g. `https://cloudflare-quic.com`-class endpoints); confirm with
   `adb logcat -s CronetEngine` that QUIC is negotiated.
4. **Learned vs unlearned start** — clear app data (resets
   `perf_profiles`), run AUTO mode on the same host+size ×5; compare
   first-transfer vs later-transfer worker/range choices (Settings shows
   the live worker target).
5. **Long-duration** — ≥1 GB single file with screen off; verify resume
   after force-stop (D-suite covers the logic in unit tests).
6. **Competitor comparison (ADM/1DM/Gopeed/aria2/Chrome)** — needs the
   user's device + the same throttled server; UNVERIFIED here by
   standing constraint (signing keystore and device are user-held).
