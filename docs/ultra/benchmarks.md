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

With `-f bench_classes=none` it runs the JVM part alone, with no emulator and no APK, which is
all a recommendation engine change needs.

## What each part measures

| Part | What | How |
|---|---|---|
| `jvm` | Engine and data paths: recommendation rank and text cost, Home seed drift, shorts feed, Replay ledger, queue save, the device library (build, fold for search, search over 10,000 songs), the radio's own work per batch, and the music and Neuro quality floors | The `*BenchmarkTest` unit tests, JVM wall time on a desktop CPU. They compare code with code, not a phone. Quality reports are never counted as speed: against a baseline they get a table of their own, each measure with a known direction marked better, worse or same. |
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

`UltraStartupWaitsBenchmark` goes inside the splash's hold. The splash stays up until the first
real screen is known (or 2.5 s), so most of a cold start's time to first display is that hold.
It reads the application's onCreate in parts (`app.installs`, `app.discord`, `app.crash`,
`app.decoders`, `app.channels`, `app.background`) and, from the main activity being made, when
the stored theme is known (`start.theme`), when the app lock's state is known (`start.lock`), the
start screen's own waits (`start.slice`, `start.catchUp`, `start.deepFlow`) and the whole hold
(`start.splashHold`). Each is the first time it happens in a cold start, in ms.

With `BENCH_TRACE_PYTHON` naming a python that has the perfetto package (the CI bench installs
one), the device part also reads the cold start traces themselves (`scripts/ultra/trace_slices.py`)
and prints, for this build and the same-device baseline, how the main thread spent the start
(running, waiting to run, sleeping, blocked on I/O), the slices that took its time, and a
timeline of the middle iteration. `bench_profile` (`BENCH_PROFILE=1`) first generates a baseline
profile for this build on the emulator, so a run with `bench_baseline_ref` set to the same commit
measures what a fresh profile is worth. That profile stays in the run's results; nothing commits it.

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

## Baseline

The baseline is the `ultra-baseline` branch: the `flow-features-done` commit (`e385b1dc3`) with only
the benchmarks and their trace sections added, and no speedup. It is never merged; it exists so
any later commit can be measured against it.

