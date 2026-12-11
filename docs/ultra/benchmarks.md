# Flow Ultra benchmarks

Every speed or size claim Flow Ultra makes comes from these, measured the same way before and
after. One command runs them all:

```bash
scripts/ultra/bench.sh                 # jvm, apk, and device when adb sees a phone or emulator
scripts/ultra/bench.sh jvm apk         # only some parts
BENCH_BASELINE=docs/ultra/baseline.json scripts/ultra/bench.sh   # adds before, after and ratio
```

Results land in `build/ultra-bench/`: `results.json` (one number per measure) and `report.md`.
Fork CI runs the same script when `fork-sync.yml` is started with `bench` on (its `bench` job),
and prints both into the job log and summary:

```bash
gh workflow run fork-sync.yml -R Xenoslyce/flow -f branch=ultra -f upstream=false -f bench=true
```

## What each part measures

| Part | What | How |
|---|---|---|
| `jvm` | Engine and data paths: recommendation rank and text cost, Home seed drift, shorts feed, Replay ledger, queue save, the device library (build, fold for search, search over 10,000 songs), the radio's own work per batch, and the music and Neuro quality floors | The `*BenchmarkTest` unit tests, JVM wall time on a desktop CPU. They compare code with code, not a phone. Quality reports are shown, never counted as speed. |
| `apk` | Download size, and what takes the room: dex, native libraries, resources, assets | `:app:assembleGithubNightly`, read from the APK itself |
| `device` | Cold, warm and hot startup (first frame and Home drawn), the engine's own start, memory from a cold start to Home sitting idle (peak and settled: heap, anonymous and file RSS), and on a real phone the scroll and navigation frame times | The `:benchmark` macrobenchmarks (`StartupBenchmark`, `UltraMemoryBenchmark`, `FeedScrollBenchmark`, `NavigationBenchmark`, `HomeRefreshBenchmark`) |

## Limits of the CI numbers

- CI's emulator renders in software, so it runs only startup and memory. Frame times there would
  measure the emulator's renderer, so scrolling and navigation are measured on a real phone:
  connect one and run `scripts/ultra/bench.sh device`.
- Battery can't be measured on an emulator. Macrobenchmark's power metric needs a phone with
  power rails (Pixel 6 or newer); until one is measured, CPU time and wakeups stand in for it.
- Feeds come from YouTube over the runner's network, which may answer a datacenter differently
  from a phone. Startup to first frame doesn't depend on it; Home drawn does.
- Before and after are always measured in the same place: CI against CI, phone against phone.

## Still to add before the baseline is complete

Tap to audio (local file and YouTube Music) and the library scan on a phone need trace sections
in the app and journeys of their own; until then the JVM numbers above cover the library's and
the radio's own work. Each is added in its own commit before any optimization touches that
path, so its baseline is measured on code nobody has optimized yet.
