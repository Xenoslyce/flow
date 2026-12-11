# Flow Ultra divergence log

Every change Flow Ultra carries that touches upstream Flow's files, so a future merge, a future
agent or a person can keep, re-apply or drop it. Fork-only files (anything under `docs/ultra/`,
`scripts/ultra/`, `.github/workflows/fork-*.yml`, `.github/fork/`, and classes named `Ultra*`)
are listed once below and need no entry each.

Each entry: what changed and why, the measured gain (from `docs/ultra/benchmarks.md`), the
upstream files touched, the upstream PR and its status, and how to re-apply or drop it.

## Fork-only files

- `scripts/ultra/bench.sh`, `scripts/ultra/bench_report.py`: the one-command benchmarks.
- The `bench` job and inputs in `.github/workflows/fork-sync.yml`: run them on fork CI. A new
  workflow file can't be started from a branch other than the default one, so it lives there.
- `benchmark/src/main/java/io/github/aedev/flow/benchmark/UltraMemoryBenchmark.kt`, and the
  `Ultra*BenchmarkTest` JVM benchmarks under `app/src/test`.

## Entries

None yet.
