# BENCHMARKS (spec §13/§23)

No benchmark results yet. Rules when they arrive:
- Monotonic clock; useful bytes only; median of ≥5 trials; randomized order;
  cold/warm separated; tied to git commit + app version (§13).
- Baselines: single-stream OkHttp → fixed 2/4/8/16 → adaptive → Cronet → learned.
- Sizes: 1 MB, 10 MB, 100 MB, 500 MB, 1 GB (5/10 GB with user approval).
- Never accept an optimization on one lucky run (§13).
