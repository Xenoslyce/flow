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
- `benchmark/src/main/java/io/github/aedev/flow/benchmark/UltraMemoryBenchmark.kt` and
  `UltraPlaybackBenchmark.kt`, and the `Ultra*BenchmarkTest` JVM benchmarks under `app/src/test`.
- `scripts/ultra/fake_music.py`: the silent library CI's emulator scans.
- `app/src/main/java/io/github/aedev/flow/utils/UltraTrace.kt`: the trace sections the device
  benchmarks read. The calls into it from upstream files are entry 2.

## Entries

### 1. Fold plain ASCII text without the Unicode normalizer

- **Change:** `String.foldForSearch()` returns ASCII text lowercased (or as is) without running
  `Normalizer.normalize` and the diacritics regex. ASCII has nothing to decompose or strip, so the
  result is the same string; text with any other character takes the old path unchanged.
- **Why:** every search, sort key and song identity folds text, and most titles and names are
  ASCII. It is the hottest call in the library build and in song matching.
- **Gain (JVM, local):** one folded short title 0.56 to 0.11 µs. On the 10,000-song benchmark
  library, with nothing else changed: building the library 201 to 164 ms and folding it for
  search 44 to 26 ms. CI numbers: see `docs/ultra/benchmarks.md`.
- **Upstream file:** `app/src/main/java/io/github/aedev/flow/utils/SearchFolding.kt`.
- **Upstream PR:** drafted, not opened (waits for Bandit's look).
- **Re-apply or drop:** the whole change is the first line of `foldForSearch()`. If upstream
  rewrites the function, drop ours and keep theirs; `SongIdentityKeysTest` and
  `FilterBySearchTest` say whether results still match.

### 2. Trace sections for tap to audio and the library scan

- **Change:** one-line calls into `UltraTrace` (fork-only) mark when an opened song file is
  handled, when the player is asked for a song, when it first plays, and the media store read and
  tag pass behind the local library. Tracing that is off makes each a cheap no-op.
- **Why:** the brief asks for tap to audio and the library scan to be measured before anything on
  those paths is optimized; no existing section covered them.
- **Gain:** none; it is measurement.
- **Upstream files:** `player/EnhancedMusicPlayerManager.kt` (`playTrack`, `onIsPlayingChanged`
  and two fields), `data/localmedia/LocalMediaRepository.kt` (`read`, `complete`),
  `ui/IncomingIntents.kt` (the opened audio file branch).
- **Upstream PR:** none planned unless upstream wants the benchmarks too.
- **Re-apply or drop:** search the three files for `UltraTrace`. Dropping them only loses the
  `UltraPlaybackBenchmark` numbers; the app behaves the same.

### 3. Trace sections for where a cold start goes

- **Change:** `Trace.beginSection` and `endSection` around `super.onCreate()` in the application
  and in the main activity, named `app.inject` and `main.inject` (`UltraTrace`). That call is
  where Hilt builds every field each one injects.
- **Why:** cold start is the slowest number in the baseline (about 3 s to first display on the CI
  emulator), and Android's own sections (`bindApplication`, `activityStart`) say how long the two
  onCreates take but not how much of it is dependency injection.
- **Gain:** none; it is measurement, read by `UltraStartupBenchmark`.
- **Upstream files:** `FlowApplication.kt`, `MainActivity.kt` (two lines and two imports each).
- **Upstream PR:** none planned.
- **Re-apply or drop:** search the two files for `UltraTrace`. Dropping them only loses the
  `appInject` and `mainInject` numbers.
