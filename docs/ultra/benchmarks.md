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
| `device` | Cold, warm and hot startup (first frame and Home drawn), the engine's own start, memory from a cold start to Home sitting idle (peak and settled: heap, anonymous and file RSS), tap to audio and the library scan from a cold open of a song file, and on a real phone the scroll and navigation frame times | The `:benchmark` macrobenchmarks (`StartupBenchmark`, `UltraStartupBenchmark`, `UltraMemoryBenchmark`, `UltraPlaybackBenchmark`, `FeedScrollBenchmark`, `NavigationBenchmark`, `HomeRefreshBenchmark`) |

## Limits of the CI numbers

- CI's emulator renders in software, so it runs startup, memory and tap to audio. Frame times there would
  measure the emulator's renderer, so scrolling and navigation are measured on a real phone:
  connect one and run `scripts/ultra/bench.sh device`.
- Battery can't be measured on an emulator. Macrobenchmark's power metric needs a phone with
  power rails (Pixel 6 or newer); until one is measured, CPU time and wakeups stand in for it.
- Feeds come from YouTube over the runner's network, which may answer a datacenter differently
  from a phone. Startup to first frame doesn't depend on it; Home drawn does.
- Before and after are always measured in the same place: CI against CI, phone against phone.

## Where a cold start goes

`UltraStartupBenchmark` cold-starts the app as `StartupBenchmark` does and reads the sections
Android marks in the app's process, plus two the app adds:

| Label | Section | What |
|---|---|---|
| `bindApplication` | `bindApplication` | the application's onCreate and every content provider |
| `appInject` | `app.inject` | inside it, Hilt building what the application injects |
| `activityStart` | `activityStart` | the main activity's onCreate and onStart |
| `mainInject` | `main.inject` | inside it, the activity's own onCreate, where Hilt injects it |
| `activityResume` | `activityResume` | the activity resuming |
| `firstFrame` | `Choreographer#doFrame%` | the first frame: the first composition, layout and draw |

What is left of the time to first display is the process starting and loading its classes.

## Tap to audio and the library scan

`UltraPlaybackBenchmark` cold-starts the app the way a file manager opens a song (an `ACTION_VIEW`
of the first song the media store lists) and reads sections the app marks with `UltraTrace`:

| Section | From | To |
|---|---|---|
| `music.tapToAudio` | the app handling the opened file | the song first playing |
| `music.startToAudio` | the player being asked for the song | the song first playing |
| `local.openFile` | reading the library for the opened file | its folder's queue built |
| `local.read` | the media store read behind the library | the read done |

`local.tags` (reading tags the media store left out) is marked too, for a Perfetto trace, but not
measured: it runs after the library shows, and may not run at all.

On CI, `BENCH_FAKE_MUSIC=1000` first fills the emulator with 1,000 silent tagged songs from
`scripts/ultra/fake_music.py` (the same files every run), so the scan has a library to read. On a
phone it plays the first song on the phone and pushes nothing. YouTube Music's tap to audio
waits on the network, so it is measured by hand on a phone, never on CI.

The sections went in before any optimization touched those paths, and the baseline for them was
measured on the commit before the first speedup with only the sections added (see Baseline).