`docs/ultra/baseline.json` holds fork CI run 111 on `ultra-baseline` (`20f3ac271`), all three
parts. Its numbers came from another runner, so a bench run started with
`BENCH_BASELINE_REF=ultra-baseline` (CI's `bench_baseline_ref`) measures the baseline again on the
same machine and uses those numbers instead: its JVM benchmarks first, and on an emulator its
macrobenchmarks first, from a fresh install for each build. On a phone the device measures keep
the committed file's numbers, since a fresh install there would wipe the phone's own app.

| Measure | Baseline (run 111) |
|---|---|
| Cold start, first display / Home drawn | 2,971 ms / 4,034 ms |
| Warm start, first display / Home drawn | 708 ms / 1,018 ms |
| Hot start, first display | 403 ms |
| Neuro engine's first start | 44.6 ms |
| Heap at idle Home, settled / peak | 13,885 KiB / 52,671 KiB |
| APK, universal | 20,407 KiB |
| Rank, median (JVM) | 38.1 ms |
| Library build, 10,000 songs (JVM) | 267 ms |
| Fold for search, 10,000 songs (JVM) | 65.2 ms |
| File radio around a song (JVM) | 199 ms |
| Radio, mix five lanes into a batch (JVM) | 15,688 µs |

Tap to audio and the file read come from run 127 instead: in run 111 the playback benchmark
couldn't find a song to open and skipped itself. The fix (`f46564590`) is on `ultra-baseline` too
(`0743205fb`), with no app code changed, and run 127 measured it there.

| Measure | Baseline (run 127) |
|---|---|
| Open a song file, tap to audio | 5,603 ms |
| Player start to audio | 2,197 ms |
| Open the file | 317 ms |
| First read of the file | 147 ms |

## Ultra against the baseline

Fork CI run 128 measured `ultra` at `8e1984d9e`: the engine speedups and the Dec 11 features
merged from omega.

The JVM numbers ran the baseline first on the same runner, so they compare code with code:

| Measure | Baseline | Ultra | Ratio |
|---|---|---|---|
| Rank, median | 33.4 ms | 19.7 ms | 1.70x |
| Library build, 10,000 songs | 264 ms | 105 ms | 2.53x |
| Fold for search, 10,000 songs | 66.0 ms | 54.2 ms | 1.22x |
| File radio around a song | 141 ms | 27.3 ms | 5.16x |
| Radio, mix five lanes into a batch | 13,207 µs | 1,282 µs | 10.30x |
| Radio, read a station row | 328 µs | 431 µs | 0.76x |
| APK, universal | 20,407 KiB | 20,451 KiB | 1.00x |

The device numbers can't be compared yet. Run 128's emulator ran on another runner than run 127's
baseline, and that runner was slower before Flow started: the emulator took 37.7 s to boot
against 31.4 s. Ultra's cold start came out 3,592 ms to first display against the baseline's
2,839 ms, warm start 843 ms against 559 ms, and the settled heap at idle Home 19,828 KiB against
17,897 KiB. Those gaps are bigger than the boot gap, and ultra carries the Dec 11 features, so
startup is the next thing to measure with both builds on the same emulator
(`bench_baseline_ref`), before any startup claim either way.

### Run 137: after the second omega merge, startup on one emulator

Fork CI run 137 measured `ultra` at `735a9d8d2`: run 128's speedups plus the second omega merge
(divergence log entry 6: copies played from your own file, file loudness, radio leaning, source
pages). The bench job now takes its emulator classes per run (`bench_classes`) and has 150
minutes, so this run measured startup only, with `ultra-baseline` installed and measured first on
the same emulator.

Startup, same emulator, baseline first (median):

| Measure | Baseline | Ultra | Ratio |
|---|---|---|---|
| Cold start, first display | 2,907 ms | 3,078 ms | 0.94x |
| Cold start, fully drawn | 3,836 ms | 4,172 ms | 0.92x |
| Warm start, first display | 618 ms | 656 ms | 0.94x |
| Warm start, fully drawn | 895 ms | 899 ms | 1.00x |
| Hot start, first display | 358 ms | 384 ms | 0.93x |

So ultra starts about 6 to 8% slower than the baseline cold. None of the speedups so far touch
startup, and ultra carries every Dec 9 to 11 feature, so this is the features' cost, and startup
is where the work goes next. Ultra's cold start breakdown (median): binding the application
471 ms, its injection 108 ms, the activity's start 165 ms, its resume 39 ms, the first frame
43 ms, together about 830 ms of the 3,078.

JVM, same runner, baseline first:

| Measure | Baseline | Ultra | Ratio |
|---|---|---|---|
| Rank, median | 24.3 ms | 16.2 ms | 1.50x |
| Library build, 10,000 songs | 181 ms | 91 ms | 1.99x |
| Fold for search, 10,000 songs | 39.6 ms | 25.4 ms | 1.56x |
| Slowest search | 54.7 ms | 16.1 ms | 3.39x |
| File radio around a song | 103 ms | 13.8 ms | 7.47x |
| Radio, mix five lanes into a batch | 9,153 µs | 1,173 µs | 7.81x |
| APK, universal | n/a | 20,504 KiB | |

The microsecond radio rows are runner noise, not code. Taking a station batch, writing and reading
a station row and a song's first key run the same code in runs 128, 133 and 137 (nothing under
the station package, `SongIdentity`, `MusicRadioPlanner` or the benchmark changed between 133 and
137), and they came out at 2.17x, 1.01x and 0.38x for the batch, 1.20x, 0.98x and 0.69x for the
row write, 0.76x, 1.03x and 0.88x for the row read, and 0.99x, 1.58x and 0.60x for the key. No
claim is made from them either way until they are measured with enough repeats to hold still.

### Run 138: what the splash waits on

Fork CI run 138 measured `ultra` at `f433b763a` (divergence log entry 7, measuring only) with
`UltraStartupWaitsBenchmark`, five cold starts on the emulator (median, ms):

| Section | ms |
|---|---|
| Cold start, first display | 3,000 |
| Binding the application | 474 |
| Its injection | 133 |
| The rest of its onCreate, all six parts | about 16 |
| The activity's start | 125 |
| Stored theme known, from the activity being made | 539 |
| App lock known, from the activity being made | 539 |
| The start screen's own waits | about 2 |
| The whole hold, from the activity being made | 1,242 |

So about 325 ms of binding the application happen outside its onCreate (content providers and
class loading), the theme read took half a second after the activity was made because the
activity started it, and the other 700 ms of the hold come after the theme and the lock are
known: the first composition of the app and its view models. The start screen's own waits are
nothing.

### Run 139: the stored theme read from application start

Fork CI run 139 measured `ultra` at `2a5fde132` (divergence log entry 8) against `f433b763a`,
the commit before it, on the same emulator, baseline first (median):

| Measure | Before | After | Ratio |
|---|---|---|---|
| Stored theme known, from the activity being made | 471 ms | 155 ms | 3.03x |
| App lock known, from the activity being made | 471 ms | 478 ms | 0.99x |
| The whole hold | 1,004 ms | 1,168 ms | 0.86x |
| Warm start, first display | 609 ms | 457 ms | 1.33x |
| Warm start, fully drawn | 897 ms | 715 ms | 1.26x |
| Cold start, first display | 2,554 ms | 2,784 ms | 0.92x |
| Cold start, fully drawn | 3,593 ms | 3,789 ms | 0.95x |
| Hot start, first display | 259 ms | 322 ms | 0.80x |

The theme is now known three times sooner, and a warm start, which makes a new activity in a
process that already read the theme, now finds it at once: 1.33x to first display. A cold start
doesn't gain yet, because the app lock's state was being read just as late and now holds the
splash in the theme's place (478 ms). The cold and hot rows moved by less than the spread of
their own iterations (cold first display ranged 2,244 to 2,965 ms, hot 135 to 410 ms), and
nothing in this change runs in a hot start, so they are not counted either way. Making the lock
known sooner is next.


### Run 140: a fresh startup profile, and what the traces show

Fork CI run 140 measured `ultra` at `59cd9b28e` against itself, with `bench_profile` on: the
baseline side kept the shipped profile (62,861 lines, last made on Dec 1) and this side
generated a fresh one on the same emulator first (61,339 lines, 51,289 of them for startup). The
emulator was slower overall in this run, so only the ratios count (median):

| Measure | Shipped profile | Fresh profile | Ratio |
|---|---|---|---|
| Cold start, first display | 3,334 ms | 3,342 ms | 1.00x |
| Cold start, fully drawn | 4,486 ms | 4,473 ms | 1.00x |
| Warm start, first display | 677 ms | 645 ms | 1.05x |
| Warm start, fully drawn | 1,070 ms | 888 ms | 1.21x |
| The whole hold | 1,262 ms | 1,567 ms | 0.81x |

A fresh profile buys nothing on a cold start, so the shipped one stays and the time is not going
to code that runs uncompiled. The warm rows moved within their own spread, and the hold moved the
other way, so no claim is made from them.

The cold start traces (`scripts/ultra/trace_slices.py`, the shipped profile's middle iteration,
ms from the start of binding the application) show where it does go:

| When | What |
|---|---|
| 0 to 484 | Binding the application: the main thread spends 163 ms waiting on I/O, 122 running |
| about 520 | The activity starts and the splash goes up |
| about 570 | Stored theme known |
| about 1,017 | App lock known, 635 ms after the activity started, with the main thread idle for most of that |
| 1,129 to 1,626 | The PoToken warm-up builds the process's first WebView: Chromium starts up on the main thread for 474 ms, then about 70 ms for the view itself |
| 1,643 | The start screen's waits finally run and the hold ends |
| 1,655 to about 3,160 | The first content frame: 1,506 ms, nearly all of it the emulator drawing in software |

So most of the 700 ms that run 138 put after the theme and the lock is not the app's first
composition (that takes about 100 ms) but a background warm-up that hops to the main thread to
build a WebView in the middle of the splash. The lock's own read is slow too, though the main
thread is free while it runs. The last row is an emulator artifact: a phone draws that frame on
its GPU, so what transfers to a phone is the hold before it. Divergence log entries 9 (compose
behind the splash while the lock is read) and 10 (build the WebView after the first screen is
drawn) follow from this.

### Where cold start stands (tabled Dec 11)

Run 141 was to measure divergence log entries 9 and 10 against `de4f3981c` on the same emulator;
its emulator job ended without numbers, and cold start work is tabled for now. Both changes are in
`ultra` with their unit tests passing, and no gain is claimed for them. Where it stood: a warm
start is 1.33x faster (entry 8, run 139), and a cold start was about 6% slower than upstream after
the omega features (run 137). The next step, when it is picked up again, is one same-emulator run
of `StartupBenchmark` and `UltraStartupWaitsBenchmark` against `de4f3981c`, then a phone.

### Rare word fix (#2735): what it changes and what it costs

Divergence log entry 12. Four JVM probes, all fork only, came with it:

| Probe | Report | What |
|---|---|---|
| `UltraRareWordBenchmarkTest` | `ultra-benchmark/rare-word.txt`, `rare-word-trace.txt` | Replays #2735 through the real engine: the shares of the top 20 after the history, after five days of accidental taps, and for a viewer who means a new subject; the trace shows one rank's top 20 and why each video got in. Compared as quality, better or worse. |
| `UltraHunchCostBenchmarkTest` | `ultra-benchmark/hunch-cost.txt` | The fix's own work in one rank, timed alone: one `relatedInterests` and up to 2,400 hunch checks (four topics of each of 600 candidates), on a brain where every topic has evidence so every check does all its work. |
| `UltraRankWarmCostBenchmarkTest` | `ultra-benchmark/rank-warm-cost.txt` | `NeuroRankCostBenchmarkTest`'s brain and pool after 200 warm-up ranks instead of 5. |
| `UltraEngineMethodSizeBenchmarkTest` | `ultra-benchmark/engine-method-cost.txt` | The bytecode size of the engine's largest methods, and how many are over HotSpot's 8,000-byte limit, above which it never compiles a method. A size, not a speed. |

Quality, run 147 against `e4d28e7e2`, the commit before the fix (run 150 repeated every row
exactly):

| Measure | Before | After |
|---|---|---|
| Off-subject tournaments after the history | 0.216 | 0.000 |
| Minecraft after the history | 0.512 | 0.722 |
| Accidental taps on a tournament in 5 days | 5 | 0 |
| Chess after six chess videos watched through (the control) | 0.138 | 0.138 |

The upstream learning, rejection and music floors didn't move. The serving measures did, both
ways and by under 0.01, and they move by as much between two runs of the same baseline commit
(its NDCG was 0.972 in run 147 and 0.988 in run 150), so they aren't counted.

Cost. The whole-rank median, before and after, on the same runner:

| Run | Before | After | What differs | Median | Ratio |
|---|---|---|---|---|---|
| 144 | `e4d28e7e2` | `2f60afe1c` | the fix, first bound | 10.2 to 16.9 ms | 0.60x |
| 147 | `e4d28e7e2` | `f107a800f` | the fix | 10.5 to 23.6 ms | 0.44x |
| 150 | `e4d28e7e2` | `8633530e0` | the fix, and backup code | 12.1 to 21.3 ms | 0.57x |
| 155 | `2f4e441db` | `7fef6a61a` | the fix and backup code, both sides with the probes | 10.6 to 12.0 ms | 0.88x |
| 158 | `8afa7877a` | `ae39ed772` | nothing in the engine | 14.7 to 12.9 ms | 1.14x |
| 160 | `7fef6a61a` | `2f4e441db` | the fix taken away, the fix side measured first | 18.0 to 11.8 ms | 1.53x |

After 200 warm-ups, run 155 gave 3.5 to 4.5 ms (0.78x), run 160 (the order swapped) 5.0 ms with
the fix and 4.8 without (0.96x for the fix), and run 158, with the same engine on both sides, 5.1
to 3.6 ms (1.42x). Runs 139 and 140 changed nothing in the engine either and gave 0.74x and 0.91x.

What the probes show:

- The fix's own work is at most 0.14 ms a rank: 28.5 µs for `relatedInterests` over 200 topics
  and 45 ns a hunch check (run 158). That is about 3% of a warmed-up rank.
- Rank's body is 3,940 bytes before and 3,948 after, and the only method over HotSpot's limit is
  the tokenizer's constructor (14,959 bytes, run once), in both. So the JIT isn't refusing to
  compile rank: that idea is rejected.
- With five warm-up ranks, the fix side came out slower in every run, and still did with the
  order swapped (run 160: 0.66x for the fix), so in that test the cost is real and is not the
  order. After 200 warm-ups the two builds are within the runner's noise. So the extra cost sits
  in the first ranks of a fresh JVM, by more than the fix's steady work explains; why isn't
  proven. Checking each hunch once per rank instead of once per candidate topic would save a
  map lookup the probation check makes anyway, too little to measure through this noise, so it
  isn't done. What a listener sees is for a phone to measure.


## Floors

The brief asks for 50x, and where 50x can't be had, for proof of the floor: what was got, where the
rest of the time goes, and why it can't go lower. A floor here is the least any correct version of
a step could cost on the same input, timed on the same runner in the same run. If the baseline's
time divided by the floor is under 50, then no version, however clever, makes that step 50x faster,
and the ratio is the most there is to win.

### The device library, 10,000 songs

`UltraLibraryFloorBenchmarkTest` builds the same library as `UltraLocalLibraryBenchmarkTest` (same
seed and shape) and times each floor on keys worked out ahead, so a floor holds only work that no
version can skip:

- **Build:** read every character of the fields the library keys (title, artist, album, genre,
  folder path and name, file name) and write it once, lower-cased, into a new string; sort the
  titles; file each song into its album, artists, genre and folder; order each album by disc and
  track. Real keys fold accents and drop articles, so they cost more than a lower-case copy: the
  floor sits under any version, it isn't a target.
- **Fold for search:** every searched field folded into a new string, the fields songs share
  folded once per spelling.
- **One search:** every folded field of every song read for the query's words.
- **File radio:** one pass over the files with every song's artist and genre key already known,
  matching artist, album or genre.

Fork CI run 172 ran it on `ultra` at `af89d453e` and on `ultra-baseline` at `3c91ff676` (upstream's
code with the same test added), baseline first, on one runner, each the median of 25 runs after 15
warm-ups. The floor code is the same on both sides; its two timings show the runner's noise, and the
lower one is used.

| Step | Baseline | Ultra | Got | Floor | Most possible | Left in ultra |
|---|---|---|---|---|---|---|
| Build library | 142.6 ms | 40.4 ms | 3.53x | 7.1 ms | 20x | 5.7x |
| Fold for search | 26.2 ms | 20.9 ms | 1.25x | 5.9 ms | 4.4x | 3.5x |
| One search | 4.0 ms | 2.5 ms | 1.61x | 0.6 ms with no index | 6.7x with no index | 4.2x |
| File radio around a song | 59.0 ms | 8.0 ms | 7.41x | 1.4 ms | 42x | 5.7x |

"Most possible" is the baseline over the floor, and "Left in ultra" is ultra over the floor. Every
step's most possible is under 50x, so 50x can't be had for any of them, by ultra or by any other
version that does the same work.

Where the rest of ultra's time goes, from the same run:

- **Build, 40.4 ms:** working out each song's keys takes 16.0 ms against 3.7 ms to read those
  fields once, and filing the keyed songs into albums, artists, genres and folders, sorted and in
  order, takes 27.5 ms against 3.1 ms for the sort, the filing and the album order together.
  Filing is where most of the headroom is.
- **Fold for search, 20.9 ms:** settling each row's display text takes 5.7 ms and folding the
  settled rows 14.8 ms, against 5.9 ms for folding every field once.
- **One search, 2.5 ms:** the scan floor is not a strict floor. An index built ahead could answer a
  search without reading every field, at a cost the fold or the build would carry instead.
- **File radio, 8.0 ms:** keying each candidate's artist and genre as it goes, which the floor gets
  for free.

What the profile shows: `UltraLibraryProfileBenchmarkTest` samples the build and the fold once a
millisecond with Flight Recorder. Fork CI run 174 ran it on `ultra` at `e747d9a2b`. Samples show
where the time goes as shares, not how long a step takes, so they point at the next cuts rather than
prove them.

- **Build, 4,270 samples:** sorting by title holds 24% of the build, most of it working out each
  song's sort key (15%). Naming albums and artists holds 15% (`localNames`), splitting credits
  into artists 11% (`artistsOf`, with `Credits` built at 8%), album artist keys 9%, settling
  titles 8%, joining albums 8% and folding text for the keys 7%. Counting only the time inside a
  method's own code, trimming text is 7% and map lookups 10% (`HashMap` 7%, `ConcurrentHashMap`
  4%).
- **Fold for search, 824 samples:** the display artist holds 25% of the fold, folding each field
  24% (`foldForSearch` 22%), putting rows in entry order 10%, titles 9% and credit names 9%. Inside
  a method's own code, map lookups are 18% and trimming 11%.

So the next cuts are the same in both steps: the same fields are trimmed at several steps on their
way to a key, and looked up in maps more than once a song. Trimming each field once where it's read
and keeping each key from its first lookup is not built yet, so no gain is claimed for it.

What could still go past a floor: these floors bound any version that does the step's work from
the songs each time. A version that keeps the built library and its folded rows across opens, and
on each scan only applies what changed, would skip most of the build and fold on a repeat open. That
is a different design with its own cost (keeping the kept copy right when files change, move or
lose their tags) and isn't built or measured, so no gain is claimed for it.

### Noise between runs

The same `ultra` commit against the same baseline gave the library build 1.88x in run 171 and
2.51x in run 172 (`UltraLocalLibraryBenchmarkTest`, 1 warm-up), and 3.53x with 15 warm-ups in run
172's floor test. A ratio from one run is good to about that much, so a gain is only claimed where
it holds across runs. Three radio rows are under 1x in run 172 and are not explained yet: a song's
key the first time (3.1 µs to 15.1 µs, one cold call), and a station row's write and read (0.81x
and 0.70x). They're on the list to look at.
Run 174 timed the fold's floor at 3.1 ms on `ultra` alone, against 5.9 ms in run 172. With that
floor the fold's most possible would be 8.4x, still under 50x, so the conclusion holds either way;
the table keeps run 172, where both sides ran together.

### Steps with no floor yet

Rank, the radio's batch work, startup and tap to audio have no floor measured, so no claim is made
about how far each could go.

### Tap to picture, first numbers from a phone

Bandit played four videos on build 176 (omega `f784e585f`, the first build with Stats for nerds'
"Tap to picture" line) on their own Samsung phone, Android 17, on Dec 12, and copied the stats. All
four came from the VISIONOS client and played VP9 on the phone's hardware decoder with no dropped
frames. The line splits the time from the tap to the first frame into three legs: streams (the
YouTube lookup, from the request to resolved streams), setup (resolved streams to a prepared
player) and picture (a prepared player to its first frame).

| Video | Tap to picture | Streams | Setup | Picture |
|---|---|---|---|---|
| `BWYG3vYDspM` (720p30) | 0.54 s | 0.09 s | 0.01 s | 0.44 s |
| `11lKpI9uytM` (720x720, 25 fps) | 0.70 s | 0.10 s | 0.01 s | 0.59 s |
| `zb1PI3Gm1Wc` (726x720, 25 fps) | 0.34 s | 0.08 s | 0.02 s | 0.24 s |
| `0-IAzFOznD0` (720p60) | 0.31 s | 0.14 s | 0.01 s | 0.16 s |

Over the four, picture is 76% of the time, streams 22% and setup 3%. Setup is the only leg that is
all the app's own work, and it is 10 to 20 ms, so making it free would save at most 3%.

50x would mean 6 to 14 ms from tap to picture. The YouTube lookup alone took 80 to 140 ms on the
same phone, so no version reaches 50x while it looks the video up after the tap: the only way past
that is doing the lookup, and the first video bytes, before the tap, which costs data on videos
never played. That is the proof the brief asks for, and it holds for every version, not only this
one.

The picture leg is not split yet. In Media3 1.11.0 a freshly prepared video releases its first frame
as soon as it is decoded (`mayRenderStartOfStream` is true when the playing and reading periods are
the same), so the start buffer setting doesn't hold it back; what is left is waiting on Google's
video servers for the first bytes and the decoder's start. Media3's analytics already report each
load's duration and the decoder's start time, so the next measurement can split it without any new
timing code of the app's own. No gain is claimed until it is split and something is changed.
