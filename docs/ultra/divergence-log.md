# Flow Ultra divergence log

Every change Flow Ultra carries that touches upstream Flow's files, so a future merge, a future
agent or a person can keep, re-apply or drop it. Fork-only files (anything under `docs/ultra/`,
`scripts/ultra/`, `.github/workflows/fork-*.yml`, `.github/fork/`, and classes named `Ultra*`)
are listed once below and need no entry each.

Each entry: what changed and why, the measured gain (from `docs/ultra/benchmarks.md`), the
upstream files touched, the upstream PR and its status, and how to re-apply or drop it.

## Next upstream merge

Held until upstream's next full release (Bandit, Dec 11): upstream was still pushing changes.

What a dry run (`git merge-tree`) of upstream `main` at `1ee128fc8` (Dec 11) into `ultra` showed:

- 150 upstream commits since the merge base `7b24be1b4`, and 48 conflicting files (47 content,
  1 added on both sides), mostly the music player, settings, recognition and scrobbling screens,
  plus `strings.xml`, `StartupWarmups.kt`, `FlowApplication.kt` and some tests.
- **Both sides made Room version 35, and they differ.** The fork's 35 (`4a983ce5d`, Dec 9, in
  build 136 on Bandit's phone) is 34 plus the tables `music_station` and
  `music_station_feedback`. Upstream's 35 (`870e10c5f`, Dec 11, #2744) is 34 plus the column
  `playlists.customCover`. A merge needs a version 36 holding both, with one migration from 35
  that adds whichever half a phone lacks (the column, or the two tables with
  `CREATE TABLE IF NOT EXISTS`), so a phone on either 35 upgrades without losing anything. That
  is a schema change, so it waits for Bandit's yes before it is written.

## Fork-only files

- `scripts/ultra/bench.sh`, `scripts/ultra/bench_report.py`: the one-command benchmarks.
- The `bench` job and inputs in `.github/workflows/fork-sync.yml`: run them on fork CI. A new
  workflow file can't be started from a branch other than the default one, so it lives there.
- `benchmark/src/main/java/io/github/aedev/flow/benchmark/UltraMemoryBenchmark.kt`,
  `UltraPlaybackBenchmark.kt`, `UltraStartupBenchmark.kt` and `UltraStartupWaitsBenchmark.kt`, and
  the `Ultra*BenchmarkTest` JVM benchmarks under `app/src/test`.
- `scripts/ultra/trace_slices.py`: reads the cold start traces into where the time goes.
- `scripts/ultra/fake_music.py`: the silent library CI's emulator scans.
- `app/src/main/java/io/github/aedev/flow/utils/UltraTrace.kt`: the trace sections the device
  benchmarks read. The calls into it from upstream files are entry 2.
- `scripts/ultra/upgrade.sh`, `scripts/ultra/upgrade_data.py`, `.github/scripts/start-emulator.sh`
  and the `upgrade` job and `upgrade_from_run` and `upgrade_to_run` inputs in `fork-sync.yml`: the
  in-place upgrade check, which installs a build over an earlier run's APK on an emulator and checks
  its data is kept.
- `.github/README.md`: the fork's front page. GitHub shows it ahead of the root `README.md`, which
  stays upstream's (entry 19).
- `docs/flow-ultra.md`: the Flow Ultra brief and its decision log.
- Video-intelligence campaign files (2026-12-17): `data/recommendation/CreatorIdentityStore.kt`, `WatchIntervals.kt`, `WatchIntervalStore.kt`, `data/recommendation/planner/EveningPlanner.kt`, `data/catalog/WikidataCatalog.kt`, `data/recommendation/coordinator/UniversalCoordinator.kt`, `UniversalQueue.kt`, `ui/screens/home/HomeShadowComparison.kt`, plus their tests, watch interval/creator link stores, and evaluation fixtures. Described in entries 24-31.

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

### 4. Fork features from omega, merged in on Dec 11

- **Change:** omega's work after `flow-features-done` (`e385b1dc3`) through `09277bfa2`, merged
  into ultra as one plain merge (`338d5c8fd`). It is fork feature work, not a speed change:
  SoundCloud and Bandcamp playback and search, a seamless A-B loop handed to a lined-up tail, one
  Start radio with its ranges as options, Up next kept as it was on a queue tap or Back, Details
  and likes for files and web songs, Not this on radio picks, the Your listening radio lane, every
  tune chip mixing every source, one Music page and one search across every source, artist and
  album pages that merge your files, SoundCloud and Bandcamp, the queue saved the moment a song
  changes, and the song from last time keeping its mini player after a cold start.
- **Why:** Bandit's Dec 11 phone test and the asks that came with it. Flow Ultra carries every
  fork feature, so omega's fixes come here as they land.
- **Gain:** none claimed. In the JVM benchmarks it touched only `FileRadio` and `RadioBlend`,
  where omega adds a lane, its signals and a pick's tags, and run 128 shows the radio mix held
  (10.30x on the same runner). The device benchmarks time a cold start, and the merge changed
  code that runs as the app opens (the restored mini player), so whether
  startup moved waits on both builds measured on one emulator (see benchmarks.md, Ultra against
  the baseline).
- **Upstream files** (under `app/src/main/java/io/github/aedev/flow/` unless named in full; most
  fork edits in them carry a `Fork:` comment, and `git diff e385b1dc3 09277bfa2` on a file is the
  full record):
  - Player and service: `player/EnhancedMusicPlayerManager.kt`, `service/Media3MusicService.kt`,
    `data/recommendation/music/MusicBrainEngine.kt` (`wildPool`).
  - Shell: `ui/FlowApp.kt`, `ui/FlowMusicSheetEffects.kt`, `ui/LocalMediaRoutes.kt`,
    `ui/MusicNavigation.kt`.
  - Music pages: `ui/screens/music/EnhancedMusicScreen.kt`, `MusicSearchBody.kt`,
    `MusicPlayerViewModel.kt` (`fromQueue`), `ArtistPage.kt`, `ArtistRoute.kt`,
    `collection/MusicCollectionScreen.kt`, `collection/MusicCollectionList.kt`,
    `ui/components/music/section/MusicHomeFeed.kt`.
  - Sheets and player: `ui/components/music/sheet/MusicQuickActionsSheet.kt`,
    `MusicCollectionQuickActionsSheet.kt`, `ui/components/musicplayer/controls/PlayerSecondaryActions.kt`,
    `full/NowPlayingParts.kt`, `full/PlayerQueueActions.kt`, `queue/QueueList.kt`,
    `queue/QueueRowMenu.kt`, `queue/QueueRowMenuAction.kt`, `queue/QueueTrackRow.kt`.
  - Library: `ui/screens/library/LocalFileMenu.kt`, `LocalMediaViewModel.kt`.
  - `app/src/main/res/values/strings.xml` (fork strings appended at the end).
- **Upstream PR:** none; these are the fork's own features.
- **Re-apply or drop:** take omega again (`git merge fork/omega`); the commits on omega between
  the two hashes above say what each piece does. To drop one feature, revert its omega commit on
  ultra. A future upstream merge keeps them by keeping omega's side of each file above where the
  two meet.

### 5. Keep the work a Home rank repeats

- **Change:** each rank re-did work whose answer can't change between ranks. Now
  `NeuroStemmer.key` keeps each word's key per language profile (cleared at 8,192 words);
  `NeuroTokenizer.tokenizeForSimilarity` keeps each title's word set while the key language and
  profile stay the same (cleared at 2,048 titles; callers only read the shared set);
  `FlowNeuroEngine` keeps one IDF snapshot until a document is counted, the table is compacted, or
  the brain is loaded, reset or maintained; the probation check reads one topic map built per rank
  (`ScoringParams.globalTopicsByBase`); and Jaccard likeness counts the intersection instead of
  building two sets.
- **Why:** rank cost is Home's own engine time on every refresh, and stemming, tokenizing and
  the IDF copy were most of it.
- **Gain (fork CI run 126, same runner, against `ultra` at `4e0ada34d`):** rank median 24.8 to
  10.9 ms (2.28x), p90 40.5 to 19.5 ms, median with the lane floor 28.1 to 14.5 ms. Same code
  paths elsewhere moved by runner noise in both directions (radio and library rows from 0.75x to
  1.92x on unchanged code).
- **Quality:** a rank dump over the eval fixtures is identical before and after. The CI serving
  and discovery reports move run to run without engine changes (runs 113 and 124 differ as much),
  and run 126 sits inside that spread: mean NDCG 0.981, as in run 124.
- **Upstream files:** `data/recommendation/` `NeuroStemmer.kt`, `NeuroTokenizer.kt`,
  `FlowNeuroEngine.kt`, `NeuroModels.kt`, `NeuroScoring.kt`, `NeuroVectorMath.kt` (under
  `app/src/main/java/io/github/aedev/flow/`). Commit `1fb407fa4`.
- **Upstream PR:** drafted in `docs/ultra/upstream-prs/02-home-rank-memo.md`, not opened. Applies
  cleanly to upstream `main` at `1ee128fc8` (Dec 11).
- **Re-apply or drop:** revert `1fb407fa4`; each part stands alone. If upstream changes how keys
  are made, the memos must key on whatever else the key reads (today: word and profile for the
  stemmer, key language and profile for title sets, keySpec being fixed per tokenizer).

### 6. Fork features from omega, merged in on Dec 11 (second merge)

- **Change:** omega from `09277bfa2` through `8389e68e7`, merged into ultra as one plain merge. It
  is fork feature work, not a speed change: SoundCloud and Bandcamp songs play their stream,
  source pages and full song menus for files, SoundCloud and Bandcamp, radio notes (new to you,
  new artist, back again, on repeat, shared guest), radio's SoundCloud and Bandcamp picks played
  from your own copy first, files levelled by Flow's own BS.1770 meter when they have no
  ReplayGain tags, Download all leaving out files and web songs and saying how many, a fix for a
  crash while downloading, and radio leaning toward songs you Play next, add or play again.
- **Why:** Bandit's Dec 11 asks. Flow Ultra carries every fork feature.
- **Merge:** three files met. `FileRadio` keeps ultra's per-batch credit and genre reading and
  its per-group `take(limit)`, with omega's seed check (a Flow download of the seed counts as the
  seed) and its picks that play the download's song. `RadioBlend` keeps ultra's shared
  `Readings` with omega's rule that a pick already playing another copy ranks as that copy's
  lane. `fork-sync.yml` keeps ultra's bench inputs beside omega's apk input.
- **Gain:** none claimed. `FileRadio` and `RadioBlend` changed on both sides, so file radio and the
  radio mix are measured again on the next bench run before any number is quoted for them.
- **Upstream files** (under `app/src/main/java/io/github/aedev/flow/` unless named in full;
  `git diff 09277bfa2 8389e68e7` on a file is the full record):
  - Player and service: `player/EnhancedMusicPlayerManager.kt`, `player/MusicMediaItems.kt`,
    `service/Media3MusicService.kt`, `data/recommendation/music/MusicBrainEngine.kt`,
    `data/scrobble/Scrobbler.kt`.
  - Downloads: `data/music/DownloadManager.kt`, `data/video/BackgroundDownloadQueuer.kt`.
  - Shell: `ui/LocalMediaRoutes.kt`, `ui/MusicNavigation.kt`,
    `ui/components/layout/navigation/FlowTab.kt`, `utils/ShareVideo.kt`.
  - Music pages: `ui/screens/music/ArtistPage.kt`, `ArtistPageSections.kt`, `ArtistRoute.kt`,
    `MusicCollectionActionsViewModel.kt`, `MusicPlayStart.kt`, `MusicPlayerTrackActions.kt`,
    `MusicPlayerViewModel.kt`, and under `collection/`: `MusicCollectionActions.kt`,
    `MusicCollectionDownloads.kt`, `MusicCollectionHeader.kt`, `MusicCollectionHeaderState.kt`,
    `MusicCollectionScreen.kt`, `MusicCollectionUiState.kt`, `MusicCollectionViewModel.kt`.
  - Sheets: `ui/components/music/detail/ArtistDetailComponents.kt`,
    `ui/components/music/sheet/MusicCollectionQuickActionsSheet.kt`, `MusicQuickActionsSheet.kt`,
    `SongShareAction.kt`.
  - Settings: `ui/screens/settings/index/PlaybackIndex.kt`.
  - `app/src/main/res/values/strings.xml` (fork strings appended at the end) and
    `app/src/test/resources/profiles/store_inventory.tsv` (one row for the loudness book).
- **Upstream PR:** none; these are the fork's own features.
- **Re-apply or drop:** as entry 4: take omega again, or revert one omega commit on ultra to drop
  its feature. Where `FileRadio` and `RadioBlend` meet upstream or omega again, keep both sides
  as described under Merge.

### 7. Trace sections for what a cold start waits on

- **Change:** the application's onCreate after injection is split into six plain trace sections
  (`app.installs`, `app.discord`, `app.crash`, `app.decoders`, `app.channels`, `app.background`),
  and the splash's wait gets async sections from the main activity being made: the stored theme
  read (`start.theme`), the app lock's state (`start.lock`), the start screen's own waits
  (`start.slice`, `start.catchUp`, `start.deepFlow`) and the whole hold until the first real
  screen is known (`start.splashHold`). `UltraStartupWaitsBenchmark` (fork only) reads them.
- **Why:** run 137 put ultra's cold start at 3,078 ms to first display, and the platform's own
  sections cover only about 830 ms of it. The splash holds until the first screen is known (or
  2.5 s), so the rest is that hold, and these sections say what it waits on before any startup
  change is made.
- **Gain:** none; measurement only. With tracing off each call is a cheap no-op, like entry 2's.
- **Upstream files:** `FlowApplication.kt`, `ui/FlowApp.kt`, `ui/startup/FlowRoot.kt`,
  `ui/startup/SplashController.kt` (under `app/src/main/java/io/github/aedev/flow/`).
- **Upstream PR:** none planned; the sections serve the fork's benchmarks.
- **Re-apply or drop:** revert its commit. A startup change that follows from these numbers is
  its own entry.

### 8. Read the stored theme from application start

- **Change:** a `@Singleton` `StartupTheme` holds the stored theme as one `StateFlow`, started when
  the application is injected. `MainActivity` hands that flow to `FlowRoot` instead of starting
  its own read in onCreate. Same flow (`themeSettings`), same values, same updates; it now
  outlives an activity, and a profile switch still restarts the process.
- **Why:** the splash holds until the theme is known, and run 138 measured that at 539 ms after
  the activity was made, on top of 474 ms of binding the application before it. Starting the
  read with the application gives it that head start.
- **Gain:** run 139, against `f433b763a` on the same emulator: the theme is known 155 ms after the
  activity is made instead of 471 ms (3.03x), and a warm start reaches first display in 457 ms
  instead of 609 ms (1.33x), since the theme is already read. A cold start doesn't gain yet: the
  app lock's state is known just as late (478 ms) and now holds the splash instead.
- **Upstream files:** `FlowApplication.kt`, `MainActivity.kt` (under
  `app/src/main/java/io/github/aedev/flow/`); new `ui/startup/StartupTheme.kt`.
- **Upstream PR:** a candidate once the gain holds on a phone.
- **Re-apply or drop:** revert its commit, which puts the read back in `MainActivity.onCreate`.

### 9. Build the app behind the splash while the lock's setting is read

- **Change:** `FlowRoot` no longer waits for the app lock's setting before composing the app. While
  it is unknown, the app composes hidden (as when locked: no semantics, no focus) under a blank
  cover that blocks touches (`AppLockPendingCover`), and the splash holds until both the first
  screen and the lock are known (`SplashController.lockKnown`). Locked and unlocked behave as
  before; unknown is never shown as unlocked, and links already wait for the unlock.
- **Why:** run 139 showed the lock's setting known 478 ms after the activity was made, after the
  theme, and the app's first composition only started then. Composing during the read overlaps
  the two.
- **Gain:** not measured. Run 141, which was to measure entries 9 and 10 together, ended
  without numbers, and cold start work is tabled for now (Dec 11). The unit tests pass; make no
  speed claim for it until a phone or a later same-emulator run measures it.
- **Upstream files:** `ui/startup/FlowRoot.kt`, `ui/startup/SplashController.kt`,
  `ui/components/applock/AppLockScreen.kt` (under `app/src/main/java/io/github/aedev/flow/`).
- **Upstream PR:** a candidate once the gain holds on a phone, together with entry 8.
- **Re-apply or drop:** revert its commit, which puts the early return on the lock back.

### 10. Build the PoToken WebView after the first screen is drawn

- **Change:** the start-up warm-ups that build the BotGuard WebView (`WebPoTokenSession.prewarm`)
  and fetch the player script now wait until the first activity reports its screen fully drawn
  (`FullyDrawnReporter`), or 5 s after it started when the screen never reports (another start
  tab, Home with no feed yet, a song opened from a file). The n-decoder and visitor id warm-ups
  still start with the activity. Nothing else about the warm-ups changes.
- **Why:** run 140's traces showed the process's first WebView being built in the middle of the
  splash: Chromium's start-up ran 474 ms on the main thread (plus about 70 ms for the view
  itself), and the app's first frame waited behind it.
- **Cost:** a video tapped in the first moment after the feed shows may wait for the BotGuard
  session the warm-up would otherwise have started earlier; the extraction builds it on demand
  as before.
- **Gain:** not measured, like entry 9 (run 141 ended without numbers; cold start is tabled).
- **Upstream files:** `StartupWarmups.kt` (under `app/src/main/java/io/github/aedev/flow/`).
- **Upstream PR:** a candidate once the gain holds on a phone.
- **Re-apply or drop:** revert its commit.

### 11. Encrypted full backups with a passphrase

- **Change:** a full backup can be sealed with a passphrase. The sealed file holds the master
  backup exactly as `ProfileSlices` writes it, plus the open profile's sign-ins: scrobbling
  (session keys and tokens, the own Last.fm key and secret, webhooks), the Discord presence
  link, the SponsorBlock user id and the translation server's key. The envelope is
  Argon2id for the key (64 MiB, 3 passes, 1 lane by default, stored in the header) and
  AES-256-GCM over 64 KiB chunks, the header authenticated with every chunk and the last chunk
  marked, so a cut or reordered file fails. The passphrase is never stored. A restore reads the
  sealed file as a stream, so the sign-ins stay in memory, and checks every byte before it
  restores the master as a plain one does, then puts the sign-ins back, sealed again with the
  new phone's Keystore. The WebDAV login stays out. Plain backups are
  unchanged, and a sealed file picked as a full backup asks for its passphrase on the Backup
  page and in onboarding. Design: `docs/ultra/encrypted-backups.md`.
- **Why:** the brief asks for one-tap full backup and restore of everything, sign-ins included,
  that restores on another phone and is encrypted with standard crypto.
- **Gain:** a feature, not a speed change. `BackupSealTest` and `SealedBundleTest` cover the
  round trip, a wrong passphrase, a cut file, a flipped byte and a newer format.
  `SealedBackupRoundTripTest`, run by `scripts/ultra/roundtrip.sh` on an emulator, makes a
  sealed backup, uninstalls the app and restores it on a clean install, whose Keystore has none
  of the first install's keys. It passed on fork CI runs 156 and 159.
- **Fork files:** `data/backup/BackupSeal.kt`, `SealedBundle.kt`, `SealedBackups.kt`,
  `ui/screens/settings/backup/SealedBackupUi.kt` and `discord/DiscordSignInBackup.kt` (one in
  `app/src/github`, a stub in `app/src/foss`), with their tests, `scripts/ultra/roundtrip.sh`
  and its `bench_classes=roundtrip` case in the fork's workflow.
- **Upstream files:** `data/backup/BackupCoordinator.kt` (an optional `SealedBackups`, the
  `NeedsPassphrase` state, `exportSealed` and `importSealed`),
  `ui/screens/settings/backup/BackupScreen.kt` and `BackupPages.kt` (the export row and the
  prompts), `ui/screens/settings/index/BackupIndex.kt` (its search entry),
  `ui/screens/onboarding/OnboardingScreen.kt` and `OnboardingViewModel.kt` (the restore
  prompt), the strings appended to `strings.xml`, and two rows in the test resource
  `store_inventory.tsv` for the two cache files.
- **Upstream PR:** not planned; it is a fork feature unless Bandit wants it offered.
- **Re-apply or drop:** revert its commits. Dropping it leaves plain backups as they were;
  sealed files already made can't be opened without it.

### 12. One video is a hunch, not an interest in each word of its title (#2735)

- **Change:** a weak topic (under 0.10, twice what one video plants) whose only evidence is one
  video watched, with no like, pick or other explicit signal, is a hunch once the viewer is past
  cold start (30 interactions). A hunch no longer counts as confirmed against the probation
  penalty, is no reason for a discovery search, and doesn't make a candidate related in Home's
  diversity pass. Topics the viewer picked, and every topic of a new viewer, keep the old reading.
  `NeuroScoring.isOneVideoHunch` and `NeuroScoring.relatedInterests` hold it. Nothing new is
  stored, so the brain's format doesn't change.
- **Why:** upstream issue #2735. One Minecraft video titled "DOMINATING THIS TOURNAMENT" made
  "tournament" an interest. The engine weighs a word by how rare it is in the viewer's own
  history, so a word seen once weighs more than the subject they watch every day, and chess,
  football and esports tournaments then counted as related and went out as discovery searches.
  `UltraRareWordBenchmarkTest` (fork only) replays it: 60 Minecraft videos, 30 cooking, the one
  tournament video, then 12 ranks of a pool with seven channels for each subject. The first bound
  (0.20, the top of the probation band) also caught the eval suite's real weak tastes (chess at
  0.18, woodworking at 0.12) and made serving repeats worse in run 144, so the bound became twice
  the planting floor.
- **Gain:** a quality fix. Run 147, against `e4d28e7e2` (the commit before it), position-weighted
  shares of the top 20:

  | Measure | Before | After |
  |---|---|---|
  | Off-subject tournaments after the history | 0.216 | 0.000 |
  | Minecraft after the history | 0.512 | 0.722 |
  | Accidental taps on a tournament in 5 days | 5 | 0 |
  | Off-subject tournaments after those days | 0.236 | 0.000 |
  | Chess after six chess videos watched through | 0.138 | 0.138 |

  The last row is the control: a viewer who means it still gets the new subject as fast as
  before. The learning, rejection and music quality floors are unchanged. The serving measures
  moved both ways by under 0.01, and the same baseline commit gives different serving numbers
  from one run to the next, so they are not counted. Cost: its own work is at most 0.14 ms a
  rank once warmed up (`UltraHunchCostBenchmarkTest`, run 158), about 3% of a warmed-up rank. On
  the rank benchmark that warms up for five ranks, the fix side came out slower in every run,
  with the order swapped too (run 160, 0.66x), but after 200 warm-up ranks the two are within
  run noise (0.78x and 0.96x). So the extra cost sits in the first ranks of a fresh JVM, and why
  isn't proven. Time on a phone is unmeasured (`benchmarks.md`, "Rare word fix").
- **Upstream files:** `NeuroScoring.kt` (the two functions, `HUNCH_MAX_SCORE`, `topicScore` made
  internal, the probation check), `NeuroDiscovery.kt` (`hasDiscoveryEvidence`) and
  `FlowNeuroEngine.kt` (the diversity pass's viewer vector, in `rankTraced`), under
  `app/src/main/java/io/github/aedev/flow/data/recommendation/`.
- **Upstream PR:** draft 3, `docs/ultra/upstream-prs/03-rare-word-hunch.md`. Not opened.
- **Re-apply or drop:** commits `2f60afe1c` and `9f6f48528`, and the `NeuroScoring.kt` part of
  `f107a800f` (its `BackupSeal.kt` line belongs to entry 11). Upstream's `topicScore` takes no
  topic map (that came with entry 5), so on upstream two calls drop their last argument; draft 3
  has that port. Dropping the entry brings #2735 back.

### 13. Encrypt backups: automatic backups sealed with a key kept in the Keystore

- **Change:** an "Encrypt backups" switch on the Backup page's Auto backup tab. Turning it on
  asks for a passphrase twice and keeps the Argon2id key derived from it, with its salt and
  cost, sealed with the phone's Keystore; the passphrase itself is wiped and never kept. While
  it is on, the scheduled backup and Back up now write a sealed full backup (entry 11's file:
  the master backup plus the open profile's sign-ins) into the chosen folder as
  `flow_encrypted_backup.flowenc`, whatever type is picked. The passphrase alone opens it on any
  phone. If the key no longer opens on this phone, nothing is written, never a plain file: the
  backup fails and says the passphrase is needed again. Manual exports are unchanged.
- **Why:** the brief asks for scheduled backups of everything, encrypted, that restore on another
  phone, with on-device secrets protected by the Keystore. Bandit said yes to the switch and its
  two stored settings on Dec 12, 2026.
- **Gain:** a feature, not a speed change. Fork CI run 162 (`8acdd7a14`) proved it on an API 34 emulator
  with the real Keystore: the automatic backup sealed 2,982 bytes with the kept key and no passphrase asked, the
  passphrase alone restored it, and with the key lost the backup wrote nothing. `BackupEncryptionTest` passed in
  the same run.
- **Fork files:** `data/backup/BackupEncryption.kt` (the switch and the kept key, in a device
  store of its own, `fork_backup_encryption`, so no backup or sync carries them), with
  `BackupEncryptionTest` and `EncryptBackupsSwitchTest`, and the third phase of
  `scripts/ultra/roundtrip.sh`. Entry 11's `SealedBackups.kt` (`exportToFolderIfOn`),
  `SealedBackupUi.kt` (the dialog) and `BackupSeal.kt` (two sizes made internal).
- **Upstream files:** `notification/AutoBackupWorker.kt` and `data/backup/BackupCoordinator.kt`
  (seal first when the switch is on), `data/local/KeystoreSecretBox.kt` (`sealBytes` and
  `openBytes`), `ui/screens/settings/backup/BackupPages.kt`, `BackupScreen.kt` and
  `BackupViewModel.kt` (the switch, its notice, the fixed type),
  `ui/screens/settings/index/BackupIndex.kt` (its search entry), the strings appended to
  `strings.xml`, two rows in `store_inventory.tsv` (the store and its cache file), and one line in
  `BackupRulesTest`'s install-only list naming the store (Bandit okayed that test edit on Dec 12, 2026).
- **Upstream PR:** not planned; it rides on entry 11, a fork feature.
- **Re-apply or drop:** revert commits `8acdd7a14` and `821757266`, and take `fork_backup_encryption` back out of
  `BackupRulesTest`'s install-only list (added in `f3a267ab5`). Dropping it leaves automatic backups plain
  again; sealed ones already written still open with entry 11 and the passphrase.

### 14. Tags read from WAV files, merged in from omega on Dec 12

- **Change:** omega from `8389e68e7` through `bb0f3d60a`, merged into ultra as one plain merge. A WAV
  file now shows its own title, artist, album, genre, year, track and cover. Media3's WAV extractor
  hands back no metadata and MediaStore titles a WAV by its file name, so the new `WavChunks` walks
  the file's RIFF, RF64 or BW64 chunks, past the audio too, decodes its `id3 ` chunk with Media3's
  own `Id3Decoder`, and maps the `LIST`/`INFO` fields onto the ID3 frames they match (`INAM` as
  `TIT2`, `IART` as `TPE1`, `IPRD` as `TALB`, `IGNR` as `TCON`, `ICRD` as `TDRC`, `ITRK` or `IPRT` as
  `TRCK`). Where a file has both, its ID3 frames win. The library's tag read, its cover lookup and
  the download tag reader each try it first for a WAV. A WAV read before is read once more: its kept
  read carries version 2 (other files keep version 1), and its cover is looked up again under a
  new cache name.
- **Why:** Bandit's Dec 12 report that WAV tags weren't read (an album showed file names, no artist
  and no cover).
- **Merge:** clean. Ultra hadn't changed these files since entry 6.
- **Gain:** a fix, not a speed change. For a file that is neither Matroska nor WAV, the added work
  is a 12-byte header read on the descriptor the Matroska check already opens. Fork CI run 170
  (`bb0f3d60a`) built the APK and passed the unit tests, `WavChunksTest` included. That test runs
  under Robolectric because Media3's `ParsableByteArray` reads `Build.FINGERPRINT` as it loads,
  and that is null on the plain JVM, so every ID3 decode there fails before it starts.
- **Fork files:** `data/video/downloader/tags/WavChunks.kt` and its `WavChunksTest`.
- **Upstream files:** `data/localmedia/LocalEmbeddedTags.kt` (one descriptor for Matroska and WAV,
  the WAV read version), `data/localmedia/LocalCovers.kt` (WAV chunks first, the new cache name)
  and `data/video/downloader/tags/DownloadTagReader.kt` (WAV chunks first).
- **Upstream PR:** a candidate, since upstream main has the same gap (nothing under its local media
  or tag readers handles WAV). Not drafted; it waits with the other PR drafts for Bandit.
- **Re-apply or drop:** as entry 4: take omega again, or revert `d7e902cdc`, `f1ff9baea`,
  `8fe0119d5` and `bb0f3d60a` on ultra to drop it. Dropping it reads each WAV once more, since a
  kept read at version 2 no longer matches version 1.

### 15. Autoplay videos that play sound with no picture, merged in from omega on Dec 12

- **Change:** omega `092253be9`, merged into ultra as one plain merge. The player stage shows the
  thumbnail until a video's first frame is drawn, and two things could leave it up over a video
  that plays:
  - `detachVideoSurface` wiped the first-frame mark whenever any surface was attached, even when
    `SurfaceManager` ignored the call because the holder was stale. A late stale detach (the old
    `PlayerView`'s `onDispose` after a new one attached) then put the thumbnail back for good. Now
    only a detach that takes effect forgets the frame (`MissingPicturePolicy.detachForgetsFrame`).
  - After a gapless advance, a service-layer load or picture being turned back on, the first frame
    could simply never come. A watch now waits for the video to play, then gives its first frame 3
    seconds. Without it, `MissingPicturePolicy.decide` picks a resync (the exact seek the surface
    watchdog already uses) when a video track is selected and the stream isn't SABR, or a reload
    from a fresh extraction at the current position, as a stream denial does, when no video track
    is selected or it plays over SABR. One recovery per video, never when picture is off, paused,
    or the surface is gone, and each logs the video, its tracks and the surface to the autoplay
    diagnostics.
- **Why:** Bandit's Dec 12 report that autoplay sometimes plays the next video with sound and a
  frozen thumbnail until they leave and tap it again. Not reproduced here. Media3 1.11.0's own
  source shows that a gapless stream change does report a first frame again, and that analytics
  stamps it with the video renderer's period, so the mark itself is set for the right video.
- **Merge:** clean.
- **Gain:** a fix, not a speed change. The watch is two waits on flows the player already keeps,
  so it adds no polling.
- **Fork files:** `player/surface/MissingPicturePolicy.kt` and its `MissingPicturePolicyTest`, and
  `.github/scripts/apk-size-report.sh` with its step in `fork-sync.yml`'s APK job, which prints
  where the APK's size goes.
- **Upstream files:** `player/EnhancedPlayerManager.kt` (the detach check, the watch, its three
  arm points and two constants).
- **Upstream PR:** the stale detach is a candidate, since upstream main has the same
  `detachVideoSurface`. Not drafted; it waits with the other PR drafts for Bandit.
- **Re-apply or drop:** take omega again, or revert `092253be9` on ultra to drop it.

### 16. Tap to picture in Stats for nerds, and an APK size report that can't fail a build, merged in from omega on Dec 12

- **Change:** omega `01a80e8a7` and `f784e585f`, merged into ultra as one plain merge.
  - `VideoStartupTrace` keeps the last video's legs (tap to streams, setup, streams ready to first
    frame) beside the message it already logs, and Stats for nerds shows them as a new "Tap to
    picture" line after dropped frames, for the video on screen only. Its Copy button already copies
    every line, so a few copied stats are a measurement of video start on a real phone and network.
  - `apk-size-report.sh` no longer fails on `sort | head` under `pipefail`, every listing pipe ends
    in `|| true`, and its step is `continue-on-error`, so the listing can never skip the APK upload
    again (it did in run 173). With `apkanalyzer` it now splits the code by package, through the
    R8 mapping, and with `aapt2` it counts the resource table's values and string translations.
- **Why:** video speed is next on the brief, and the tap to picture time has to be measured on
  Bandit's phone, since the network is most of it. The size split answers Bandit's question of
  which libraries are worth replacing by hand.
- **Merge:** one conflict in `strings.xml`, where both sides appended at the end; both kept.
- **Gain:** none yet. This measures; nothing is faster.
- **Fork files:** `PlayerStatsStartupLineTest`, and `.github/scripts/apk-size-report.sh` with its
  step in `fork-sync.yml`.
- **Upstream files:** `player/analytics/VideoStartupTrace.kt` (the kept legs),
  `player/stats/PlayerStatsSnapshot.kt` (the line and its format), `player/stats/PlayerStatsReader.kt`
  (reads the legs) and `res/values/strings.xml` (`stats_startup`).
- **Upstream PR:** the Stats for nerds line could be offered upstream later. Not drafted; it waits
  with the other PR drafts for Bandit.
- **Re-apply or drop:** take omega again, or revert `f784e585f` on ultra to drop the line. The size
  report only runs in CI and changes nothing that gets installed.

### 17. Autoplay: take the thumbnail down as soon as frames are drawing, and record each stall, merged in from omega on Dec 12

- **Change:** omega `bf07ebfe0` and `9785c8585`, merged into ultra as one plain merge.
  - Entry 15's watch now looks at 0.4, 1 and 3 seconds after an autoplayed video starts playing,
    not only at 3. If the player is playing, the video track is on, the surface is valid and the
    decoder has drawn at least two frames since playback started, the picture is already there
    under the thumbnail, so the watch marks it and the thumbnail comes down within 0.4 seconds.
    Otherwise it still resyncs or reloads at 3 seconds, as before.
  - Each autoplayed video leaves a report (`AutoplayPictureTrace`): which path it came by
    (gapless, preloaded or loaded), how long the picture took, what the watch did, and the
    decoder's counts over the first 3 seconds (drawn, fed, skipped, dropped, dropped to a
    keyframe, decoder starts). Stats for nerds shows it as a new "Autoplay picture" line, for the
    video on screen only, and its Copy button copies it with the rest.
- **Why:** Bandit (Dec 12) still sees the picture freeze on autoplay; entry 15's net now unfreezes
  it after 3 seconds, and they want no freeze at all. The cause isn't proven yet. If frames are
  drawing under a thumbnail that never got its mark, this fixes it; if not, the counts in one
  pasted line say which of the other causes it is (no frames, or one frame and then a drop to a
  keyframe), so the next change goes at the real cause.
- **Merge:** clean.
- **Gain:** a fix, not a speed change. The checks are three waits inside the watch that already
  ran, so it adds no polling.
- **Fork files:** `player/surface/MissingPicturePolicy.kt` (`pictureIsUp`, `FrameCounts`),
  `player/analytics/AutoplayPictureTrace.kt`, `MissingPictureMarkTest` and
  `PlayerStatsAutoplayLineTest`.
- **Upstream files:** `player/EnhancedPlayerManager.kt` (the watch and its helpers),
  `player/stats/PlayerStatsSnapshot.kt` and `PlayerStatsReader.kt` (the line), and
  `res/values/strings.xml` (`stats_autoplay_picture`).
- **Upstream PR:** waits until the cause is known. Not drafted.
- **Re-apply or drop:** take omega again, or revert `bf07ebfe0` and `9785c8585` on ultra to drop it.

### 18. Downloads: pace YouTube requests and pause the whole queue when YouTube limits, merged in from omega on Dec 12

- **Change:** omega `166b74678`, merged into ultra as one plain merge.
  - A new `YouTubePace` gives the download queue a budget for starting YouTube downloads: a burst
    of 20, then one more every 15 seconds. That keeps a long run (a library sync, hundreds of
    queued songs) under about 260 starts an hour, below the roughly 300 videos an hour yt-dlp's
    wiki gives for a signed-out client.
  - When a download fails because YouTube is limiting the network (the extractor's block is
    `RATE_LIMITED`, `BOT_WALL` or `NETWORK_WALL`, and the video isn't gone), it no longer fails for
    good. It is held, and the whole queue pauses with it: 10 minutes the first time, then 20, 40
    and 60 at most while the limit keeps coming back. After a pause one download goes first as a
    probe; the next one that comes back fine resets the pauses.
  - The row reads "Paused: YouTube is limiting this network", and the notification says the
    downloads paused and resume on their own.
- **Why:** Bandit (Dec 12) hits "YouTube is limiting this network" most during big downloads.
  Each queued download that met the limit walked the whole client ladder (about ten requests)
  and then failed, so a big queue kept hammering YouTube and deepened the limit. This is
  inferred from the code, not measured on a limited network.
- **Merge:** clean.
- **Gain:** a fix, not a speed change. A queue that never meets the limit starts 20 at once as
  before and is then paced; the pacing uses the queue's existing next-check timer, so it adds
  no polling. The numbers come from yt-dlp's published guest figure, not from measurements on
  Flow.
- **Fork files:** `data/video/downloader/work/YouTubePace.kt`, `YouTubePaceTest` and
  `YouTubeLimitDownloadsTest`.
- **Upstream files:** `DownloadStreamResolver.kt` (`ResolveOutcome.YouTubeLimited`),
  `DownloadTransfer.kt`, `DownloadFailure.kt`, `DownloadRunner.kt`, `DownloadQueue.kt` and
  `DownloadWaits.kt` (the pause and the budget), `DownloadNotifier.kt` and
  `ui/components/library/DownloadRows.kt` (the wording), and `res/values/strings.xml`
  (`download_waiting_youtube`, `notification_download_waiting_youtube`).
- **Upstream PR:** a good candidate, since upstream has the same queue. Not drafted; it waits
  with the other PR drafts for Bandit.
- **Re-apply or drop:** take omega again, or revert `166b74678` on ultra to drop it. Nothing is
  stored, so dropping it leaves no data behind.
- **Not changed:** the playback ladder, the visitor identity (rerolling it to dodge a limit would
  be getting around YouTube's limit), and retag or repair lookups, which aren't paced yet.

### 19. The Flow Ultra name, the fork's rules in AGENTS.md, and the README, on Dec 12

- **Change:**
  - The nightly build's launcher name is Flow Ultra and the home header reads FLOW ULTRA
    (`266cd0b59`). Only the nightly build type's resources change; debug and release keep "Flow".
    Locales that translate `app_name_uppercase` still show their own word, as before.
  - `AGENTS.md` opens with "Flow Ultra: this fork's rules (read this first)": the six goals, the
    owner's standing rules, the branches, fork CI, where the rest of the file differs on this
    fork, and rules for PRs sent upstream. Upstream's own text keeps its conventions, with stale
    facts corrected against the code: the Material 3 version (from the Compose BOM),
    `PullToRefreshBox` (7 files), `reorderable` (the queue, playlist detail and others),
    kotlinx.serialization (about 260 files), Glance 1.2.0, the date and time debt counts (5
    `SimpleDateFormat`, 5 `Calendar.getInstance`, about 80 `java.time`), the re2j line removed
    (no longer declared), and three renamed components (`MediaVideoCard`,
    `ArtistDetailComponents`).
  - The root `README.md` is upstream's text again, byte for byte at the merge base `7b24be1b4`.
    The fork's own front page is `.github/README.md`.
  - `.github/HANDOFF.md` and `HANDOFF-local-music.txt` moved to `docs/ultra/history/` with a
    note that they are historical.
- **Why:** Bandit's Flow Ultra brief (Dec 12): the name, the goals recorded where agents read
  them, and a README that says what the fork is without changing upstream's.
- **Merge:** `README.md` now matches upstream, so it merges clean. `AGENTS.md` conflicts wherever
  upstream edits the lines the fact fixes touched; the fork section itself is new lines near the
  top.
- **Gain:** none; documentation and a name.
- **Fork files:** `.github/README.md`, `docs/flow-ultra.md`, `docs/ultra/history/`.
- **Upstream files:** `AGENTS.md`, `app/src/nightly/res/values/strings.xml`.
- **Upstream PR:** the stale fact fixes are a fair doc PR, since upstream's `AGENTS.md` has the
  same lines. Not drafted; it waits with the other PR drafts for Bandit.
- **Re-apply or drop:** on an `AGENTS.md` conflict, take upstream's file, put the fork section
  back from this entry's commit, and check the facts again against the merged code. Revert
  `266cd0b59` to drop the name; the label is only a string, so nothing stored changes.
- **Not changed:** the application ID, the signing key, the version, the launcher icon (new art
  is coming), `CONTRIBUTING.md` and the PR template (kept as upstream's for PRs sent back).

### 20. Flow Next is the default look, on Dec 12

- **Change:** with no stored value, Flow Next is on: `AppearanceDefaults.FLOW_NEXT_UI = true`,
  read by `LocalDataManager.flowNextUi`, the Appearance screen's first value and
  `ThemeSettings`. Before, a missing value meant off. The switch in Settings > Appearance stays.
- **Why:** the Flow Ultra brief makes Flow Next the default look, and the owner confirmed it on
  Dec 12.
- **Merge:** clean; upstream has no Flow Next, so these lines are all the fork's.
- **Gain:** none; a default.
- **What existing installs see:** a phone where nobody touched the switch has no stored value, so
  it changes to Flow Next on its next start. A phone where someone switched it on or off keeps
  that, and so does a restored backup that carries the switch (`docs/decisions/0009`).
  `FlowNextDefaultTest` checks all three.
- **Fork files:** `AppearanceDefaults.kt`, `FlowNextDefaultTest`.
- **Upstream files:** `LocalDataManager.kt`, `AppearanceViewModel.kt`, `ui/startup/ThemeSettings.kt`
  (one line each).
- **Upstream PR:** none; upstream has no Flow Next.
- **Re-apply or drop:** set `AppearanceDefaults.FLOW_NEXT_UI` back to `false`. Phones that never
  touched the switch go back to the old look; nothing stored changes either way.
- **Not changed:** the pref key, what Flow Next draws, and the backup format.

### 21. Twitch and Kick live streams from a link, on Dec 12

- **Change:** sharing or pasting a `twitch.tv/<channel>` or `kick.com/<channel>` link opens a live
  screen that plays the stream with its read-only chat and 7TV, BetterTTV and FrankerFaceZ emotes.
  Nothing is stored. Design, sources and the (unbuilt) login options are in `docs/live-streams.md`.
- **Why:** the owner asked for it on Dec 12, tried test build 183 on their phone (both platforms
  played with chat and emotes) and chose to merge it into `ultra`.
- **Merge:** a plain merge of `live-links`. The upstream lines are small seams, so an upstream
  conflict there is a few lines to put back.
- **Gain:** none; a feature.
- **Fork files:** `data/live/`, `ui/screens/live/`, their tests under `app/src/test/`,
  `docs/live-streams.md`.
- **Upstream files:** `ui/FlowNavigation.kt` (one route line), `ui/IncomingIntents.kt` (three lines
  that send a Twitch or Kick link to the live route), `ui/MediaNavigation.kt` and
  `ui/components/layout/navigation/MediaNavigator.kt` (an `openLiveStream` method with a `false`
  default), `ui/screens/search/SearchResultsBody.kt` (a pasted Twitch or Kick link opens the live
  screen instead of searching), `res/values/strings.xml` (`live_stream_*` strings at the end).
- **Upstream PR:** none drafted. It could go upstream as a self-contained feature if the owner
  wants; upstream may not want third-party streaming sites.
- **Re-apply or drop:** to drop it, remove the five seams and the `live_stream_*` strings and
  delete the fork files; nothing stored changes. To re-apply after a conflict, put the seams back
  from this entry's merge commit.
- **Not changed:** Room, settings, the music player service, downloads and existing tests.

### 22. The owner-selected launcher icons (ULTRA-010), on Dec 13

- **Change:** all 68 launcher mipmap XMLs across `app/src/main/res/mipmap-anydpi-v26/` and
  `app/src/nightly/res/mipmap-anydpi-v26/` now carry the art the owner picked from the two
  proposals in `docs/ultra/icons/`: slots 01–09 and slot 10 from GPT-6.3 Astra (adaptive
  foreground + monochrome + background, slot 10 a standalone Cuscon vector), slots 11–17 from
  GPT-6.2 Original (standalone Cuscon vectors). Slot 14 keeps its speed streak: it is one
  continuous design gesture in the source artwork, not a stray fragment. The Astra layers came
  with 18 new `astra_*_fg/_mono` drawables per source set and `astra_icon_colors.xml`; nothing
  else moved. 17 new `icon_name_astra_*` and `icon_name_ultra_expressive_*` strings are appended
  to the default `strings.xml`.
- **Why:** the owner's Dec 13 decision: Astra for slots 01–09, Astra's Cuscon Orbit for slot 10,
  Original for slots 11–17, with `.IconFlowRed` (now Ultra Orbit) confirmed as the default the
  same way Flow Next is (decision 0009). Geometry check: the chosen Astra adaptive layers reach
  31.94 units from center, inside the 33-unit safe radius; the not-chosen Original nightly
  foreground reaches 34.62.
- **Gain:** none; it is art. Stored selections and the alias list are untouched, so an update
  keeps every user's pick resolving (the `LauncherAliasManifestTest` invariants hold).
- **Upstream files:** the 68 mipmap XMLs above, `app/src/main/res/values/strings.xml` (17
  appended strings). New fork-owned: 36 `astra_*` drawables, `astra_icon_colors.xml`.
- **Upstream PR:** not planned; it is the fork's visual identity.
- **Re-apply or drop:** every replaced mipmap is byte-identical to its source file under
  `docs/ultra/icons/<family>/overlay/`, so re-applying is copying those files again after a
  conflict; the strings are the 17 `icon_name_*` lines after the live-stream plurals. Dropping it
  restores upstream's icons and deletes the `astra_*` files; nothing stored changes. The legacy
  foreground drawables stay referenced by the splash icons and the player artwork either way.
- **Not changed:** the manifest aliases and their order, `AppIcons.kt`, settings storage, the
  splash icons (they keep the legacy art), other locales, and every Kotlin file.
### 23. Lyrics search for device files with no lyrics of their own, on Dec 13

- **Change:** the music service's song change no longer stops at a device file, and neither does a
  manual lyrics refresh. A `local_*` song still shows its own `.lrc` or embedded lyrics first,
  exactly as before; only a file with none falls back to the provider lookup a streamed song gets.
  The service's automatic fallback follows the stream rules (title and artist tags to search by,
  the on-demand `serviceMayFetch` gate) and, like the ahead-fetch, waits for a connection that is
  online and not being saved. The lyrics screen's "Refresh lyrics" runs the same fallback for a
  device file (owner-observed extension: the button no-op'd on a local file), and a refresh
  overrides the on-demand gate, since the user asked, but no other. Streamed songs fetch exactly
  as before, a streamed song's refresh included. Follow-ups on the same branch extended the
  fallback: the lyrics screen's automatic load searches a device file too, behind the same
  on-demand opening a stream's load waits for; ahead-fetching now warms a device file with no
  lyrics of its own, under the same load policy; and the three providers that look lyrics up by
  video id (YouTube, SimpMusic, YouTubeSubtitle) answer a miss at once for a `local_*` id instead
  of spending a network call on an id that names no video. The routing is the new
  `SessionLyricsLoadPolicy`.
- **Why:** a tagged device file holds the title, artist and duration the providers search by, but
  its lyrics ended at the embedded reader — on the service's song change and on the refresh button
  — so a file without lyrics showed none forever (ticket ULTRA-034).
- **Merge:** the change is the local branches of `SessionLyrics.load` and
  `MusicPlayerLyrics.fetch` in upstream files, so an upstream edit to either may conflict; the
  resolution is to keep upstream's stream side and re-take the local branches from this entry.
- **Gain:** none; a fallback.
- **What existing installs see:** a device file with a `.lrc` beside it or embedded lyrics is
  unchanged, refresh included. A file with none but with tags gets searched lyrics —
  automatically for the session's lyrics (lock screen, car) and on a manual refresh for the
  lyrics screen — cached under its `local_*` id like any other song, and never searched offline or
  while data is being saved. A file with no artist tag is not searched. The lyrics screen's
  automatic load now searches the same way, waiting for the same on-demand opening a streamed
  song waits for, and a device file queued next is warmed ahead when it has no lyrics of its
  own, exactly like a streamed song queued next.
- **Fork files:** `service/SessionLyricsLoadPolicy.kt`, `SessionLyricsLoadPolicyTest`,
  `LocalLyricsFollowUpsTest`.
- **Upstream files:** `service/SessionLyrics.kt` (the local branch of `load`; `loadDeviceLyrics`
  became the read half `readDeviceLyrics`), `ui/screens/music/MusicPlayerLyrics.kt` (the local
  branch of `fetch` and `loadDeviceLyrics`; the stream search body became `searchOnline`),
  `service/LyricsFetchAhead.kt` (a device file is fetched ahead when it has no lyrics of its
  own), and the `local_*` guards in `data/lyrics/YouTubeLyricsProvider.kt`,
  `data/lyrics/SimpMusicLyricsProvider.kt` and `data/lyrics/YouTubeSubtitleLyricsProvider.kt`.
- **Upstream PR:** none drafted.
- **Re-apply or drop:** to drop it, restore `load`'s local branch to
  `if (LocalMediaIds.isLocal(videoId)) { if (isEnabled) loadDeviceLyrics(videoId); return }`,
  restore `fetch`'s to `if (LocalMediaIds.isLocal(videoId)) { lyricsJob = scope.launch { loadDeviceLyrics(videoId) }; return }`,
  restore `LyricsFetchAhead`'s local skip and the three provider guards, and delete the policy
  and its tests; nothing stored changes, though lyrics cached for a `local_*` id stay on disk
  unused. To re-apply after a conflict, take this entry's commits.
- **Not changed:** the lyrics panel's layout, Room and settings. The fetch-ahead test gained the
  embedded input its new signature needs; no other existing test changed.

### 24. Live stream pause survives lifecycle and stale resolutions (ULTRA-021), Dec 16

- **Change:** `LiveStreamViewModel` stores user play intent separate from visibility, retries
  gated by a load revision (rechecked after every suspend point, cancellation rethrown), emotes
  guarded by the revision; `LiveStreamVideo` routes play/pause through the ViewModel.
- **Why:** manual pause was overwritten on rotation/background return, and a late stream
  resolution could take over a retried/replaced one.
- **Gain:** correctness fix; no performance claim (JVM tests pass; device acceptance pending).
- **Upstream files:** `ui/screens/live/LiveStreamViewModel.kt`, `LiveStreamVideo.kt`,
  `LiveStreamScreen.kt`.
- **Upstream PR:** none drafted (fork Ultra).
- **Re-apply or drop:** keep intent+revision fields and publish guards; to drop, restore the
  original `setInFront`/`play`/button calls.

### 25. FlowNeuro lock-free discovery and impression snapshot copy (ULTRA-062), Dec 16

- **Change:** rank snapshots deep-copy mutable `ImpressionEntry`; discovery generation runs
  outside `brainMutex` with brain-epoch + project-generation fencing, post-filter cluster
  rotation recomputation and blocked-topic re-filter.
- **Why:** race on shared mutable impression entries; long lock hold blocked learning/rank
  during discovery.
- **Gain:** unmeasured pending phone/benchmark (`scripts/ultra/bench.sh`, trace); correctness
  covered by new tests. Not claimed until measured.
- **Upstream file:** ``data/recommendation/FlowNeuroEngine.kt``.
- **Upstream PR:** none.
- **Re-apply or drop:** keep the snapshot/fence helpers and the merge that copies only
  `recentQueryTokens`/`clusterRotation` into the current brain; drop restores lock-held generation.

### 26. Video engine tokenizer sharing, import reset, dead-code cleanup and language cache (ULTRA-063), Dec 16

- **Change:** `GraphSeedSelector` shares the engine tokenizer instead of a default-English
  private one; `importBrainFromStream` clears session/feature state; caller-less accessors/unused
  params removed; `NeuroClusters` KDoc matches code; language vote switch invalidates feature
  cache and insertion is generation-guarded; reset reports failed store clears.
- **Why:** non-English seed clustering was wrong; imported brain inherited prior session state;
  stale vectors survived language changes.
- **Gain:** correctness only.
- **Upstream files:** `data/recommendation/FlowNeuroEngine.kt`, `NeuroScoring.kt`,
  `NeuroClusters.kt`, `GraphSeedSelector.kt`.
- **Upstream PR:** none.
- **Re-apply or drop:** keep `useTokenizer` sync in `withLanguageProfile`, import clears,
  `invalidateFeatureCache` + `featureCacheGeneration` guard; drop reverts dead-code removals.

### 27. Profile-private creator identity links (ULTRA-054/065), Dec 16-17

- **Change:** new profile-private `CreatorIdentityStore` with evidence ladder (only
  VERIFIED_LINK/USER_LINK merge), immutable UUID group ids independent of member names, load
  collision/duplicate sanitization, follower-aware confidence that never merges; engine wiring +
  store inventory/backup classification. No production consumer yet.
- **Why:** same display names across providers must never merge; legacy member-keyed group ids
  could collide after founder unlink/relink.
- **Gain:** n/a (foundation; wiring held until unlink semantics approved).
- **Upstream files:** `data/recommendation/FlowNeuroEngine.kt`,
  `app/src/test/resources/profiles/store_inventory.tsv`,
  `app/src/test/java/io/github/aedev/flow/data/backup/BackupRulesTest.kt`.
- **Upstream PR:** none.
- **Re-apply or drop:** keep store files + constructor/load/reset hooks and registration rows.

### 28. Per-edition watched intervals and verified-span remaining (ULTRA-058), Dec 16

- **Change:** new `WatchIntervals` algebra + `SpanMaps.remaining` (verified-only, strict audio
  edition equality, clipping, insertion offsets) and `WatchIntervalStore` with serialized
  commit/rollback; engine interval APIs and reset clear; store registration.
- **Why:** "only what I missed" needs which minutes were watched; scalar percent cannot map
  edits; cautious mapping never auto-hides unverified material.
- **Gain:** correctness only; player wiring is a follow-up.
- **Upstream files:** `data/recommendation/FlowNeuroEngine.kt`, `store_inventory.tsv`,
  `BackupRulesTest.kt`.
- **Upstream PR:** none.
- **Re-apply or drop:** keep `recordWatchedInterval`/`remainingIntervals`, clearAll on reset and
  registration rows.

### 29. Temporary project seam on the Deep Flow pattern (ULTRA-053), Dec 16-17

- **Change:** start/archive/promote project lifecycle with full live-state snapshot restore
  (brain/IDF/docs/impressions/watch history/tokenizer/session), deferred side-store writes
  flushed on promote/dropped on archive, save-before-clear durability, explicit rejections
  carried over, generation fence.
- **Why:** temporary research should not permanently teach; owner chose the Deep Flow pattern.
- **Gain:** n/a. Debounced/flush saves skip the brain while a project is active; only explicit
  archive/promote saves persist it (ULTRA-068, `c10b5b63`).
- **Upstream file:** `data/recommendation/FlowNeuroEngine.kt`.
- **Upstream PR:** none.
- **Re-apply or drop:** keep project state/snapshot helpers and guards in interaction/search/
  co-watch paths; drop restores original guards.

### 30. Pure evening planner (ULTRA-056) and format coordinator/queue (ULTRA-059), Dec 16-17

- **Change:** pure `EveningPlanner` (gap-aware earliest-fit with backfill, fixed-live handling,
  validation, honest shortfall/trim reporting); `UniversalCoordinator` preset-quota slate
  selection with calibrated satisfaction and transitive refill; `UniversalQueue` occurrence
  model preserving manual duplicates and expired manual visibility. No UI/live callers yet.
- **Why:** owner-approved planner core and anti-flood quota design; measured flood simulation
  showed volume-merged slates give cinema <2% of slots.
- **Gain:** unmeasured on device; synthetic fixtures only.
- **Upstream files:** none (new files in fork-only paths); tests only.
- **Upstream PR:** none.
- **Re-apply or drop:** whole files; drop deletes planner/coordinator/queue files and tests.

### 31. Wikidata CC0 catalog client (ULTRA-051) and Home shadow comparison adapter (ULTRA-059), Dec 16-17

- **Change:** `WikidataCatalog` CC0 SPARQL client (IMDb id -> QID + Rotten Tomatoes score,
  bounded cache with negative-hit wrapper, validated ids, cancellation rethrow, live-verified
  query shape). New pure `HomeShadowComparison` aggregate-only shadow adapter (same-inventory
  observed-share and equal-share presets, exclusions/pins, no IDs in output); wired read-only
  in `HomeFeedLoader` only when snapshot recording is on and the page is not held back
  (ULTRA-066, `8396ce0f7`), no live selection change.
- **Why:** first catalog source per provider permissions matrix; shadow test approved before any
  live mixed-format ranking.
- **Gain:** n/a; no network/product use yet.
- **Upstream files:** none in this entry (new fork-only files); see entry 26 for `NeuroScoring`.
- **Upstream PR:** none.
- **Re-apply or drop:** delete the two files and tests to drop.

### 32. Collapse overlapping exposure penalties to one strongest multiplier (ULTRA-069), Dec 17

- **Change:** `NeuroScoring.calculateRepetitionPenalty` returns the minimum of impression
  fatigue, feed-history recovery, implicit disinterest, watched penalty and Shorts re-seen
  penalty; `scoreCandidate` applies it once. `calculateFreshness` keeps session topic fatigue and
  binge novelty; `calculateImpressionPenalty` extracted; `NeuroEval.selfSuppression` uses the
  strongest of feed/implicit. Tests: new `NeuroRepetitionPenaltyTest`.
- **Why:** owner decision 2026-12-17 — a shown/watched video was multiplied by 3–4 layers
  (e.g. 0.05 impression x 0.92 feed x 0.10 implicit x 0.30 watched), collapsing scores far
  below any single signal's intended floor. Seen gate remains upstream.
- **Gain:** fewer over-suppressed repeats; no device benchmark claim yet.
- **Upstream files:** `data/recommendation/NeuroScoring.kt`, test `eval/NeuroEval.kt`.
- **Upstream PR:** none.
- **Re-apply or drop:** keep `calculateRepetitionPenalty` and single multiply; drop restores
  separate freshness impression and watched/feed/implicit/Shorts multipliers.

### 33. Catalog-only rows are non-playable and excluded (ULTRA-070), Dec 17

- **Change:** `Video.isCatalogOnly` (default false, Gson-safe) + computed `isPlayable`; excluded
  from Home pools/reels/fresh/missing-lengths, graph candidates, seed inputs, preview eligibility,
  shadow eligibility, related/autoplay policy and `FlowNeuroEngine.rank`. New
  `CatalogOnlyEligibilityTest`. Owner-run device check guide `docs/ultra/device-checks-21-62.md`
  and helper `scripts/ultra/device_checks_21_62.sh` are fork-only files.
- **Why:** owner decision 2026-12-17 — catalog metadata/rating rows without playable media must
  enrich metadata only and never appear as suggestions until verified playable.
- **Gain:** correctness/eligibility guard; no producer sets the flag yet (Wikidata ratings stay
  enrichment only; API ingestion will need to set it when catalog-only rows are accepted).
- **Upstream files:** `data/model/Models.kt`, `data/recommendation/FlowNeuroEngine.kt`,
  `player/PlayerRelatedVideosPolicy.kt`, `ui/screens/home/{HomeFeedFilters,HomeFeedAssembly,HomeFeedSources,HomePreviewEffects,HomeShadowComparison}.kt`.
- **Upstream PR:** none.
- **Re-apply or drop:** keep flag, exclusions and tests; drop removes flag and filters.

### 34. Home shadow always-on diagnostics + personal coordinator trial (ULTRA-059), Dec 17

- **Change:** read-only background shadow comparison now runs on settled Home loads without
  requiring snapshot recording; report adds aggregate-only `liveFormatInventory`,
  `changedSlotsAtK`, per-format retention and `summaryLine` logging (no ids/titles/impressions/
  network/persistence). New `homeCoordinatorTrial` preference (default false) with Diagnostics
  switch and strings; when explicitly enabled, Home applies a pure observed-format
  `HomeShadowComparison.trialOrder` slate from the already-fetched inventory; default live ranking
  and snapshot-recording defaults are unchanged. Tests: expanded `HomeShadowComparisonTest`.
- **Why:** owner asked for background shadow plus a personal opt-in trial toggle; default live
  ranking must stay unchanged and shadow must not create impressions, requests or recordings.
- **Upstream files:** `data/local/PlayerPreferences.kt`,
  `ui/screens/home/{HomeFeedLoader,HomeShadowComparison}.kt`,
  `ui/screens/settings/diagnostics/{DiagnosticsScreen,DiagnosticsViewModel}.kt`,
  `ui/screens/settings/index/DiagnosticsIndex.kt`, `res/values/strings.xml`.
- **Upstream PR:** none. **Re-apply or drop:** keep prefs/toggle/trialOrder/shadow logging; drop
  reverts to trace-only shadow and removes switch.

### 35. Video-owned portable archive v1 row contract, fixtures, consent/tombstones (ULTRA-061), Dec 17

- **Change:** new fork-only pure contract `data/backup/portable/video/VideoPortableContract.kt`
  (serializable video domain rows, validators for identity/intent/history/progress/intervals/
  deletions/learning, suppressible VERIFIED-span selection, consent-off restore decision,
  tombstone precedence) plus six synthetic JSONL fixtures and `VideoPortableContractTest`.
  No production archive writer or restore; Music owns `PortableManifest.kt`; scoped interface
  notes exchanged in `/home/bandit/scratch/opencode/flow-joint-61/VIDEO.md`/`MUSIC.md`.
- **Why:** joint portable-archive contract with Music; video owns edition progress, interval
  uncertainty, consent-off and tombstones; destination consent wins and backup never enables
  history/learning/sync.
- **Upstream files:** none (new package/test resources; common manifest untouched).
- **Upstream PR:** none. **Re-apply or drop:** keep new contract/fixtures/tests; drop removes package
  and resources.

### 36. Wikidata catalog metadata quality: scored rows, score normalization, bounded LRU (ULTRA-051), Dec 17

- **Change:** `WikidataCatalog` queries `LIMIT 20`, selects a valid scored binding deterministically
  (highest valid score then lowest QID), normalizes/validates percentage scores (0..100, whitespace
  tolerated, invalid treated unknown), validates QIDs (`Q1...`), and replaces clear-all cache with a
  bounded access-order LRU (constructor `maxCacheEntries` for tests; negative hits cached, failed
  fetches retried). Added `catalog/` test fixtures + `WikidataCatalogQualityTest`.
- **Why:** first row/score could be blank or malformed and clear-all dropped unrelated cache entries;
  metadata quality should be deterministic and bounded without extra provider calls.
- **Upstream files:** `data/catalog/WikidataCatalog.kt`; test/resources only otherwise.
- **Upstream PR:** none. **Re-apply or drop:** keep parser normalization/LRU/query limit; drop
  restores first-binding parser and clear-on-cap cache.

### 37. Music discovery from imported history: forgotten obsessions and Surprise me (ULTRA-071), Dec 18

- **Change:** `MusicBrain` gains a device-local bounded `trackHistory` summary (play count, first/last
  play, 7-day burst) persisted in `flow_music_brain_v1.json` with backward-compatible defaults;
  import learning (`HistoryLearning.knownTracks`/`tracks`) carries summaries into
  `MusicBrainImport.addTracks`, ledger `ImportTrackPayload` and `LedgerReplay` so replay/removal
  rebuilds them, while existing imports without summaries fall back to the latest `trackPlays`
  ring. Preserves Ultra `MusicTrackMeta.album/albumId/year` in import and backfill metadata. New
  pure `MusicBrainDiscovery` (forgotten obsessions + weighted surprise pick), engine APIs, Music
  home shelf/button, hidden-artist filtering, source labels, strings and tests. History-only or
  undated entries keep truthful summaries without inventing ring timestamps; metadata is only kept
  for tracks with a non-empty play ring (load, add, merge, prune and serialize all enforce this), so the
  music-brain diagnostic `trackMeta ⊆ trackPlays` invariant holds after imports, replay, pruning
  and missing dates. The Surprise me callback is optional so the original home-feed key test still
  compiles and no dead button renders when a caller omits it. No Room schema, player or storage
  changes.
- **Why:** let imported listening history surface dormant heavily replayed tracks and an
  unexpected resident song without reimporting existing Last.fm/Takeout data; removal and
  replacement go through the existing ledger generation replay so stale history cannot survive.
- **Gain:** correctness only; ranking paths and benchmarks are unchanged (no new ranking signal).
- **Upstream files:** `data/recommendation/music/MusicBrainModels.kt`,
  `MusicBrainStorage.kt`, `MusicBrainImport.kt`, `MusicBrainLearn.kt`, `MusicBrainEngine.kt`,
  `MusicBrainBackfill.kt`, `MusicBrainDiscovery.kt`, `LedgerReplay.kt`,
  `data/scrobble/history/HistoryLearning.kt`, `ImportLedgerPayload.kt`,
  `ListeningHistoryImport.kt`, `sync/mapping/MusicBrainMapper.kt`,
  `ui/components/music/section/{MusicHomeFeed,MusicHomeSections,MusicHomeShelf}.kt`,
  `ui/screens/music/{EnhancedMusicScreen,MusicSourceLabel,MusicUiStateNormalization,MusicViewModel}.kt`,
  `res/values/strings.xml`; tests only otherwise.
- **Upstream PR:** none. **Re-apply or drop:** keep summaries, fallback, discovery selectors and UI;
  drop removes the fields/payload columns and the two shelves while keeping the metadata fixes.

### 38. Movies, Anime, TV series, Live TV and Sports browse prototype (ULTRA-075), Dec 18

- **Change:** adds a Video browse route reachable from Home and Library top-bar actions with MD3
  Flow Next category chips for all five categories. Movies uses the existing YouTube search
  `MOVIES` filter; Anime and TV series use existing video search; Live TV and Sports reuse the
  existing Explore LIVE and SPORTS shelves. A combined catalog provider prepends approved named
  AnantPlay picks before generic YouTube results and keeps those picks visible with an explicit
  generic-failure notice when search or Explore fails. Approved picks are served from a static
  bounded recipe catalog (`AnantPlayVideoCatalogProvider`): original non-WebView provider picks
  for VersusMedia's `David` short film, Ultimedia's public news clip, Red Bull TV programs and
  BC One replay, and RetroStrange's public live channel, plus verified official YouTube full
  episodes, films, live streams and sports replays as clearly labelled alternatives. Rows show
  explicit source, origin, format, availability and campaign-limit/dynamic-live notes; unavailable
  metadata-only rows expose no playback target. Direct-HLS recipe playback extends the existing
  live owner (`LiveStreamViewModel` with `LiveStreamScreen`/`LiveStreamVideo`): Video Browse takes
  an optional production `onRecipePlay` callback that navigates to a transient typed
  `live/recipe/<recipeId>/<kind>/<category>/<targetId>` route carrying only catalog references.
  Tapping resolves the approved recipe on demand through `VideoRecipeResolver`; playback uses
  `strictRecipePlaybackDataSourceFactory` for every manifest, child playlist, key and segment and
  never falls back to the generic HTTP data source or Twitch/Kick sources. Callers that omit the
  callback keep legacy non-clickable recipe rows with their honest source status and a separate
  visible unavailable cue. Recipe playback keeps manual pause intent, lifecycle foregrounding,
  cancellation/revision isolation, audio focus, video dismissal and `onCleared` release, hides
  chat for recipes, labels live/VOD/short film/short clip/replay honestly and shows unavailable or
  failed states explicitly. No separate player, media-session owner or lab adoption is added.
  Media search also wires the existing `RedBullCatalogDiscovery` lazily: a successful discovery
  is cached and fetched at most once, only after an explicit non-blank query or category search
  (never on Home or per keystroke); static recipe results stay intact on failure and only verified
  playable discovered records merge without duplicates while preserving live/replay labels.
  Only verified playable records matched by exact stable slug and provider content ID are exposed,
  and tapping a discovered item carries a typed expected content ID through the transient route
  so the existing live owner revalidates slug, content ID, playability and manifest identity on
  tap before using the strict playback factory. Static Red Bull picks keep the existing static
  route and resolver path. The approved recipe resolver remains in `data/video/browse/` together
  with provider-specific strict request policy for public-page fetches and a Media3
  `OkHttpDataSource` factory for the existing approved playback owner: exact HTTPS hosts and
  port, no userinfo, no cross-provider hosts, redirects (including SSL redirects) disabled and
  rejected, no cache, cookies, authenticators or logging of resolved URLs. Red Bull playback keeps
  `play.redbull.com` host-only and adds only the observed provider-operated `cs.liiift.io`
  `/v1/RBMN/pd/playout/` and `rbmn-live.akamaized.net` `/hls/live/` origins for nested HLS
  playlists, init maps and media segments. Resolution validates the recipe ID, input
  type/category and safe/fixed catalog ID before any fetch. Official YouTube video/playlist picks
  still open through Flow's existing native player. New `data/video/browse/` holds typed
  provider/recipe inputs, catalog mapping, YouTube, AnantPlay and combined providers, pure recipe
  parsers, the resolver, transient typed playback request and request policy; new
  `ui/screens/video/` holds browse UI/state only. No WebView, scripts, credential/token flows,
  arbitrary hosts, player architecture changes, logging, persistence, schema or locale changes.
  Ten additional recovered public native sources (`NativeVideoProviderRegistry`: UbuWeb, DVIDS,
  NFAJ, Cinemata, ARTE, OK.ru, TokyVideo, B98.TV, Eastern European Movies and The Old Timey
  Computer Show) are wired into the same search and live owner. `NativeProviderCatalogDiscovery`
  fetches each provider catalog lazily and at most once per search/category session after an
  explicit non-blank query, caches successful snapshots, keeps partial results with a retryable
  failure notice, and never fetches per keystroke or from Home. Search merges only unseen catalog
  keys over the static recipe catalog, preserves availability/format labels and exposes
  rights-review providers (Eastern European Movies) as metadata-only/unavailable with no playback
  target. Native items carry only typed layer/provider IDs in the transient route with a verified
  expected content ID; taps revalidate the ID against a fresh provider catalog before
  `NativeVideoProviderRegistry` re-derives the stream on demand. Every page and nested HLS/MP4/TS
  subresource passes the provider-specific strict HTTPS host/path allowlist with no redirects,
  cookies, proxy or ambient credentials; verified format selects `APPLICATION_M3U8` for HLS or
  `VIDEO_MP4` for progressive MP4 through the existing Media3 playback owner. OK.ru anonymous
  page fetches that hit a login redirect surface an explicit sign-in-unsupported failure, and
  rights-review providers surface an explicit metadata-only failure without any network request.
  Existing public recipe picks and Red Bull discovery keep their prior paths.
- **Why:** turn the browse prototype into working typed non-WebView catalog picks while keeping
  truthfulness about original providers versus official alternatives, bounded public inputs and
  existing player ownership. Recipe playback now reuses the existing live owner with a strict
  host-constrained data source and session-free typed route.
- **Gain:** discoverable browse entry, named provider picks available even when generic search or
  Explore fails, fully functional official native picks, and owner-approved typed recipe HLS
  playback for the six catalog entries without keys, URLs in routes/logs/persistence or a new
  player owner. No performance claim.
- **Upstream files:** new `data/video/browse/` and `ui/screens/video/` sources/tests,
  `di/VideoBrowseModule.kt`; touched `ui/FlowNavigation.kt`, `ui/screens/home/HomeScreen.kt`,
  `ui/screens/library/LibraryScreen.kt`, `ui/screens/live/LiveStreamRoute.kt`,
  `ui/screens/live/LiveStreamViewModel.kt`, `ui/screens/live/LiveStreamScreen.kt`,
  `ui/screens/live/LiveStreamVideo.kt`, `ui/screens/live/LiveRecipeLabels.kt`,
  `res/values/strings.xml`, `docs/ultra/divergence-log.md`.
- **Upstream PR:** none. **Re-apply or drop:** keep provider boundary, recipe catalog, strict
  resolver/request policy, browse UI and the transient live recipe path; drop removes the
  route/actions, recipe route and packages without changing existing tabs, Explore policy or the
  main player.

### 39. Native failed-provider handling for OK.ru and B98 (ULTRA-075), Dec 19

- **Change:** B98 playback policy now accepts the real bounded two-segment `www.b98.tv` MP4 paths
  used by series folders (for example `/scooby-doo-where-are-you/mystery-mask-mix-up.mp4`),
  keeping exact host, HTTPS, no query, `.mp4` suffix and the existing `/video/` page allowlist.
  The OK.ru strict fetcher classifies a 3xx response whose `Location` resolves to a VK login host
  as login-required without following it, headers or cookies, and maps that failure through the
  existing refused/login-required path. Native recipe startup now has a 12 second coroutine
  deadline, and the strict native page fetcher offers a cancellable enqueue-backed suspended
  fetch used by the OK.ru and B98 adapters so cancellation and timeout release the waiting
  request and stale results are discarded by the existing revision guard. OK.ru manifest
  extraction scans bounded windows around `hlsManifestUrl` markers instead of unescaping and
  regex-matching the entire page, so a large video page cannot block the cancellation deadline.
  Recipe loading shows the cached title, format and Back action instead of only a spinner, and
  recipe player errors only publish while a recipe is ready so a stale player callback cannot
  overwrite a newer loading or failure state. Existing tests, rights gates, metadata-only EEM
  behavior, hosts, credentials and redirect rules are unchanged; only new tests are added.
- **Why:** tapping OK.ru could remain on a bare loading screen beyond the failover deadline, and
  the real public B98 Mystery Mask Mix-Up route was rejected as an invalid response even though
  it is a supported public MP4 on the already-approved host.
- **Gain:** failed OK.ru starts reach an explicit login-required, network or playback failure
  with the selected title, Retry and Back within the deadline, and supported B98 series-folder
  MP4s resolve as provider VOD without opening the host allowlist. No performance claim.
- **Upstream files:** `data/video/browse/{B98NativeAdapter,OkRuNativeAdapter,NativeProviderAdapterSupport,NativeProviderCatalogDiscovery,NativeProviderRequestPolicy,VideoRecipeRequestPolicy,VideoRecipeResolver}.kt`,
  `ui/screens/live/{LiveStreamViewModel,LiveStreamScreen}.kt`, new tests only,
  `docs/ultra/divergence-log.md`.
- **Upstream PR:** none. **Re-apply or drop:** keep bounded B98 path shape, login-redirect
  classification, cancelled native startup deadline and visible loading/failure actions; drop
  restores the previous spinner-only loading and rejects real B98 series-folder MP4s.

### 40. Watch Later "Pick for me" (Dec 17)

- **Change:** new pure `WatchLaterPick.kt` chooses a random saved video that is playable
  (catalog-only excluded), not upcoming/scheduled/members-only, and has playable length; it prefers
  videos not marked watched by existing progress evidence and avoids the immediately previous pick
  when another candidate exists. `PlaylistDetailScreen` adds a Watch Later-only tonal button under
  Play all/Shuffle (`PlaylistDetailHeader.kt`, `PlaylistHeaderStateMapping.kt`), using the existing
  `LocalVideoWatchProgress` evidence and opening the chosen video through the existing playlist play
  route; in-memory previous id only. Adds English `watch_later_pick_for_me` and
  `watch_later_pick_none` strings and `WatchLaterPickTest`. No network, tracking, database,
  preference, player or default-feed changes.
- **Why:** owner-requested small Watch Later feature to choose something saved to watch now.
- **Gain:** UX only; O(n) local selection on tap, no background work or measured perf claim.
- **Upstream files:** `ui/screens/playlists/PlaylistDetailScreen.kt`,
  `ui/components/library/PlaylistDetailHeader.kt`, `res/values/strings.xml`; new
  `ui/screens/playlists/WatchLaterPick.kt`; test only otherwise.
- **Upstream PR:** none. **Re-apply or drop:** keep selector/button/action and tests; drop removes
  `WatchLaterPick.kt`, header button, strings and test, restoring the screen/header unchanged.

### 41. Film controls, fullscreen and sticky system pauses for browse picks (Duet polish), Dec 23

- **Change:** recipes that are not live (films, replays, short films and clips from Video browse)
  get a bottom seek row (elapsed, `MediaSeekBar` with buffered progress, length), back/forward
  ten-second skips beside play/pause, a fullscreen button that locks landscape, and a landscape
  layout that gives the picture the whole screen with the system bars hidden; Back leaves
  fullscreen first. `LiveStreamViewModel` gains `skipBy`/`seekTo` (non-live, seekable only),
  restarts an ended film on Play, keeps the last position of a failed film so Retry resumes there
  (live still rejoins the edge), and treats a pause the player makes for unplugged headphones or
  permanent focus loss as the viewer's pause, so returning to the screen no longer restarts sound
  from the speaker (D1 finding F4; applies to Twitch/Kick too). The picture keeps the screen awake
  only while it is meant to play, not while paused, failed or ended. Pure rules live in
  `LivePlaybackPolicy` with `LivePlaybackPolicyTest`; the recipe layout moved from
  `LiveStreamScreen` into `LiveRecipeContent`, controls into `LiveRecipeTransport`.
- **Why:** Movies, TV and Anime picks played with no way to seek, a paused film kept the phone
  awake, a network blip sent a feature film back to 0:00, and landscape wasted a third of the
  screen on a header.
- **Gain:** UX and battery only; the position ticker runs only while the seek row is shown and the
  film plays. No player owner, data source, host, schema or preference changes.
- **Upstream files:** `ui/screens/live/{LiveStreamViewModel,LiveStreamScreen,LiveStreamVideo}.kt`,
  new `LivePlaybackPolicy.kt`, `LiveRecipeContent.kt`, `LiveRecipeTransport.kt`,
  `res/values/strings.xml`; new test only otherwise.
- **Upstream PR:** none. **Re-apply or drop:** keep the policy and controls; drop restores the
  play/pause-only overlay, the unconditional `keepScreenOn` and the landscape side column.

### 42. Video browse: searching state, fresh scroll per category, no silent taps (Duet polish), Dec 23

- **Change:** `VideoBrowseUiState.searchLoadingMore` is true while Red Bull or native provider
  catalogs are still being fetched for a search; the search body shows a thin progress bar over
  the instant matches, and "Searching more sources…" instead of "No matches" while nothing has
  matched yet. Each category gets its own list state, so switching from a scrolled Movies list to
  Anime starts at the top. A tap on a pick whose verified record is gone (the browse screen's
  `prepareRecipePlayback` returns null) now shows a snackbar instead of doing nothing.
- **Why:** typing a title showed "No matches in Media" and then the title appeared seconds later;
  categories opened halfway down; dead taps read as a frozen screen.
- **Gain:** UX only. No new fetches, hosts, caching or schema.
- **Upstream files:** `ui/screens/video/{VideoBrowseViewModel,VideoBrowseScreen,VideoBrowseSearch}.kt`,
  `res/values/strings.xml`.
- **Upstream PR:** none. **Re-apply or drop:** keep; drop restores the immediate empty state, the
  shared scroll position and the silent no-op tap.

### 43. Live chat retries and quiet automatic recovery (Duet polish, D1 rows 21 and 23, Q4 and Q5 picks), Dec 23

- **Change:** `LiveChatReader` retries through a new `ChatRetry`: waits still grow 2 to 30 seconds
  while failures run together, but start over at 2 seconds once a connection gets through (before,
  the attempt count never reset, so every drop after an evening of healthy chat waited 30 seconds).
  A Kick handshake Flow does not recognise (`ChatHandshakeUnknown`) is tried three times in a row,
  then the pane says chat is unavailable instead of reconnecting forever; a Kick channel with no
  chat room says so at once instead of sitting on "connecting". On a playlist error the live page's
  automatic re-lookup keeps the picture and chat mounted (`start(keepScreen = true)`), and the chat
  collector ignores a fresh lookup of the same channel, so lines and scroll survive the hiccup.
- **Why:** D1 review rows 21 and 23 and acceptance cases C4, C7 and V14; owner questions Q4 and Q5
  were open, and these are the reviewer's stated picks.
- **Gain:** fewer 30 second chat gaps, no endless "reconnecting", no full-page spinner flash. No
  hosts, sockets, preferences or schema change.
- **Upstream files:** `data/live/LiveChatReader.kt`, `ui/screens/live/LiveStreamViewModel.kt`; new
  test `ChatRetryTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep; drop restores the never-resetting backoff, the
  endless Kick handshake retry and the spinner on every automatic retry.

### 44. Library reads that fail keep the last good library, and equal re-reads still publish (ULTRA-027, ULTRA-028), Dec 23

- **Change:** `LocalMediaStore.query` throws an `IOException` when MediaStore hands back no cursor,
  instead of reading that as an empty device. When a later read fails, `LocalLibraryLoader` publishes
  the last good read's files marked failed, so the screen still offers Retry (upstream's own test
  expects the failure shown) while the radio, stations and search keep the device's songs. The loader also tracks the read it last published by identity
  (`publish()`), because a `StateFlow` keeps its old object when the new one is equal, and a re-read
  equal to the last one still has to hand its finished tag reads on.
- **Why:** relay tickets ULTRA-028 (a busy MediaStore blanked the library and wiped the tag cache)
  and ULTRA-027 (an equal re-read dropped its tags).
- **Gain:** no empty device for radio and stations after a busy moment, tag reads kept. No schema,
  preference or key change.
- **Upstream files:** `data/localmedia/LocalMediaStore.kt`, `data/localmedia/LocalLibraryLoader.kt`;
  new tests `LocalMediaStoreNoCursorTest`, `LocalLibraryKeepsGoodReadTest`, `LocalLibraryEqualReadTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep; drop brings back the blank library on a null cursor.

### 45. SponsorBlock's anonymous id is made in one transaction (ULTRA-001), Dec 23

- **Change:** `getOrCreateSbUserId` reads and writes the id inside one `playerPreferencesDataStore.edit`,
  so two first reads at once can't each make their own id; the id itself comes from a new
  `newSponsorBlockUserId()` in `data/local/SponsorBlockUserId.kt`.
- **Why:** relay ticket ULTRA-001. Same preference key, same id format, so an existing id is kept.
- **Gain:** one stable SponsorBlock id per install. `PlayerPreferences.kt` shrinks by four lines.
- **Upstream files:** `data/local/PlayerPreferences.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep; drop brings back the read-then-write race.

### 46. Library music search looks through the chosen source (ULTRA-020), Dec 23

- **Change:** the music tab's search answers for the source the viewer picked. `LocalMediaViewModel.searchState`
  is now a `LocalSourceSearch` built by `localSourceSearches` (new `LocalSourceSearch.kt`): Device
  searches the device library as before, Downloads matches only Flow's downloads, and Mixed shows the
  device's grouped results with the matching downloads after them under Downloads
  (`LocalDownloadSearchRows.kt`), each row played and liked by the video id it was downloaded under.
  A source switch mid-query searches again; results for another source never stay on screen.
  `LocalMediaContent` passes the download play, long-press and like actions through.
- **Why:** relay ticket ULTRA-020, contract ratified on the ticket Dec 13: before, every source
  searched the device library, so a download listed under Downloads could not be found and device
  songs turned up there instead.
- **Gain:** search finds what the list shows. Typing still never rebuilds the whole state. No schema,
  preference or key change; `data/localmedia/LocalMusicSearch.kt` is unchanged.
- **Upstream files:** `ui/screens/library/LocalMediaViewModel.kt`, `ui/screens/library/LocalMediaContent.kt`;
  fork files `LocalMusicLibraryContent.kt`, new `LocalSourceSearch.kt` and `LocalDownloadSearchRows.kt`;
  new test `LocalSourceSearchTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep; drop makes every source search the device again.

### 47. Surprise me never sticks after a failed pick (Duet polish), Dec 23

- **Change:** the Music tab's Surprise me clears its busy flag in a `finally` and reads a failed pick
  as nothing to surprise with (the usual snackbar), instead of leaving the button dead for the rest
  of the screen's life or crashing on an uncaught exception.
- **Why:** found while reviewing the music discovery branch.
- **Gain:** the button always works again. No data change.
- **Upstream files:** `ui/screens/music/EnhancedMusicScreen.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 48. YouTube live chat starts over after a run of failed polls (Duet polish, D1 C-D), Dec 23

- **Change:** `LiveChatController`'s drip loop no longer ends for good after six failed polls in a row.
  It waits (10, then 20, then 30 seconds), fetches a fresh chat position and goes on, showing only the
  latest few messages it missed; after three fresh starts that still fail, or when YouTube has no chat
  to give, it stops as before.
- **Why:** D1 review, non-blocking row C-D: a short network drop froze YouTube chat for the rest of the
  stream unless the viewer closed and reopened the panel.
- **Gain:** chat comes back on its own after a hiccup. Polling still runs only while the panel shows.
- **Upstream files:** `ui/screens/player/LiveChatController.kt`; new test `LiveChatReseedTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 49. YouTube live chat drops what moderators take down (Duet polish, D1 review), Dec 23

- **Change:** `GetLiveChatResponse` reads YouTube's moderation actions (a message marked deleted or
  removed, every message of a viewer timed out or banned) and each message's sender channel;
  `LiveChatRepository.livePageOf` hands them on in `LiveChatPage.removedIds` and `removedAuthors`, and
  `LiveChatController` takes those messages out of the chat, shown or still to drip in.
- **Why:** D1 review, non-blocking row: Flow showed spam and slurs moderators had already removed.
- **Gain:** the chat matches what YouTube shows. New fields all default, so older payloads parse as before.
- **Upstream files:** `innertube/models/response/GetLiveChatResponse.kt`, `data/model/LiveChatMessage.kt`,
  `data/repository/LiveChatRepository.kt`, `ui/screens/player/LiveChatController.kt`; new test
  `LiveChatModerationTest`, case in `LiveChatReseedTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 50. Autoplay's frozen picture is fixed at 2 s instead of 3 s (Duet polish), Dec 23

- **Change:** the missing-picture watch (entry 17) checks at 0.4, 1 and 2 seconds after an autoplayed
  video starts playing, not 0.4, 1 and 3, so a video playing sound behind a frozen thumbnail gets its
  resync or reload at 2 s. The Autoplay picture line in Stats for nerds names the window its decoder
  counts cover (`Evidence.windowMs`), "first 2 s" now. A first try at 1.5 s sat too close to the
  surface's own 1.2 s resync and a slow decoder's first frame, so a review moved it to 2 s. `EnhancedPlayerManager.kt` stays at 4,176 lines.
- **Why:** the owner, Dec 12: the freeze "resolves in 3 seconds" with the watch, "but I wish we could make
  it not freeze at all". A freeze that always ends at the recovery is a stuck picture, not a slow one, and
  a re-attached surface already counts as stuck after 1.2 s.
- **Gain:** a third off the frozen time. A first frame slower than 2 s now gets a resync it may not
  have needed, which costs a short hitch.
- **Upstream files:** `player/EnhancedPlayerManager.kt` (one constant, the evidence builder),
  `player/stats/PlayerStatsSnapshot.kt`; new test `PlayerStatsAutoplayWindowTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep; drop restores the 3 s wait.

### 51. Radio reasons stay put through the Song/Video switch; Up next drops its time left on repeat (Duet polish), Dec 23

- **Change:** `EnhancedMusicPlayerManager.replaceQueueTrack` gained `keepReason` (default false), which the
  Song/Video switch (`MusicVideoSwitch`) passes, so a radio song keeps its "why this is playing" line and its
  copy-switch lane when it becomes its video and back. Up next's header (`QueueHeader`, `NowPlayingSlotContent`)
  shows only the count while repeat is on, not a time left that never comes. Radio's pool edits moved onto
  the main thread in `MusicRadioSession` (fork file), since the Afterwork reason store isn't thread-safe.
  `EnhancedMusicPlayerManager.kt` stays at 2,110 lines.
- **Why:** a review of the Afterwork queue work: Video mode wiped the reasons the old id-keyed map kept, and
  radio refills wrote the reason store from a background thread while the queue edited it on the main one,
  which can crash or pin reasons to the wrong song.
- **Upstream files:** `player/EnhancedMusicPlayerManager.kt`, `player/musicvideo/MusicVideoSwitch.kt`,
  `ui/components/musicplayer/queue/QueueHeader.kt`, `ui/components/musicplayer/full/NowPlayingSlotContent.kt`;
  new test `RadioReasonVideoSwitchTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep while the Afterwork queue work is in.

### 52. M4A repair writes carry over every tag Flow doesn't write; a carried failed read still gets its finished tags (Duet polish), Dec 23

- **Change:** `IlstAtoms.build` and `Mp4TagWriter.write` gained a `kept` list (default empty) of whole
  `ilst` children written back byte for byte. The tag repair (`PreservingTagWrite`, ULTRA-033, fork file)
  fills it from the file: the picture as stored (any size, any format, every image in it) and each atom
  the writer does not rebuild, such as a composer, sort names, ReplayGain and another app's `----` values;
  it checks the staged copy holds them unchanged. A Flow download retagged in another app keeps that
  app's shown values instead of Flow's marker. `LocalLibraryLoader` publishes a good read's finished tags
  even while a failed read is carrying its files (entry 44), still marked failed.
- **Why:** a review of the Duet fixes: the repair rebuilt `ilst` from Flow's fixed set, so a Picard-tagged
  file lost its composer and ReplayGain for good, and a cover over 1 MB or not JPEG/PNG made the repair fail
  on every pass.
- **Upstream files:** `data/video/downloader/tags/IlstAtoms.kt`, `data/video/downloader/tags/Mp4TagWriter.kt`,
  `data/localmedia/LocalLibraryLoader.kt`; new tests `PreservingTagWriteCarryTest`,
  `LocalLibraryCarriedCompletionTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep while ULTRA-033's repair is in.

### 53. A film opens once per tap (Duet polish), Dec 23

- **Change:** the fork's recipe route in `FlowNavigation` navigates with `launchSingleTop`, so a double tap on
  a film row opens one playback page, not two players stacked on the same film. Fork-only files in the same
  commit: the live view model never re-prepares a stream behind the error screen or during an automatic
  re-lookup, keeps the picked quality across a reload, and gives Retry fresh auto-retries; Video browse
  says why a film can't play instead of a dead tap, starts new search results at the top and clears a
  search on Back; a film keeps fullscreen through an error and Retry.
- **Why:** a review of the live and Video browse screens.
- **Upstream files:** `ui/FlowNavigation.kt` (one line).
- **Upstream PR:** none. **Re-apply or drop:** keep while the media branch is in.

### 54. A tap in a long list looks its downloads up a few at a time (Duet polish), Dec 23

- **Change:** `MusicPlayStart.downloadedUris` reads up to 8 download records (a database read and a file
  check each) at once instead of one by one, keeping the list's order.
- **Why:** a review of the ULTRA-019 play-order fix: a tap in a list of about 1,500 songs waited on every
  row's lookup before the first note, now also from a device file in a mixed list.
- **Upstream files:** `ui/screens/music/MusicPlayStart.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep; drop restores the one-by-one wait.

### 55. Device music: Like from any row, Music opens clean, a failed tag pass retries (Duet polish), Dec 23

- **Change:** `LocalMediaUiState` gained `likedIds` and `searchDownloads` (in memory only). `LocalMediaViewModel.toggleLike`
  finds a song the filtered list doesn't hold (a search hit in another folder, an album page) and
  `LocalMediaScreen` reads liked marks from `likedIds`, so Like works and shows from every row. `showMusic`
  clears a folder, page or search left open on the Videos tab. A Downloads or Mixed search looks through
  every download, unfiltered, as the device half already did (fork `LocalSourceSearch`). `LocalLibraryLoader`
  runs a tag pass that threw again on the next non-forced reload instead of waiting for a refresh.
  `LocalMediaScreen.kt` stays at 422 lines.
- **Why:** a review of the device music library and its search.
- **Upstream files:** `ui/screens/library/LocalMediaViewModel.kt`, `ui/screens/library/LocalMediaScreen.kt`,
  `data/localmedia/LocalLibraryLoader.kt`; new tests `LocalSearchFiltersTest`, `LocalLibraryTagRetryTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 56. A saved radio pool comes back without its fan edits (Duet polish), Dec 23

- **Change:** `restoredMusicQueue` passes the saved radio pool through `RadioEdits.restoredPool` (fork), which
  drops SoundCloud, Bandcamp and video uploads that are fan edits (added intros, "fixed", mashups and the
  rest of the radio rules), whatever is playing. Songs' own audio always stays.
- **Why:** the radio's waiting picks are saved with the queue, so a pool saved before the fan-edit rules
  would have shown the same edits in Up next right after the update the owner installs.
- **Upstream files:** `player/RestoredMusicQueue.kt`; new test `RestoredPoolEditsTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep while the radio rules are in.

### 57. The song menu's copy switch acts on the song playing (Duet polish), Dec 23

- **Change:** `EnhancedMusicPlayerManager.radioCopyOccurrence` passes the playing queue index to the fork's
  `RadioReasonOccurrences.copyOccurrence`, which tries that entry first. Along with it, fork-only radio
  fixes: YouTube Music's song leans drop fan edits as the main radio page does and keep one song per artist;
  hyphenated spellings ("Sped-Up", "Mash-Up"), a label's club, VIP or original edit, a featured credit and
  an uploader's "Artist - " prefix read as their plain forms; a tuned or playlist mix that ran out hands
  over to the radio's anchors after one more read; a tune that fails keeps Up next and the earlier tune.
- **Why:** a review of the radio: with one song queued twice, switching the playing one's copy swapped the
  first entry instead; the rest let fan edits back in or let the YouTube Music lane run dry.
- **Upstream files:** `player/EnhancedMusicPlayerManager.kt` (one line, stays at 2,110 lines); new tests
  `RadioCopyPlayingTest`, `RadioEditsSpellingTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep while the radio's reasons are in.

### 58. Watch Later's Pick for me follows the search and plays on shuffled (Duet polish), Dec 23

- **Change:** `PlaylistDetailScreen`'s Pick for me picks from the list as shown (an open search narrows it) and
  starts the queue shuffled from the pick, as the Shuffle button does, instead of in list order from it.
  Along with it, fork-only fixes to the song credits lookup: the search sends a cleaned title and artist
  (no "(Official Video)", "feat. X", " - Topic" or "VEVO"); each recording row shows its note, length,
  first release and year; tapping the error row tries again; a credit MusicBrainz no longer lists is
  withdrawn on the next lookup of that recording.
- **Why:** a review of the week's new features: after a random pick, the next videos played in saved order,
  and the credits lookup found nothing for most YouTube titles and showed lookalike rows.
- **Upstream files:** `ui/screens/playlists/PlaylistDetailScreen.kt`; new tests `MusicBrainzWithdrawTest`,
  `RecordingCandidateDetailTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 59. Lyrics: a switched-off source's answer, Refresh and hand picks settle cleanly (Duet polish), Dec 23

- **Change:** `LyricsProviderRun` drops an answer `show` refuses and shows the next-ranked line-synced one (or
  the plain one) instead of none; a refused answer still keeps the run from reading as a clean miss.
  `LyricsHelper.fetchLyrics` re-checks the run's best answer against its source's switch and epoch before
  returning it, and only clears the memory copy when nothing good is left. `forceRefresh` bumps the song's
  epoch and deletes its copies before cancelling the run, then clears memory once more; `applyManualLyrics`
  puts the pick in place before cancelling. `LyricsProvider.answersById` (YouTube, YouTube subtitles,
  SimpMusic) keeps id-only sources out of a device file's lookup, so their instant miss no longer puts a
  word-sync upgrade off for a week when the name-based sources time out.
- **Why:** a review of ULTRA-034/048/048b: turning a source off mid-lookup could leave its lyrics on screen
  or show nothing at all, and Refresh racing a lock-screen reload could show nothing or the old lyrics.
- **Upstream files:** `data/lyrics/LyricsHelper.kt`, `LyricsProviderRun.kt`, `LyricsProvider.kt`,
  `YouTubeLyricsProvider.kt`, `YouTubeSubtitleLyricsProvider.kt`, `SimpMusicLyricsProvider.kt`; new test
  `LyricsRefusedFallbackTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 60. "YouTube is limiting" pauses: other downloads probe first, one probe after a late wake (Duet polish), Dec 23

- **Change:** `DownloadWaits.limitTries` and `DownloadQueuePlan.of(limitTries)` start pending downloads that met
  fewer limits in a row first, so after a pause a video YouTube keeps refusing no longer goes first every time.
  The fork's `YouTubePace` holds one start at most after a pause until a download gets its streams, so a queue
  that wakes late (Doze) sends one probe, not a burst. `DownloadTransfer` passes the bytes a transfer already
  has (or its saved blocks) with a limit, so the row keeps its progress instead of dropping to 0 %.
  `DownloadController` takes down the "Waiting" notification of a held download that is paused or cancelled
  (`DownloadNotifier` is an optional last constructor parameter, so existing tests construct it unchanged).
- **Why:** a review of the Dec 12 pacing: one refused video could hold a 200-song queue for a day, and a
  cancelled waiting download kept its notification with buttons that did nothing.
- **Upstream files:** `data/video/downloader/work/DownloadWaits.kt`, `DownloadQueue.kt`, `DownloadTransfer.kt`,
  `DownloadController.kt`; new test `YouTubeLimitProbeTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep while the pace is in.

### 61. Scrobbling keeps unsent listens through sign-outs and odd replies (Duet polish), Dec 23

- **Change:** `ScrobbleStore.setAccount(keepQueue)`: a sign-out the service forces (lapsed session, key error)
  drops the account but keeps its unsent listens and loves for the next sign-in; a sign-out the viewer taps
  still clears them. A missing own Last.fm key is a retry, not a sign-out. `AudioscrobblerClient` retries on
  error 13 (a mistyped own-key secret) and on an answer it can't read (an error that isn't a number, a proxy
  page) instead of dropping the batch or crashing. `Scrobbler` logs a failed send instead of crashing the app,
  sends now-playing one at a time and only for the newest song, and sends no love while Deep Flow keeps
  scrobbles private. Fork-only: the normaliser's uploader split skips YouTube Music songs, whose artist is a
  credit ("Roxy Music"), and a smiley ending a title (":)") stays.
- **Why:** a review of scrobbling: one session error deleted a week of offline listens, and an own-key typo
  silently dropped every batch.
- **Upstream files:** `data/scrobble/Scrobbler.kt`, `ScrobbleStore.kt`, `AudioscrobblerClient.kt`; new test
  `ScrobbleKeepsListensTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 62. Music service: replays count, the video version keeps its listen and lock-screen line (Duet polish), Dec 23

- **Change:** `Media3MusicService` (stays at 2,192 lines): playing a song again after the queue ended starts a new
  listen (fresh start time, now playing, occurrence) instead of patching the old one, which Last.fm dropped as a
  duplicate; the player's duration is recorded for the video version of a song too (matched by listen id), so a
  listen with no metadata duration still counts; the lock-screen lyrics load for the video version after the
  Song/Video switch; volume coming back after a mute pause doesn't resume Flow over another app that is playing;
  the idle stop waits while an error retry or a wait for the network is pending; the radio-race continue at the
  queue's end respects the end-of-song sleep timer; an A-B loop's seeks no longer lean the radio. Also
  `MusicCrossfader` drops a fade when a call or another app suppresses playback (598 lines, under 600), and the
  fork's `AbLoopPlayer.looping` says whether a loop is set.
- **Why:** a review of the playback service: replays after the end never scrobbled, a video-version listen with
  no duration was lost, and the lock screen showed no lyric after the switch.
- **Upstream files:** `service/Media3MusicService.kt`, `player/crossfade/MusicCrossfader.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 63. Search: a failed search shows its error, chips and Retry go by the submitted query (Duet polish), Dec 23

- **Change:** `MusicSearchViewModel`: a failed or timed-out search or chip clears the old results (so the error
  shows, not the previous query's results) and drops the old next-page token when a new one starts;
  `MusicSearchUiState.submittedQuery` and `searchId` (memory only) let chips, Retry and the labels use the query
  whose results are on screen; a suggestion answer for text since erased or changed is dropped.
  `MusicSearchBody` asks the device, SoundCloud and Bandcamp once per submitted search (keyed on `searchId`, so a
  search submitted while the last one loads updates them) and asks for the next page once per token.
  `MusicSearchScreen` runs its opening search or keyboard once per screen, not again on coming back from an
  album. `SearchViewModel`'s key carries a generation, so submitting the same video search again reloads it.
- **Why:** a review of music and video search: a search that failed offline showed the earlier query's results
  with no error, and coming back from an album re-ran a recognition search over the one typed since.
- **Upstream files:** `ui/screens/music/MusicSearchViewModel.kt`, `MusicSearchBody.kt`, `MusicSearchScreen.kt`,
  `ui/screens/search/SearchViewModel.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 64. Video player: Next while loading, outdated loads and Previous on a playlist's first video (Duet polish), Dec 23

- **Change:** `PlaybackRequestController`: Next or Previous while the current video still loads cancels that
  load and lets the player's move load the queue's new video (before, the old load finished and played the old
  video under the new one); starting a playlist cancels the load before it; Previous on a playlist's first video
  starts it over instead of dropping the playlist for the navigation history; a video's "unplayable" mark is
  cleared on each good prepare, not only the first. `PlaybackLoadController`: a redundant load trigger is
  dropped before it clears the screen, and a device file cancels a streamed video's load still running.
  `PlaybackSessionApplier`: an outdated load re-checks after its position read and after marking a failure, and
  backfilled SponsorBlock segments land only on the download they were fetched for.
- **Why:** a review of the video player's queue and loading: quick skips could play the wrong video, and a
  download's SponsorBlock reply could skip parts of a video opened since.
- **Upstream files:** `ui/screens/player/PlaybackRequestController.kt`, `PlaybackLoadController.kt`,
  `PlaybackSessionApplier.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 65. Playlists: Undo never deletes another video, Add all copies every page, unsave keeps the list (Duet polish), Dec 23

- **Change:** `PlaylistDao.restorePlaylistVideos` puts a removed video back in its place only when that place is
  free (new query `videoIdAtPosition`, no schema change); otherwise after the last one, instead of a REPLACE
  that deleted whichever video had taken it. `reorderPlaylistVideos` steps a row the new order leaves out
  (Watch Later's music rows) past the end before a listed row moves onto its position, which used to crash on
  the (playlistId, position) key. `PlaylistRepository`: adding to Watch Later or Saved Shorts skips a video
  already there; Watch Later's list carries each video's date added, so its "Date added" sorts are no longer
  backwards. `PlaylistDetailViewModel` (600 lines, at its ceiling): Add all and Create and add copy every page
  of a YouTube playlist, not only the loaded ones, and unsaving keeps the list on screen so Save stores it whole.
- **Why:** a review of playlists: Undo after an add silently deleted the added video, and unsave then save
  stored an empty playlist.
- **Upstream files:** `data/local/dao/PlaylistDao.kt`, `data/local/PlaylistRepository.kt`,
  `ui/screens/playlists/PlaylistDetailViewModel.kt`; new test `PlaylistKeepsVideosTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 66. Equalizer: band count changes glide, previews end with the edit (Duet polish), Dec 23

- **Change:** `EqualizerAudioProcessor`: a change in how many bands filter (a graphic slider leaving or reaching
  0 dB, a band toggled, a preset with another band count) glides like any other change. New sections start as
  pass-through and the others keep their history; spare ones glide to pass-through and are dropped when the ramp
  ends. Before, every section was rebuilt with no history and the gain jumped, an audible click.
  `EqualizerRepository`: every edit and every imported backup ends a drag preview, even an edit that changes
  nothing, so the players never keep a dragged curve the saved state doesn't have.
- **Why:** a review of the equalizer: moving a slider off 0 dB clicked in normal use.
- **Upstream files:** `player/audio/eq/EqualizerAudioProcessor.kt`, `data/audio/eq/EqualizerRepository.kt`; new
  tests `EqualizerBandCountGlideTest`, `EqualizerPreviewEndsTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 67. Subscriptions: no repeat or stale alerts, nothing lost to a busy refresh or a re-import (Duet polish), Dec 23

- **Change:** `SubscriptionNotifications.showSubscriptionUpdates` posts only the videos the inbox did not hold yet,
  so the periodic and the immediate check finding the same upload ring once. `ChannelRssParser.newEntriesSince`
  takes the time the last upload was seen: when that upload is gone from the feed (deleted, made private), the
  newest is announced only if it came out after that sighting. `SubscriptionCheckWorker` saves each channel's
  last seen upload only after the alerts and downloads went out, and drops channels unfollowed while it ran.
  `SubscriptionFeedRepository`: a refresh asked while another runs follows it, then refreshes the channels it
  left out, instead of quietly doing nothing; the notification seed and the Home top-up write no rows for a
  channel unfollowed meanwhile; a scheduled stream keeps its live + upcoming flags when a refresh rewrites its row.
  `SubscriptionRepository`: subscribing over an existing record (Takeout or backup re-import) keeps its bell, last
  seen upload and fetch times; a record coming back (Undo) starts its feed time at 0 so its rows are fetched again.
- **Why:** a review of subscriptions: re-imports turned every bell off, Undo left the channel's feed empty, a
  deleted upload re-announced the one before it, and a pull to refresh during a startup pass did nothing.
- **Upstream files:** `notification/SubscriptionNotifications.kt`, `notification/SubscriptionCheckWorker.kt`,
  `data/subscriptions/ChannelRssParser.kt`, `data/subscriptions/SubscriptionFeedRepository.kt`,
  `data/local/SubscriptionRepository.kt`; new tests `SubscriptionKeepsLocalStateTest`, `ChannelRssDeletedLatestTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 68. Music player screen: taps, likes and sheets stay on the right song (Duet polish), Dec 23

- **Change:** `MusicPlayerViewModel.loadAndPlayTrack` cancels an earlier tap still loading before anything else,
  so tapping the playing song (or a handed-off one) after another can't be overridden by it; the tapped-song
  shortcut is taken only when playing here, so tapping the loaded song while driving another device sends it
  there. A device-file queue drops the genre of an earlier queue. A radio suggestion plays the copy just
  added, not an earlier one. The heart resets on a song change until the new song's state arrives, and a
  failed like rolls back only while that song is still playing. A seek in flight no longer freezes the next
  song's bar at 0 (`MusicSeekGuard.restart`). A device file clears the last song's related list. DJ order moved
  to `MusicDjOrder.kt` and applies only to the queue and song it was worked out for. The save and quick action
  sheets act on the song they were opened for (`FullPlayerSheets`, `MiniBarActions`). `SaveSongViewModel`
  reads one song's playlists at a time, survives a failed read, writes taps in order, and the several-songs
  sheet starts without the one-song sheet's marks.
- **Why:** a review of the music player screen.
- **Upstream files:** `ui/screens/music/MusicPlayerViewModel.kt` (shrinks 848 to 835), `MusicPlayerTrackActions.kt`,
  `MusicSeekGuard.kt`, `SaveSongViewModel.kt`, `ui/components/music/sheet/SaveSongSheet.kt`,
  `ui/components/musicplayer/full/FullPlayerSheets.kt`, `ui/components/musicplayer/mini/MiniBarActions.kt`; new
  `MusicDjOrder.kt`, tests `SaveSongSheetFollowsSongTest`, `MusicSeekGuardRestartTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 69. Music collection pages: whole lists, one copy removed, honest counts (Duet polish), Dec 23

- **Change:** `MusicCollectionViewModel`: saving to the library, exporting, sharing and Add all load every page with
  `withEveryPage(whole = true)` (new, in `MusicCollectionUiState.kt`) and report a failure instead of saving part of
  a long playlist; Create and add loads first, so a failed page leaves no empty playlist. A saved playlist shows
  YouTube's first page followed by the saved songs it lacks until the other pages come in, never just the first
  page, and an empty answer leaves the saved copy. A next page for a token a full load already used is dropped.
  Download all counts each song once, stays quiet on a second tap while the first runs, and a saved album downloads
  as an album. Removing a row of your playlist passes its row key, so one copy of a song held twice goes
  (`PlaylistDao.takePlaylistRows`, `PlaylistRepository.takeVideosFromPlaylist` reads `id#n`). `appendPlaylistVideos`
  and `addVideosToPlaylist` return how many were new, and "Added N" messages count those (`MusicCollectionMerge`,
  `PlaylistDetailMerge`). Date sorts keep the collection order when no song has a date (undated songs still go last
  when some have one, as `MusicCollectionSortingTest` pins). A replaced Add songs search never writes its old query back (`MusicSongSearch`).
- **Why:** a review of the music collection page.
- **Upstream files:** `ui/screens/music/collection/MusicCollectionViewModel.kt` (at 600), `MusicCollectionUiState.kt`,
  `MusicCollectionScreen.kt`, `MusicCollectionList.kt`, `MusicCollectionSorting.kt`, `MusicCollectionMerge.kt`,
  `MusicSongSearch.kt`, `ui/screens/playlists/PlaylistDetailMerge.kt`, `data/local/dao/PlaylistDao.kt`; fork file
  `data/local/PlaylistRepository.kt`; new tests `PlaylistRowsTest`, `MusicCollectionDateSortTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 70. Video Home: hidden videos stay hidden, the shelf setting sticks, no stuck spinner (Duet polish), Dec 23

- **Change:** `HomeColdStart.without` drops a video or a channel from the cards, the shelf and the held feed;
  Not interested, Mark watched, a block and an unsubscribe use it, so the held feed can't bring them back.
  `HomeFeedLoader`: a landing feed is filtered with the exclusions as they are when it lands, so a Not interested
  or a block made during the load holds; a pull during the cold start lands the ranked shelf too; the load counts
  as running only until its feed is on screen, so a pull just after it lands starts a refresh instead of leaving
  the spinner on; launch hydration saves its enriched cards only while they are still what Home shows; an empty
  mix no longer says the refresh failed. `HomeViewModel`: turning the Shorts shelf off empties the held feed's
  shelf too, the first reading of that setting is not a change (a restored feed with no Shorts isn't reloaded on
  open), and a feed held while the viewer already sits at the end of the cached cards joins after them at once.
  `HomeLateMerges`: saved-interest picks skip what is on screen now and what is excluded now, and a reload cancels
  them.
- **Why:** a review of the video Home feed.
- **Upstream files:** `ui/screens/home/HomeColdStart.kt`, `HomeFeedLoader.kt`, `HomeViewModel.kt`, `HomeLateMerges.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 71. Artist pages and music Home: the right artist, whole shuffles, menus and notices on their own item (Duet polish), Dec 23

- **Change:** the artist fetch moved from `MusicViewModel` (1602 to 1550 lines) into `ArtistDetailsLoad.kt`: each
  ask cancels the one before and `MusicUiState.artistRequestId` names the artist it was for; `ArtistRoute` shows the
  spinner until the details are this page's, so a slower answer for an artist opened earlier, or the page before on
  the way back, never shows (or gets played, followed or downloaded) on this one. `MusicCollectionActionsViewModel`:
  the saved mark belongs to the collection whose menu is open, and Save or Remove reads that collection's own
  state. `ArtistDownloadsViewModel`: a top-songs download is announced on the artist page that started it while
  that page lives. `MusicHomeChipFeed`: a failed next page keeps its token, so the chip's feed carries on next time.
  `MusicHomeLibraryViewModel`: another Last.fm account, or none, empties the discovery shelf. Fork files:
  `ArtistPage.kt` shuffles the fallback list once and starts at its top, and any other play on the page cancels a
  Shuffle or Radio list still loading; `ArtistSourcesViewModel.kt` reads the web shelves again after a failed search.
- **Why:** a review of the artist page and music Home.
- **Upstream files:** `ui/screens/music/MusicViewModel.kt`, `ArtistRoute.kt`, `ArtistDownloadsViewModel.kt`,
  `MusicCollectionActionsViewModel.kt`, `MusicHomeChipFeed.kt`, `MusicHomeLibraryViewModel.kt`; new
  `ArtistDetailsLoad.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 72. Sleep timer, restart resume, Android Auto: the right player, the right copy, the right song (Duet polish), Dec 23

- **Change:** `SleepTimerManager`: the player a running timer was set from stays its own while another screen
  attaches, and when it fires it pauses every player attached since launch, so a timer set in the music player
  can't pause only a video; End of song also fires on a repeat-one loop and when the crossfader hands the song off
  (`songEnded()`, called from `MusicCrossfader.handOff`, which stays at 600 lines). `restoredMusicQueue` keeps the
  saved place when it holds the saved song, so a queue with the song twice resumes at the copy that was playing,
  and `musicResumptionItems` starts there. `replaceAround` puts the current item between before and after on an
  empty player (a restored queue not loaded yet) and starts on it (`EnhancedMusicPlayerManager` stays 2110).
  `MusicResumeTracker` takes the measured length for a skipped item with none in its metadata.
  `AutoLibraryBrowser`: the start of a multi-item play follows its song when unplayable items drop out, and a song
  the car's list no longer holds leads that list instead of playing alone.
- **Why:** a review of the sleep timer, restart resume, media buttons and Android Auto.
- **Upstream files:** `player/SleepTimerManager.kt`, `player/crossfade/MusicCrossfader.kt`, `player/MusicQueueSwap.kt`,
  `player/RestoredMusicQueue.kt`, `service/MusicPlaybackResumption.kt`, `player/MusicResumeTracker.kt`,
  `service/auto/AutoLibraryBrowser.kt`, `player/EnhancedMusicPlayerManager.kt`; new tests `RestoredQueueCopyTest`,
  `SleepTimerEndOfSongTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 73. Backups: a restore keeps newer playlist songs, a failed backup keeps the last good one (Duet polish), Dec 23

- **Change:** restoring any backup no longer writes over a playlist that is still here: `restorePlaylists`
  (new, `data/local/BackupFolderWrite.kt`) keeps its row and entries and puts back only the entries the backup had
  besides, each in its old place when free. Before, `insertPlaylist`'s REPLACE cascaded every newer entry away,
  Watch Later included. Folder backups (`writeToFolder`, now `writeBackupToFolder`, which moves 50 lines out of
  `BackupRepository`) are written whole to a `.partial` file first and only then take the old file's place (by
  rename, or a copy where the folder can't rename), so a failed automatic backup leaves the last good one intact.
  `BackupRuns.lock` (in `BackupKinds.kt`) holds the coordinator's work and the scheduled backup, which retries
  later rather than writing the same files at once. Automatic backups name the profiles they leave out instead of
  a plain success (`BackupCoordinator.backUpNow`, `AutoBackupWorker`). A busy or failed export deletes only a file
  that is empty, never a backup picked to be overwritten. An engine that can't be written fails the backup rather
  than saving an empty engine entry. Fork file `BackupSeal.kt`: running out of memory deriving the key reads as a
  failure instead of crashing the app.
- **Why:** a review of backups and restores, ranked by data a user could lose.
- **Upstream files:** `data/local/BackupRepository.kt` (1744 to 1703 lines), `data/backup/BackupCoordinator.kt`,
  `data/backup/BackupKinds.kt`, `notification/AutoBackupWorker.kt`; new `data/local/BackupFolderWrite.kt`, test
  `RestorePlaylistsMergeTest`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 74. Shorts: no sound after the reel empties, paused stays paused, the reel keeps loading (Duet polish), Dec 23

- **Change:** `ShortsScreen` pauses the pool when the queue empties under the reel (the last Short removed, a new
  source loading) and reuses one pool reference. `ShortsPagerEffects`: a quality or network change alone no longer
  re-activates a reel already up, so a paused Short stays paused (the reload effect swaps its streams); a resolve
  cancelled by a swipe is no longer treated as a failure that releases the new page's slot. `ShortsViewModel`: every
  state write goes through `update`, so a write from one thread can't put back another's older state (a stuck
  `isLoading` ended paging for good); a Short opened early whose first page failed asks for the feed again; a page
  that failed or brought nothing new is asked again after 5 s, doubling to 60 s, while the reel wants more; a reel's
  subscribe resolves a missing or handle-only channel first and never saves a blank one; the double-tap only ever
  likes (`ShortsEngagementState.like`). `ShortsPipEffects`: pausing in the window shows Play, not Pause.
- **Why:** a review of the Shorts reel.
- **Upstream files:** `ui/screens/shorts/ShortsViewModel.kt`, `ShortsEngagementState.kt`, `ShortsScreen.kt`,
  `ShortsPagerEffects.kt`, `ShortsPipEffects.kt`, `ui/components/shorts/ShortsReelPage.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 75. Downloads and History: deletes take what you picked, cleared history stays cleared (Duet polish), Dec 23

- **Change:** `DownloadsViewModel.deleteDownloads` takes the tab (`music`), so a song cached under a downloaded video's
  id is never deleted in the video's place; Cancel and Remove incomplete keep a download that finished while the
  prompt showed (`cancelQueued`) instead of deleting it with no Undo; a delete that fails shows the download again.
  `DownloadsDeletion`: a rotation or theme change no longer commits the deletes waiting on Undo, and the recreated
  screen shows their Undo again (`undoWaiting`); a new delete no longer dismisses another screen's snackbar.
  `DownloadsScreen`: Delete, the count and Select all go by what the list shows, so a search never hides part of the
  selection. `HistoryViewModel`: filling in an entry's details updates only a row still there
  (`WatchHistoryDao.fillInDetails`, a new query, no schema change), so cleared or removed history never comes back and
  a newer saved place isn't rolled back; Clear all stays on while any rows remain (shorts hidden by the filter).
  `HistoryScreen`: Clear all and Delete shorts take back any removal Undo still showing. `ViewHistory`: a restored
  device-file entry stays local with its own cover.
- **Why:** a review of Downloads and History.
- **Upstream files:** `ui/screens/library/DownloadsViewModel.kt`, `DownloadsDeletion.kt`, `DownloadsScreen.kt`,
  `ui/screens/history/HistoryViewModel.kt`, `HistoryScreen.kt`, `data/local/ViewHistory.kt`,
  `data/local/dao/WatchHistoryDao.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 76. Channel page and inbox: tabs keep their place, Subscribe goes by what's stored, failed loads offer Retry (Duet polish), Dec 23

- **Change:** `ChannelContent`: a tab with its own list remembers its own filter, so switching tabs and back no longer
  jumps it to the top (tabs sharing one list still start at the top). `ChannelViewModel.toggleSubscription` takes taps
  one at a time and decides from the stored subscription, not a state still loading; `SubscriptionRepository`'s
  `keepingLocalState` also keeps the first follow date. `ChannelTabItems`: a failed first load shows an error with
  Retry instead of "no videos"; `ChannelTabController`: a failed Home load is tried again on the next visit.
  `ChannelCommunityController`/`ChannelCommunityPosts`: a failed load-more shows Retry, a page of repeats asks for the
  next one, and two quick calls no longer fetch the same page. `NotificationViewModel`: uploads the inbox refresh
  brings in while it's open are shown as New and read, so the badge doesn't count them afterwards.
- **Why:** a review of the channel page and the inbox.
- **Upstream files:** `ui/screens/channel/ChannelContent.kt`, `ChannelViewModel.kt`, `ChannelTabController.kt`,
  `ChannelCommunityController.kt`, `ui/components/channel/ChannelTabItems.kt`, `ChannelCommunityPosts.kt`,
  `ui/screens/notifications/NotificationViewModel.kt`, `data/local/SubscriptionRepository.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 77. In-app updater: long downloads finish, a failed check says so, Retry downloads again (Duet polish), Dec 23

- **Change:** `UpdateDownloadWorker`: the download client drops the app's 60 s whole-call limit (the read timeout
  stays), so an APK that takes over a minute no longer fails every time; a Cancel tapped while the file is checked
  leaves nothing installable. `AppUpdateInstaller`: a new download clears an old failed install; any installer refusal
  fails the install instead of crashing the app. `UpdateViewModel`/`UpdateScreen`: a check that fails with nothing
  known shows the failure with Retry instead of "Flow is up to date"; Retry after Android refused an install downloads
  the file again rather than offering the same file forever. `GitHubRelease`: the nightly offered is the highest run,
  since CI uploads the new APK before deleting the old. `AppRelease`: `+build` metadata no longer hides the last number.
- **Why:** a review of the in-app updater (the fork updates itself from its own nightlies).
- **Upstream files:** `app/src/github/.../updater/UpdateDownloadWorker.kt`, `AppUpdateInstaller.kt`,
  `data/update/GitHubRelease.kt`, `AppRelease.kt`, `ui/screens/update/UpdateViewModel.kt`, `UpdateScreen.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 78. Device sync: playlists keep their dates and private flag, dislikes survive, a cancelled merge rolls back (Duet polish), Dec 23

- **Change:** `SyncDataAccess.writePlaylists`: rewriting a synced playlist's row drops its songs, so each song now keeps
  the date it was added on this device (or the peer's, for a new one) instead of all becoming "added today"; the
  private flag stays this device's own. `writeLikes`: an unlike never erases a dislike made here (dislikes aren't
  exported, so a like turned dislike read as an unlike) nor a like carried under the other kind. `SyncApplier`: a
  merge cancelled midway still rolls back (the restore runs non-cancellable and the cancel is rethrown as a cancel),
  and the failure message says "rolled back" only when the restore worked. Local writes only: the merged records,
  and so convergence with the desktop, are unchanged.
- **Why:** a review of device sync. Left for a ticket: ranks in the playlist item hash, title-matched playlists not
  keeping the adopted id, edit stamps taken at sync time, and the Room part committing before the other stores.
- **Upstream files:** `sync/apply/SyncDataAccess.kt`, `sync/apply/SyncApplier.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 79. Recognition, notes and podcasts: matches stay put, edits survive rotation, refresh keeps episodes (Duet polish), Dec 23

- **Change:** `RecognitionViewModel`: the link lookup for a match is dropped on a new run or Cancel and checks the
  match is still on screen, so a late lookup can't bring back the previous song or its links; Try again clears old
  links. New `RecognitionEffects.kt` (moved out of `RecognitionScreen`, which shrinks): an old result is cleared only
  the first time the screen shows for a visit (`firstEntry`), so rotation and a return from Search or History keep the
  match; the continuous retry turns the mic on only while the screen is in front. `RecognitionScreen`: the phone-audio
  switch survives rotation. `FlowNote`: the note editor's typing survives rotation. `NotesScreen`: Delete, Share, the
  count and Select all go by the notes shown. `NotesReorderList`: a details fill-in mid-drag no longer snaps the
  order back. `PodcastsViewModel` (fork): a failed pull-to-refresh keeps the episodes already showing.
- **Why:** a review of recognition, notes and podcasts.
- **Upstream files:** `ui/screens/recognition/RecognitionViewModel.kt`, `RecognitionScreen.kt`,
  `ui/components/shared/FlowNote.kt`, `ui/screens/notes/NotesScreen.kt`, `NotesReorderList.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 80. Play on, lock screen and widgets: commands go where meant, lyrics stay on wake, widget rows play their song (Duet polish), Dec 23

- **Change:** `PlayOnViewModel`: tapping this phone while it plays and drives nothing no longer pulls another device's
  session in; a pause, skip or volume change on another device's card controls it without making it the device every
  later song plays on; transport commands go out each time instead of being dropped while an earlier one waits.
  `PlayOnNowCard`: the volume let go at stays shown until the device reports it. `LockScreenLyrics`: waking the
  screen keeps the song's lyric line while it looks again instead of blanking it. `WidgetPlaybackNavigation`: a
  tapped widget row that left the playlist plays nothing instead of row one, and a music playlist with no rows flagged
  music plays its rows instead of crashing.
- **Why:** a review of Play on, the lock screen player and widgets. Left for a ticket: Play here pausing the source
  before this device starts, a slow cast playing on both, and the driven device's bar outliving a dropped device.
- **Upstream files:** `ui/screens/playon/PlayOnViewModel.kt`, `PlayOnNowCard.kt`,
  `ui/screens/lockscreen/LockScreenLyrics.kt`, `ui/WidgetPlaybackNavigation.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 81. Radio builder, device copies, casting and crossfade: Done waits for the station, copies match the artist (Duet polish), Dec 23

- **Change:** `MusicRadioBuilderViewModel.startStation` (fork) loads the station before the builder closes; a station
  that won't load keeps the builder and its picks open with "Could not build the radio" (`MusicRadioBuilderScreen`).
  `MusicNavigation` plays the loaded station, and `MusicPlayerViewModel.playRadioStation` (which failed silently
  after the builder had closed) is gone, so that file shrinks. `DeviceCopiesRows` (fork): a streaming album with no
  artist credit (yet) asks for no device copies instead of matching every same-titled album; `deviceCopies` takes off
  stacked edition tags and dashed editions. `DlnaMusicDriver`: casting starts from the queue entry actually playing.
  `CrossfadeSessionPause`/`PlaybackSettingsViewModel`: turning crossfade on or off in Settings ends a pause made from
  the player's menu.
- **Why:** a review of the radio builder, audio/video switching, crossfade pause, casting and device copies. Left
  for a ticket: a chosen performance video keeping the studio song's length (the seek clamp), the video swaps not
  surviving a restart, and paging on browse pages.
- **Upstream files:** `ui/MusicNavigation.kt`, `ui/screens/music/MusicPlayerViewModel.kt`,
  `player/dlna/DlnaMusicDriver.kt`, `player/crossfade/CrossfadeSessionPause.kt`,
  `ui/screens/settings/playback/PlaybackSettingsViewModel.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 82. Recap, categories, Replay, browse rows and settings: lists stay right after quick taps (Duet polish), Dec 23

- **Change:** `RecapViewModel`: the All time channel list is kept on its own, so a month viewed in between no longer
  empties it, and a failed read is tried again; a quick period tap then source tap (or the reverse) builds on the
  first instead of losing it. `CategoriesViewModel`: each grid gets a new pager (`GridKey.generation`), so a refresh
  or region change on Gaming or a "See all" loads anew, and a new grid starts loading instead of showing the last
  grid's videos; pull-to-refresh drops every cached page of the tab, not only the sub-tab's. `ReplayScreen` (fork):
  an empty period keeps the period picker. `VideoBrowseGroupRow` (fork): a change to its text was reverted, since
  `VideoBrowseRowTest` pins that a recipe stream shows what it is (Live now) even where it can't play here.
  `CustomThemeEditorScreen`: unsaved colour changes survive a rotation.
  `PlaybackSettingsViewModel`: Automatic captions starts at the preference's own default, so it no longer flips on
  after opening.
- **Why:** a review of the browse, categories, Recap, Replay and Settings screens.
- **Upstream files:** `ui/screens/recap/RecapViewModel.kt`, `ui/screens/categories/CategoriesViewModel.kt`,
  `ui/screens/settings/appearance/theme/CustomThemeEditorScreen.kt`,
  `ui/screens/settings/playback/PlaybackSettingsViewModel.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 83. Queue sheet and player controls: the tapped copy plays, drags and menus keep their song (Duet polish), Dec 23

- **Change:** `PlayerQueueActions`: tapping a song queued twice plays the copy tapped (`playQueuedEntry`) instead of
  its first copy. `QueueList`: the playing row is found by key, so a drag past it no longer lends the now-playing look
  to the row in its slot; a queue change during a drag is shown once the drag ends and that drop is dropped rather
  than moving a different song; the row menu acts on its song where it is now (an Undo above it no longer shifts the
  action to a neighbour). `PlayerProgressSlider`: the released seek spot holds until the player reports it (up to
  1.5 s) instead of 200 ms, so the lock screen and mini bar seeks no longer jump back. `MusicSheetDragGestureHandler`:
  a cancelled drag settles where it started instead of closing the bar. `QueuePullUpSheet`: a pull-up that ends
  without a lift still settles.
- **Why:** a review of the queue sheet, mini player, sliders and gestures. Left for a ticket: per-entry queue ids
  (copies renumber after a removal), slider state recreated when the duration changes mid-drag, radio row keys.
- **Upstream files:** `ui/components/musicplayer/full/PlayerQueueActions.kt`, `queue/QueueList.kt`,
  `queue/QueuePullUpSheet.kt`, `controls/PlayerProgressSlider.kt`, `motion/MusicSheetDragGestureHandler.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 84. Video gestures and controls: brightness starts where it is, skips add up, likes stay on their video (Duet polish), Dec 23

- **Change:** `PlayerDragGestures`: a brightness swipe starts from the window's own brightness (the shared level is
  stale once fullscreen has cleared the override, so the first nudge jumped to about 50%), and brightness or volume
  is the side the drag started on for the whole drag (the file shrinks by one line). `MiniPlayerSlot`: the mini
  player's ±10 s seeks from the player's live position, so repeated taps add up. `VideoBackgroundBar`: an ended
  video shows Play and starts over. `EnhancedPlayerManager.restartFromAutoplayCountdown`: a countdown card fading out
  after it fired restarts nothing (same line count). `VideoInfoContent`: the Save state is per video, so the last
  video's Saved never shows on the next. `PlayerEngagementController`: a like, dislike or removal that lands after the
  next video loaded leaves that video's state alone. `PlayerScrubController`: a scrub hold the player never echoes
  (a new video loaded first) lets go after 3 s.
- **Why:** a review of the video player's gestures, controls, overlays and action row. Left for a ticket: a
  press-and-hold inside the double-tap window, fine scrub across a video change, mini player seeks on live.
- **Upstream files:** `ui/components/videoplayer/gesture/PlayerDragGestures.kt`, `VideoBackgroundBar.kt`,
  `controls/PlayerScrubController.kt`, `ui/screens/player/stage/MiniPlayerSlot.kt`,
  `ui/screens/player/content/VideoInfoContent.kt`, `ui/screens/player/PlayerEngagementController.kt`,
  `player/EnhancedPlayerManager.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 85. Playback error recovery: network errors count, recovery keeps the spot, the last video's retry stays put (Duet polish), Dec 23

- **Change:** `EnhancedPlayerManager` (shrinks by two lines): the error handler's stream-error count hook now counts
  (`QualityManager.recordStreamError`, which skips a stream `markStreamFailed` already counted), so a weak connection
  steps quality down instead of reloading every second forever; a manual-quality reload keeps the position (the
  handler's 0 means "where it is"); a recovery downgrade loads from the current position, not 0:00; a new video
  cancels the last video's pending retry. (A change that made the generic reload step down instead of taking the
  tallest working stream was reverted: `EnhancedPlayerManagerStreamsTest` pins the tallest working stream in Auto.) `QualityManager` (shrinks by one line): a pinned quality whose own stream failed falls back to the
  nearest working stream at or below the pin instead of reloading the same broken stream; the early "every stream
  exhausted" check (which counted failed audio URLs too) is gone, the empty working list covers it.
  `PlayerErrorHandler`: a 403 or 410 counts only as its own number in the message, not digits inside a host name.
- **Why:** a review of playback error recovery and quality. Left for a ticket: data saver capping Auto, a picked
  quality surviving a stream refresh, quality flapping after a buffering downgrade, statuses other than
  403/404/410/429/5xx leaving playback stopped, 429/5xx without a cap, manual quality reloading on every network error.
- **Upstream files:** `player/EnhancedPlayerManager.kt`, `player/quality/QualityManager.kt`,
  `player/error/PlayerErrorHandler.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 86. Reminders and the daily limit: bedtime fires every night, no "live" alert for a premiere being watched (Duet polish), Dec 23

- **Change:** `ReminderReceiver`: after the bedtime reminder posts, tomorrow's alarm is set (the alarm is one-shot and
  was only set again when Flow's process next started, so a phone that kept Flow alive got one reminder).
  `UpcomingVideoReminderWorker`: a premiere that already has a saved place in history (being watched) gets no "now
  live" alert; the reminder is still cleared. `DailyLimitGuard`: watch time is booked at least every minute, so a
  process killed mid-playback loses at most a minute instead of everything since the last check.
- **Why:** a review of reminders, the daily limit and background work. Left for a ticket: exact-alarm permission
  (late reminders on Android 12+), alarms after a time-zone change, rescheduled premieres, the limit while a car is
  connected, one notification id shared by every reminder kind, dead download notification actions.
- **Upstream files:** `notification/ReminderReceiver.kt`, `notification/UpcomingVideoReminderWorker.kt`,
  `notification/DailyLimitGuard.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 87. Profiles: a failed switch gives the old profile its reminders back, one switch at a time (Duet polish), Dec 23

- **Change:** `ProfileSwitcher` runs one switch at a time (a `Mutex`), and a switch that fails after it cancelled the
  running profile's work queues that work again (`restoreProfileWork`, a no-op default on `ProfileSwitchSteps`; the
  app's steps run `ProfileWorkReconciler`). Once the new profile is persisted, the restart runs uncancellable, and
  `AppProfileSwitchSteps.restart` exits even if the relaunch can't start, so the registry and the running process never
  disagree. `persistActive` fails the switch when the target was removed since the refusal check. `ProfileWorkReconciler`
  and `PostSwitchWork` wait for a copied or restored profile's pending slice before re-arming reminders and redrawing
  widgets. `ProfileRepository.create` removes a half-copied profile also when the copy is cancelled.
  `ProfileSlices.writeSwitchSlice` deletes its partial file when the switch's timeout cancels the export.
- **Why:** a review of profiles. Left for a ticket: a timed-out slice export leaves an older slice in the next master
  backup without naming the profile; links held during a switch can overwrite each other; a master restore with an
  unsafe id stops halfway; a restore replaces the look of profiles already on the device; deletes during a switch; work
  stamped with a blank profile id when the registry can't be read.
- **Upstream files:** `data/profile/ProfileSwitcher.kt`, `AppProfileSwitchSteps.kt`, `ProfileWorkReconciler.kt`,
  `PostSwitchWork.kt`, `ProfileRepository.kt`, `ProfileSlices.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 88. Linked devices: no snapshot over unread batches, edits during recovery wait to be sent, the crash guard holds (Duet polish), Dec 23

- **Change:** `LinkedSync`: an `Error` (out of memory) leaves the "sync unfinished" marker in place, so the start-up
  guard against a sync crash loop (#2497) works for the crash it was made for. `push` returns before exporting while
  recovery words are due, so collections aren't marked as sent when nothing was written. A snapshot for the active
  link is written only when the link's own read has started and no collection taken back is still catching up, since
  a snapshot lets the batches it covers be deleted. `KeptBatches`: a kept batch is written aside and renamed, and a
  kept file that can't be parsed is dropped like a missing one instead of failing every sync of its profile.
- **Why:** a review of linked sync. Left for a ticket: log writes outside the sync lock (Change login, Leave) can fork
  this device's log; Leave or Forget during a running sync; Sync now dropping a later request (`ExistingWorkPolicy.KEEP`);
  quick pushes skipping changes made during any sync; a sync that couldn't run reported as done; a stopped profile link
  coming back after an offline rename; a taken-back collection marked caught up when its read never started.
- **Upstream files:** `sync2/service/LinkedSync.kt`, `sync2/data/KeptBatches.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 89. Device music: MP3 years, label folders stay in, a failed tag read is tried again (Duet polish), Dec 23

- **Change:** `LocalEmbeddedTags`: a tag read that throws isn't kept, so the next pass reads the file again instead
  of keeping it untagged until the file changes; the year falls back to ID3v2.3 `TYER` (v2.2 `TYE`), which most MP3
  taggers write, so MP3 albums get their year. `READ_VERSION` and `WAV_READ_VERSION` go to 3, so every file is read
  again once to pick the year up. `LocalMediaVisibility`: app-audio fragments that end in "/" match a whole folder
  name, so "XL Recordings/" or "Smoke Signal/" isn't hidden as app audio. `LocalLibraryBuild` (fork): an album is
  listed under any of its tracks' album artist, not only the first track's, so a compilation whose first track lacks
  the tag stays under Various Artists. `LocalLibraryLoader`: pull to refresh forgets which albums had no cover.
- **Why:** a review of the device library. Left for a ticket: songs under 60 s hidden even when they're tagged album
  tracks (upstream's default, the owner's call); a cover picked for a WAV album keyed by a different album name; old
  covers kept in memory after retagging; folder art added after a `.none` marker; renamed folders on refresh; folder
  names on Android 8 and 9; a second full read after a refresh; reader timeouts saved as untagged.
- **Upstream files:** `data/localmedia/LocalEmbeddedTags.kt`, `LocalMediaVisibility.kt`, `LocalLibraryLoader.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 90. Recap, stats and the equalizer: January recaps settle, cleared searches stay cleared, an unreadable EQ is kept (Duet polish), Dec 23

- **Change:** `RecapReadiness`: the stored value under the same key holds the last few periods shown (comma separated;
  an older single value reads as one), so in January dismissing last year's recap and then December's doesn't bring
  the year back each time the screen opens. `MonthlyLedgerStore.save` takes `closedEdited`, and `VideoStatsRecorder`
  sets it after a FORGET entry, so clearing search history also rewrites closed months on disk instead of the old
  searches coming back after a restart. `VideoStatsRecorder` runs entries one at a time in the order they were made,
  so an undone dislike or a search cleared right away can't land before the entry it undoes. `EqStateStore`: a stored
  equalizer state this build can't decode (a newer build's filter, synced in) stays stored instead of being replaced
  by a flat one. `FileLoudness` (fork): stored levels are read at start, so a measured device file doesn't start at the
  untagged level and jump mid-song after a restart.
- **Why:** a review of audio levels, the equalizer and stats. Left for a ticket: a file changed in place keeps its old
  level; a timeout marks a long mix unreadable for the session; output EQ presets after slow Bluetooth routing;
  Replay's distinct counts and art; ReplayGain defaults before settings load; music ledger forgets the same way.
- **Upstream files:** `data/stats/RecapReadiness.kt`, `MonthlyLedgerStore.kt`, `VideoStatsRecorder.kt`,
  `data/audio/eq/EqStateStore.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 91. Library screens: selections end with their list, searches queue every match, pages keep their place (Duet polish), Dec 23

- **Change:** `LocalMediaScreen`: a selection ends as soon as its list can't be selected from (another view, a detail
  page, a music search), so Select all and the toolbar never act on rows that aren't shown (Select all during a music
  search used to pick the whole library); Select all uses the ids shown; the resume check for access granted in
  settings is keyed on the current access, so it no longer rescans on every return once access was granted here.
  `LocalMediaContent`: each page drawn in the shared grid (folder list, a folder, a view, a detail) keeps its own place
  (`LocalPagePlaces.kt`, fork), so a page opens at the top or where it was left and back returns to its row. Fork files:
  the Unwatched chip (a Videos chip) no longer filters Music; a tapped song in music search queues every match;
  a delete that needs no consent prompt ends the selection.
- **Why:** a review of the Library screens. Left for a ticket: the empty state shown while the first scan after a
  grant runs; access granted elsewhere (Downloads) not reloading the library; the videos route opening on Music after
  the music route; two-pane folders and back.
- **Upstream files:** `ui/screens/library/LocalMediaScreen.kt`, `LocalMediaContent.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 92. SponsorBlock rewinds into a skipped segment stay put; a cut-short video lookup ends the flip (Duet polish), Dec 23

- **Change:** `SponsorBlockHandler.skipTargetForSeek` takes where the seek starts (`EnhancedPlayerManager.skipSegmentAt`
  passes the player's position, same line count): a seek back into a segment already skipped plays it as asked, so a
  10 s rewind just past a sponsor no longer bounces forward; a segment at the very start still lands on its end, and a
  call without a start behaves as before. `MusicVideoSwitch`: a video lookup cancelled by a new song clears the
  "just flipped" flag, so a later song without a video doesn't turn Video off with a warning.
- **Why:** a review of captions, SponsorBlock and music video swaps. Left for a ticket: a chosen live performance takes
  the song's length (the swap can seek past its end); swapping back from a longer video lands on the song's last
  2 s (`MusicVideoPlannerTest` pins the clamp); auto-translated captions shown as rolling ASR lines; the TV CC
  button ignoring the stored language; YouTube's pen colors painting over the user's caption colors; segments that
  overlap an auto-skip marked handled; two same-language tracks without a vssId. Exactness outranking authorship in
  caption choice is pinned by `SubtitleChoiceTest` and stays.
- **Upstream files:** `player/sponsorblock/SponsorBlockHandler.kt`, `player/EnhancedPlayerManager.kt`,
  `player/musicvideo/MusicVideoSwitch.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 93. Blocked topics match on word boundaries and in CJK; onboarding keeps a restored brain; the AI list refills (Duet polish), Dec 23

- **Change:** `NeuroScoring.isBlockedByText` (same line count) asks `NeuroBlockText.kt` (fork) for phrase hits: a
  blocked phrase matches on word boundaries ("car crash" no longer hides "Oscar Crashes"), and a blocked word in
  Chinese, Japanese or Korean, whose titles have no spaces, matches anywhere in the text. `OnboardingViewModel`: a
  Flow backup imported during onboarding keeps the interests it restored instead of the picks replacing them; the
  channel search shows it's searching from the first key, so "No channels found" no longer flashes during the
  debounce. `AiListRepository`: switching back to a list server whose list is on disk (304 or same version) refills
  the emptied filter instead of leaving it empty until the next version.
- **Why:** a review of the content filter and onboarding. Left for a ticket: the AI list matcher not ready for the
  first feed after a cold start; a channel blocked from the player still in the next video's related lane;
  subscribed channels on handle-only rows; quick double taps on onboarding Subscribe; failed channel searches read as
  empty.
- **Upstream files:** `data/recommendation/NeuroScoring.kt`, `ui/screens/onboarding/OnboardingViewModel.kt`,
  `data/contentfilter/aislist/AiListRepository.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 94. Settings: Use keeps your style, Shorts options grey out with the Shorts player, Save keeps the cache size (Duet polish), Dec 23

- **Change:** `CustomThemesViewModel.use` reads the stored style at the moment of the tap; a never-collected state held
  its Dark placeholder, so Use on a custom theme switched Light and AMOLED users to Dark. `PlaybackSections`: the
  Shorts playback mode, background play, PiP and continue-into-feed rows grey out with the Shorts player, like its
  prompt row, and the autoplay countdown greys out with Loop all. `PlaybackSettingsViewModel.setWatchActionOrder`:
  an action the sheet hides (Report AI while reporting is off) keeps its saved place in the order.
  `DownloadSettingsScreen`: a picked folder is saved only when its provider kept a lasting write grant (otherwise the
  old folder and its grant stay); the download sliders round instead of truncating. `DownloadCacheCustomSizeDialog`:
  Save without an edit keeps the stored size instead of the rounded text's. `CustomThemeEditorScreen`: the unsaved
  draft is keyed on the route's theme id, so it also survives process death.
- **Why:** a review of the playback, downloads, wellbeing and appearance settings. Left for a ticket: pickers showing
  no choice for a stored value outside their options (long-press speed, crossfade, audio language).
- **Upstream files:** `ui/screens/settings/appearance/theme/CustomThemesViewModel.kt`, `CustomThemeEditorScreen.kt`,
  `ui/screens/settings/playback/PlaybackSections.kt`, `PlaybackSettingsViewModel.kt`,
  `ui/screens/settings/downloads/DownloadSettingsScreen.kt`, `DownloadCacheCustomSizeDialog.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 95. Streaming: read-ahead stops at once and stays on this video, live URL refreshes back off, swaps start over per open (Duet polish), Dec 23

- **Change:** `DiskReadAhead`: cancelling cancels the cache write in progress (the job's completion handler only ran
  after the whole 60 s step had downloaded, so the read-ahead kept taking bandwidth from a starving player); loads of
  another window (the next video's preload) no longer replace this video's stream; a pass started on an unmetered
  network stops at the next step once the network is metered, when "unmetered only" is on.
  `GaplessPreloadController`: a cancelled attempt's late cleanup no longer clears the attempt that replaced it, so
  the next video isn't extracted and preloaded twice. `StreamSwapTable.register`: a fresh extraction starts the
  video's swap budget over, so expired-URL recovery keeps working for a video reopened later in a long-running
  process. `LiveSegmentUrls`: a refresh that failed or missed an itag waits 30 s before the next, instead of every
  segment load starting a full extraction.
- **Why:** a review of the cache, preloading, data sources and live playback. Left for a ticket: preloading at once
  when the duration isn't known yet; direct-URL refreshes for users on the Web client; a live encoder pause longer
  than the segment retries; cache keys filed under the current video.
- **Upstream files:** `player/cache/DiskReadAhead.kt`, `player/preload/GaplessPreloadController.kt`,
  `player/datasource/StreamSwapTable.kt`, `player/live/LiveSegmentUrls.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 96. Widgets: Back keeps a new widget, a killed process's "playing" widget can't start music, switches redraw (Duet polish), Dec 23

- **Change:** `WidgetConfigActivity`: once the widget id checks out the result is OK, since every choice saves as it is
  made, so the Back gesture from the playlist picker no longer makes the launcher remove the widget just placed.
  `FlowApplication` also runs `NowPlayingWidgetPublisher.repairStalePlayback` at start (not only `MainActivity`), so a
  widget left "playing" by a killed process is redrawn paused when its own tap starts the process, and
  `WidgetPlaybackReceiver` ignores Play/Pause on an idle player while the widget showed playing (that tap meant pause
  and used to start the music). `WidgetContentSync.redrawAfterSwitch` asks every placed source to render again, as a
  sync already running drew before the switched-to profile's data landed. `QuickActionsConfigScreen`: a toggle's save
  and the widget redraw finish even when Back closes the screen at once.
- **Why:** a review of the widgets. Left for a ticket: content widgets loading their data once per Glance session and
  missing updates while it lives; the Week widget not rolling over at midnight; Now Playing position after a seek or
  a speed change (the service is over its size ceiling); the progress ticker rendering widgets with no bar; a Playlist
  refresh spinner left by a killed process; bitmap sizes after a live resize.
- **Upstream files:** `widget/config/WidgetConfigActivity.kt`, `FlowApplication.kt`,
  `widget/core/action/WidgetPlaybackReceiver.kt`, `widget/core/refresh/WidgetContentSync.kt`,
  `ui/screens/widgets/QuickActionsConfigScreen.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 97. Shorts shelf and tab: the next unwatched reel shows, unsubscribed channels stay gone, no seed-list crash (Duet polish), Dec 23

- **Change:** `SubscriptionFeedFilter`: watched reels and other groups drop out before each channel's newest reel is
  picked, so watching a channel's newest Short shows its next unwatched one instead of taking the channel off the
  shelf. `SubscriptionsViewModel` (at its 600-line ceiling): feed updates run one at a time, so a slow run that read
  the old chip can't write last. `ShortsFeedPager`: the session seeds are guarded (the UI's dwell note and a page load
  on the network thread could collide and throw), and an unsubscribed channel also leaves the channels still to
  visit, so its reels don't return a page later.
- **Why:** a review of Shorts data and the Subscriptions screen. Left for a ticket: the shelf's Shorts queue ignoring
  the selected group; a group chip matching any collaborator rather than the one an upload came through (needs the
  feed channel on `Video`); the seen gate off for thin pools after a cold open; collaboration uploaders ranked as
  subscriptions in the deep tiers; Shorts filed as videos from a stale Shorts-tab read; sorted channel Shorts without
  a byline; reserve writes out of order; chip saves out of order.
- **Upstream files:** `ui/screens/subscriptions/SubscriptionFeedFilter.kt`, `SubscriptionsViewModel.kt`,
  `data/shorts/feed/ShortsFeedPager.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 98. Music data: a fan edit is never a strong copy, shelves search this year, moved songs retry, versions keep their video (Duet polish), Dec 23

- **Change:** `SongIdentity.equivalence` (fork) rates two titles with different fan-edit markers (`RadioEdits.markers`:
  "Fixed", "with intro", "Bass Boosted" and the like) WEAK, so liking or remembering a fan edit no longer counts as
  the original song; sped up and slowed versions aren't markers and keep their own rules. `YouTubeMusicService`: the
  New releases shelf and the trending fallback search the current year instead of a hardcoded 2025.
  `MovedSongs.find`: a lookup that failed (offline, a timeout) is asked again later instead of being taken as "never
  moved" for the rest of the process. `MusicVideoMatching`: a live, remixed, sped up, slowed, acoustic, instrumental
  or nightcore song isn't switched to the original's official video.
- **Why:** a review of the music data folder and Bandit's Dec 23 complaint about fan edits. Left for a ticket:
  SoundCloud "Artist - Song" titles under the same artist; "Song - X Remix" read as artist "Song"; Bandcamp album pages
  crediting the label; motion artwork cache keys that ignore versions; offline track-detail lookups settled blank;
  Canvas errors cached as misses for 3 days; SoundCloud sets missing a failed batch; favorites saved read-then-write.
- **Upstream files:** `data/music/YouTubeMusicService.kt`, `data/music/moved/MovedSongs.kt`,
  `data/music/video/MusicVideoMatching.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 99. Downloads: no retagging of files Flow didn't write, notifications go with the row, a stopped job unwinds first (Duet polish), Dec 23

- **Change:** `RecoveredDownload.isRecovered` marks the rows the folder scan made ("Local" quality). `DownloadRetagger`
  never retags one, and `DownloadRepairPlanner` (fork) retags one only when its file carries Flow's own tag, so a
  yt-dlp file with a YouTube link in its comment keeps its tags and cover. `VideoDownloadManager.deleteDownload`
  dismisses the download's notification, so a deleted paused, failed or queued download stops showing Resume or Retry.
  `DownloadQueue` keeps a stopped job in a `stopping` map until it has unwound: a resume or a fresh download of the same
  video waits for it instead of running beside it, and the old job's cleanup no longer removes the new job's entry.
  `DownloadRunner` tells the list where a download stands when it starts and whenever it stops, so "Merging" and
  "Waiting for network" don't stick. `CollectionPlan`: a member the collection queues again owns its file again, so
  removing the collection with its files takes that song too.
- **Why:** a review of the download engine on Dec 23. Left for a ticket: half-loaded music playlists read as complete;
  a pause landing during a network hold restarting itself; a re-download with another format placing the old staged
  file; enqueue racing a just-started run; SABR fallback failing for good on a network drop; legacy partial cleanup not
  checking the download root; a download queued as the queue goes idle sitting at Queued until the next kick.
- **Upstream files:** `data/video/RecoveredDownload.kt`, `data/video/VideoDownloadManager.kt`,
  `data/video/downloader/work/DownloadRetagger.kt`, `DownloadQueue.kt`, `DownloadRunner.kt`,
  `data/video/downloader/collection/CollectionPlan.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 100. Lyrics: Refresh doesn't blank the lock screen, word-synced copies get their recheck, lines past the end are refused, "[mm:ss]" stamps read (Duet polish), Dec 23

- **Change:** `LyricsHelper.getLyrics`: a caller whose run a Refresh cancelled, with nothing left in memory, asks once more
  instead of returning nothing, so lock screen and notification lyrics come back after Refresh. `fetchLyrics`: an
  unverified word-synced copy no longer passes `alreadyShown = WORD` (which ended the run before any source was asked,
  on every play); the run really looks, only a word-synced answer may replace the copy, and a look that finds none marks
  it checked. A lookup with no song length doesn't remember "no lyrics" for a week. `LyricsChecks.hasReasonableTimestamps`
  refuses lyrics whose last line starts more than 20 s after the end, such as studio timing on a sped up version.
  `LyricsUtils`: LRC stamps without hundredths ("[01:23]", "[01:23.5]") are read instead of dropping their lines.
- **Why:** a review of the lyrics folder on Dec 23 (the Refresh race came from this branch's own commit 96f42ff3a). Left
  for a ticket: "[offset:]" in online LRC (the device-file path already applies it through the sync offset, so the fix
  belongs there, not in the parser); BetterLyrics, LyricsPlus and Unison not checking versions; "Artist - Song" video
  titles losing the song to the dash suffix; the shared run keyed by video only.
- **Upstream files:** `data/lyrics/LyricsHelper.kt`, `LyricsChecks.kt`, `LyricsUtils.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 101. Comments: Shorts "Show more replies" works, a sort change drops the old order's late pages, a failed Oldest walk keeps what it read (Duet polish), Dec 23

- **Change:** `ShortsViewModel.loadMoreCommentReplies`, wired in `ShortsScreen`, so "Show more replies" in a reel's
  comments loads instead of spinning forever. `CommentsPager` keeps a load generation and the Load more job: a reset
  (new sort, new video, clear) cancels a Load more in flight and drops its page, so Top's page 2 never lands under
  Newest and reel A's comments never land in reel B's sheet; a cancelled first page that finishes late no longer
  clears the next sort's spinner. A page that throws during the Oldest walk shows what was read, marked as cut short,
  instead of an empty "no comments" sheet.
- **Why:** a review of the comments folder on Dec 23. Left for a ticket: a failed Load more or replies request reads
  as the end (the repository turns failures into an empty page), so the list stops and a replies button can vanish;
  suggestions from an older query staying under newer text when a request fails.
- **Upstream files:** `data/comments/CommentsPager.kt`, `ui/screens/shorts/ShortsViewModel.kt`, `ShortsScreen.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 102. Music service: a paused song stays paused when its retry lands, the idle stop only waits for a retry the listener still wants, a swipe during a track gap keeps playing (Duet polish), Dec 23

- **Change:** `Media3MusicService.restartFailedItem` takes `resume` (default: the player's play-when-ready), so a song the
  listener paused while it waited to retry, or for the network, is prepared but not started when the retry lands; the
  audio renderer path, which pauses on purpose before its retry, passes `resume = true`. The background idle stop skips
  `stopSelf` for a pending retry or network wait only while the listener still wants playback, so a paused, failed song
  no longer keeps the service and its notification up for hours. `onTaskRemoved` counts a TrackGap pause between songs as
  playing when "keep playing after swipe" is on. Same line count (2192): one KDoc reflowed to make room.
- **Why:** a review of the service folder on Dec 23; the first two come from this branch's own idle-stop guard (commit
  89be625c5). Left for a ticket: the idle stop's bare `stopSelf` letting the paused notification come back (#1025 pattern;
  needs an `@OptIn` line the file can't take); headset Play after Close restoring the queue through a still-bound
  service; `pausedForMute` never expiring, so connecting headphones can resume; the headphone-resume marker race; a
  quality change possibly splitting a listen; resumed video-list items coming back as songs; splitting the file.
- **Upstream files:** `service/Media3MusicService.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 103. Backups and hides: a failed export over an old backup doesn't leave half a file, a re-import keeps the music mark, an unblock shows the channel again (Duet polish), Dec 23

- **Change:** `BackupCoordinator.exportTo` remembers the picked file's size and, when the export fails, deletes the file
  if it was empty or the failed export already rewrote it, so a half-written zip never sits under the old backup's name
  (a file the export never touched is still kept). `SubscriptionRepository.keepingLocalState` keeps a channel's
  `isMusic` mark through a re-import, as it already kept the bell. `HiddenContentStore.channelUnblocked`, called from
  `VideoFeedbackUseCase.unblockChannel` (snackbar Undo) and `TasteViewModel.unblockChannel`, takes the channel out of the
  hidden set, so Search, Channel and History show it again without a restart.
- **Why:** a review of the backup and engagement folders on Dec 23 (the export case came from this branch's commit
  3640b100e). Left for a ticket: a wrong passphrase ending the encrypted restore instead of asking again; a sealed
  backup's sign-ins lost when restored under another profile; NewPipe entries skipped or stored as "@handle" without a
  word; blocking from a live card storing a handle; un-liking a song leaving it in favourites and loved on Last.fm;
  device transfer leaving out blocked channels; the bus keeping only 8 events for a slow listener.
- **Upstream files:** `data/backup/BackupCoordinator.kt`, `data/local/SubscriptionRepository.kt`,
  `data/engagement/HiddenContentStore.kt`, `VideoFeedbackUseCase.kt`, `ui/screens/settings/taste/TasteViewModel.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 104. Transcripts and translation: no crash on lines that share a start, Lingva keeps blank lines (Duet polish), Dec 23

- **Change:** `TranscriptItem.Line.key` adds a hash of the line's text to its start time, so two transcript lines that
  start at the same moment no longer give the LazyColumn a repeated key, which crashed the transcript sheet.
  `TranslationServer.lingvaChunks` keeps empty lines (`"".chunked(n)` is an empty list), so lyrics, descriptions and long
  comments translated through a Lingva server keep their stanza and paragraph breaks.
- **Why:** a review of the transcript and translation folders on Dec 23. Left for a ticket: Lingva cutting a long line
  every 500 chars mid-word and rejoining with a newline; rolling VTT captions showing each line twice; json3 text losing
  anything between a "<" and a ">"; one global lock in MusicArtistLookup; localized view counts parsed wrong.
- **Upstream files:** `data/translation/TranslationServer.kt`, `ui/components/videoplayer/sheet/TranscriptItems.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 105. New-upload alerts ring again, once; one upload is stored once; auto backup says when it has no folder (Duet polish), Dec 23

- **Change:** `SubscriptionNotifications.showSubscriptionUpdates` no longer posts only what `recordNew` found new: the
  notification check seeds the feed, and the seed lists the upload in the inbox first, so entry 88's "ring once" filter
  (commit cda9075f8) silenced nearly every belled upload. Each video now rings once per process through an in-memory set
  of the last 500 posted, which still covers the periodic and immediate checks finding one upload. `NotificationRepository
  .recordNew` holds a Mutex across its check and insert, so two callers at once can't both store one upload.
  `AutoBackupWorker` posts the failure notification with "No folder selected" when a schedule has no folder, and each
  outcome cancels the other's notification, so "Auto backup failed" doesn't sit beside a later success.
- **Why:** a review of the notification workers on Dec 23; the silenced alerts were this branch's own regression. Left for
  a ticket: a restored backup's old last-seen uploads ringing a flood; a bell turned back on ringing for old uploads;
  `.partial` backup files whose provider adds an extension and are never cleaned; per-video notification ids overlapping
  fixed ids.
- **Upstream files:** `notification/SubscriptionNotifications.kt`, `notification/AutoBackupWorker.kt`,
  `data/local/NotificationRepository.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 106. Radio filter wording, search strips on later pages, a failed refill keeps its results, Explore grids hide what you hid (Duet polish), Dec 23

- **Change:** `SearchPagingSource` gives each strip an id that ends with its first item, since the parser's id only
  counts strips within one response and page 2's "Shorts" strip was dropped as page 1's; a refill request that fails
  after earlier ones kept results returns those results with the failed request as the next key (an error lost them
  on Retry, as they were already marked seen); a channel card's "Latest from" strip drops hidden videos.
  `CategoriesViewModel`'s "see all" grids leave out blocked channels and videos marked Not interested, read once per
  grid from `FlowNeuroEngine.feedExclusions()`. (Fork file, no entry needed: `RadioEdits` now also treats "Bass Boost"
  and 9D/16D spellings of 8D as fan edits, per Bandit's "yes filter".)
- **Why:** a review of the search paging and community folders on Dec 23. Left for a ticket: a failed reply load or
  sort change on post comments leaving a spinner or an empty list; the Music fallback for age-checked searches
  ignoring duration and date filters; channel search reading a failure as "no channels".
- **Upstream files:** `data/paging/SearchPagingSource.kt`, `ui/screens/categories/CategoriesViewModel.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 107. Resume and history: long mixes keep their length, a queue save finishes once begun, one bad search entry no longer wipes the history, auto-deleted searches stay gone (Duet polish), Dec 23

- **Change:** `ViewHistory.touchMusicEntry` keeps the stored length when the play passes 0, so a long mix opened from
  a list without a length still resumes where it stopped. `QueuePersistence.saveQueueDebounced` runs its write under
  `NonCancellable` once the debounce has passed: a cancel mid-write used to leave a newer queue on disk while this
  class still recorded the older one, so an undo back to it skipped its save as unchanged. `SearchHistoryCodec.decode`
  reads entry by entry and skips one that won't read, since the whole list read as empty and the next search wrote
  over it. `SearchHistoryRepository` drops auto-deleted searches when it writes the list (as `importSearches` already
  did), so switching auto-delete off doesn't bring them back.
- **Why:** a review of the history, queue and search history files on Dec 23. Left for a ticket: a song played in the
  music player turning its video's history row into a music row (owner call on which player decides); a new 0/0 row
  reading as an imported watch; the progress map replaying stale data after the app returns.
- **Upstream files:** `data/local/ViewHistory.kt`, `QueuePersistence.kt`, `SearchHistoryCodec.kt`, `SearchHistoryRepository.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 108. Subscriptions feed: a second refresh follows the first with its counter, scheduled streams stay scheduled, members-only uploads stay out of background seeds (Duet polish), Dec 23

- **Change:** `SubscriptionFeedRepository.runRefresh` publishes the cached feed with a 0-of-N counter before the network
  starts, so a refresh asked in the first seconds of another one (the tab opened right after the startup refresh)
  follows it with progress instead of finding nothing to follow and waiting out the whole sweep in silence (a regression
  from entry 88's queued refresh). `SubscriptionFeedMerger.mergeDuplicates` keeps `isScheduledLive` from a stored
  upcoming row, since the RSS copy can't tell a scheduled stream from a premiere; entry 88's fix didn't hold when RSS
  settled the channel. `seedFromNotificationCheck` leaves out paid and members-only titles with the same check
  (`RssSubscriptionService.isRestrictedTitle`) the feed's own fetch uses.
- **Why:** a review of the subscriptions folder on Dec 23. Left for a ticket: a refresh writing over durations filled in
  while it ran (persist rebuilds from the snapshot taken at the start); deleted or private videos and cancelled
  streams kept up to 60 days; premieres dated by creation once they air; collaborations re-added after an unsubscribe
  during the scan.
- **Upstream files:** `data/subscriptions/SubscriptionFeedRepository.kt`, `SubscriptionFeedMerger.kt`,
  `data/innertube/RssSubscriptionService.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 109. Video Home: a pull right as the first load lands takes effect, a chip's spinner stops on switching, the saved feed stays the new one while it waits (Duet polish), Dec 23

- **Change:** `HomeFeedLoader` reads whether to hold the new feed back after its exclusions read (a suspend
  this branch added in commit 880930a9e), so a pull made in that gap lands the feed instead of holding it behind cards the
  pull already cleared, which also left old cards stacked under the next feed. `HomeChipFeeds.select` clears the
  refresh spinner, which a cancelled chip refresh could leave on, since a cached chip loads nothing that clears it.
  `HomeWave2Discovery` and `HomeLateMerges` don't save the on-screen cached cards over the saved feed while a new feed
  waits behind them, so a killed app still opens on the new feed.
- **Why:** a review of the video Home folder on Dec 23. Left for a ticket: chip feeds keeping a video after Not
  interested or a block; refreshes from deep in the feed not scrolling to the top; an empty feed as a blank page;
  a failed chip refresh replacing a working chip feed; a pull settling a held feed that is hours old; Continue watching
  using a fixed 90% instead of the watched threshold; a refresh with no Shorts keeping the old shelf.
- **Upstream files:** `ui/screens/home/HomeFeedLoader.kt`, `HomeWave2Discovery.kt`, `HomeLateMerges.kt`, `chips/HomeChipFeeds.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 110. Music search: other sources don't search again on return, Retry asks a failed source again, downloaded marks survive a cleared box (Duet polish), Dec 23

- **Change:** `MusicSearchBody` passes the search id to `MusicSourcesSearchViewModel.search` (fork file), which keys its
  SoundCloud and Bandcamp search on the query and that id and keeps the last settled answer: coming back from an album
  or artist reuses it instead of flashing "Searching…" and risking a failure over songs already found, and a new
  submit of the same text (Retry) asks again only when a source failed (equal values never reached it before).
  `MusicSearchViewModel.clearSearch` keeps the downloaded ids, which come from a list that only sends changes.
- **Why:** a review of the music search files on Dec 23. Left for a ticket: the Songs chip waiting for the videos fill
  even when the catalog has the song; filled songs crediting the parsed artist with the re-uploader's channel id;
  switching Last.fm accounts leaving the Discover shelf empty; Home's playlist shelf ordering owned and saved together;
  an AI-filtered empty first page never loading the next; non-YouTube stubs asked of YouTube on every Playlists open.
- **Upstream files:** `ui/screens/music/MusicSearchBody.kt`, `MusicSearchViewModel.kt`.
- **Upstream PR:** none. **Re-apply or drop:** keep.

### 111. GLM leftovers, batch 1: music shelves and search, suggestions, blocks, legacy cleanup, TV captions (Duet), Dec 24

- **Change:** relay #66 items done by Duet on Bandit's word ("Do everything on GLM you can"):
  - 18.3 `MusicHomeLibraryViewModel`: a Last.fm account switch reloads the Discover shelf.
  - 18.4 Home's playlist shelf uses `orderedPlaylists` (own playlists before saved, as the Playlists page).
  - 18.5 `MusicSearchBody`: a page the AI filter empties reads the next one before "no results".
  - 18.6 `MusicSourcesResults.failed` (fork file): a SoundCloud or Bandcamp failure shows when YouTube has none and no error.
  - Y.6 and 18.9 `PlaylistDao.getMusicPlaylistStubVideos`: only 11-character, non-`local_` ids (a query change, no schema change).
  - C.4 `SearchScreenState`: kept suggestion rows are dropped once the text no longer starts with their query.
  - B.4 `VideoFeedbackUseCase.blockChannel`: refuses a bare @handle.
  - D.6 `LegacyDownloadRequest.discardPartialFiles` deletes only inside `downloadRoots()`.
  - 2.2 `TvPlayerScreen`: the CC button uses the stored caption language.
- **Left:** 17.6 is pinned by HomeHistoryFilterTest (PERCENT_90 keeps a 90% entry); D.5 needs a retry cap first
  (a stalling SABR fetch would loop as NETWORK, since fetched bytes clear the wait count).
- **Upstream files:** PlaylistDao, DownloadRunner, LegacyDownloadRequest, VideoFeedbackUseCase, MusicHomeLibraryViewModel,
  MusicSearchBody, SearchScreenState, TvPlayerScreen. **Upstream PR:** none. **Re-apply or drop:** keep.

### 112. GLM leftovers, batch 2: caption identity, Shorts deep tier, Songs chip wait, live chat status (Duet), Dec 24

- **Change:** relay #66 items:
  - 2.5 `SubtitleTracks.identity`: an online track with no vssId is told apart by its label too.
  - 9.4 `subscriptionReelChannelOrder`: reel posters that aren't subscriptions (collaborators) are left out.
  - 18.1 `MusicSearchFill.needsFill` (fork file) and `MusicSearchViewModel.searchSongs`: when the catalog already holds a
    song with every query word, the Songs page returns without waiting on the uploads search.
  - 10.2 `LiveChatBuffer.connecting` (fork files): a new chat read after coming back shows Connecting, not Connected.
- **Upstream files:** SubtitleTracks, SubscriptionDeepShortsLoader, MusicSearchViewModel. **Upstream PR:** none.
  **Re-apply or drop:** keep.

### 113. GLM leftovers, batch 3: Home chip feeds drop Not interested and blocked videos (Duet), Dec 24

- **Change:** relay #66 item 17.1. `HomeChipFeeds.drop` rewrites the shown chip feed and every cached one
  (`ChipResultCache.rewrite`, keeping each one's time to live) without the video or channel; `HomeViewModel` calls it
  from Not interested, block and unsubscribe. A chip feed left with nothing reads as `ChipFeed.Empty`.
  Also 12.2 (part): `MusicReplayAggregator` (fork file) counts distinct songs after `SongPlays.fold`, so one song heard
  as a video, an upload and a file counts once, as it shows once in the top list.
- **Upstream files:** HomeViewModel, chips/HomeChip, chips/HomeChipFeeds, chips/HomeChipPolicies. **Upstream PR:** none.
  **Re-apply or drop:** keep.

### 114. GLM leftovers, batch 4: post comment sorts, paused downloads stay paused (Duet), Dec 24

- **Change:** relay #66 items:
  - 14.2 `PostCommentsLoader.selectSort`: a failed sort change puts the order that was showing back (comments, next
    page, sort token), so the post isn't left empty and the same sort can be picked again.
  - D.2 (hold half) `DownloadDao.updateActiveItemsStatus` (a query, no schema change) and `DownloadRunner.holdOrNull`:
    a failure held for a retry moves only items still PENDING or DOWNLOADING, so a pause that landed meanwhile stands.
- **Upstream files:** PostCommentsLoader, DownloadDao, DownloadRunner. **Upstream PR:** none. **Re-apply or drop:** keep.

### 115. Bandit's Dec 23 calls: swap back, short album tracks, bedtime alarm after reboot, sped-up spellings, playlist repeats, history rows, Continue watching, un-like (Duet), Dec 24

Bandit answered the owner calls on relay #66 ("I think all of these seem fine, go"):
- **1.5** `MusicVideoPlanner.swapPosition`, used by `EnhancedMusicPlayerManager.replaceQueueTrack` in place of
  `positionWithin` (same line count): a place past the other version's end starts it from the top.
- **4.1** `LocalMediaVisibility`: a short file with an album tag and a track number isn't hidden as too short.
- **7.1** New `RescheduleRemindersReceiver` (BOOT_COMPLETED, TIMEZONE_CHANGED, TIME_SET) sets the bedtime alarm again;
  WorkManager reminders already survive, and the app's start runs the profile reconcile. Manifest adds the receiver and
  RECEIVE_BOOT_COMPLETED (WorkManager's manifest already merged it in).
- **R.4** `SongIdentity.RecordingWords` (fork file): `sped[\s-]*up`, `speed[\s-]*up`, `reverb(?:ed)?`. Stored song keys
  change only for those titles and only for new plays (the monthly listening stats keep what they stored); Bandit
  approved after the explanation.
- **Y.5** `PlaylistFileCodec.decode` keeps repeated ids; `PlaylistTransfer` drops repeats only for the fixed lists
  (Watch later, Saved Shorts, Liked). PlaylistFileCodecTest updated with Bandit's yes.
- **15.1** `ViewHistory.savePlaybackPosition`: a row already holding video progress stays a video row when its song
  plays as music.
- **17.6** `filterHomeHistory`: Continue watching drops what the watched setting counts as watched whether or not
  watched videos are hidden. HomeHistoryFilterTest updated with Bandit's yes.
- **B.5** `VideoEngagementUseCase` (optional `LikedMediaUseCase`): un-liking or disliking from the player also takes a
  liked song out of music favorites and un-loves it on Last.fm, as un-liking from Liked music does.
- **Left:** 6.1 (slice age needs manifest and restore UI work) and B.6 (transfer needs a small block store kept in step
  with every block) stay with GLM.
- **Upstream files:** AndroidManifest, VideoEngagementUseCase, ViewHistory, LocalMediaVisibility, PlaylistFile,
  PlaylistTransfer, EnhancedMusicPlayerManager, MusicVideoPlanner, HomeHistoryFilterResult, two tests.
  **Upstream PR:** none. **Re-apply or drop:** keep.

### 116. Video browse sources: apostrophe titles, playable Ubu and B98 picks, each source publishing as it answers, stale catalogs, slow starts (Duet), Dec 24

- **Change (fork files only):** Bandit asked to fix everything around the media sources work (c767351f8). From a review:
  - `QUOTED_ATTRIBUTE_VALUE` in NativeProviderAdapterSupport: alt, og:title, aria-label and poster alt read to their own
    closing quote, so "Don't Look Up" isn't cut to "Don" and "'Til Death" isn't dropped (ok.ru, Arte, B98, TokyVideo,
    Eastern European Movies).
  - Ubu and B98 catalog slugs are matched case-sensitively, as playback checks them, so nothing lists that can't play.
  - B98 plays the first stream URL the policy allows, JSON-LD first and then the page's <video src>.
  - NativeProviderCatalogDiscovery keeps each page's read time; search reads a source again after 2 hours (15 minutes
    for live sources). Pages read on tap are unchanged.
  - VideoBrowseViewModel discovers each native source in its own coroutine and publishes as each answers.
  - LiveRecipeLoader allows 8 s more for each extra page NFAJ (2), DVIDS and TokyVideo (1) read before the stream.
  - Red Bull's catalog fetch uses the suspending fetch, so leaving stops it.
- **Left:** Eastern European Movies labels its .mp4 as HLS (harmless while its rights gate is closed); AnantPlay's
  Ultimedia resolver still uses a blocking call; the view model's once-per-screen native attempt.
- **Upstream files:** none. **Re-apply or drop:** keep.

### 117. Media source follow-ups, a dated profile slice in master backups, and leftovers (Duet), Dec 24

- **Change:** Bandit said to keep going with every fix ("Yeah keep going do every fix you can").
  - Fork files: `OkHttpRecipePageFetcher` gains a cancellable `fetchSuspending`, and AnantPlay's four recipe resolvers
    (Versus Media, Red Bull, RetroStrange, Ultimedia) read through it, so leaving a stream stops its requests.
  - Fork files: `VideoBrowseViewModel` asks a native source again on a later search once its kept catalog has aged
    (`NativeProviderCatalogDiscovery.isFresh`), unless it failed (Retry still owns that) or is already being asked.
  - **6.1 (Bandit's call: keep and mark its age):** `ProfileSlices.writeSwitchSlice` marks a kept slice with
    `slice.zip.stale` when a switch couldn't replace it and clears the mark on the next good one. A master backup
    records those slices' times in the new optional `MasterManifest.savedAt` (older apps ignore unknown keys), and a
    restore adds "X comes back as it was on <date>" (new string `master_restore_dated`). New test:
    MasterManifestSavedAtTest.
  - **2.4** `SponsorBlockHandler.skip` marks as handled only the chain and the segments that end by the landing point,
    so a mute or skip-button segment running past it still acts.
  - **4.6** `LocalMediaStore`: on Android 8 and 9, songs get a folder id and name from their path, hashed as
    MediaStore hashes a video's bucket there, so folders aren't all "Unknown folder" and hiding a folder works.
  - **4.4** `LocalCovers`: a kept "no cover" mark is reopened when the song's folder changed after it, so art added to
    the folder later is found.
  - **8.5** `RefreshPlaylistAction` keeps the widgets refreshing in this process; the Playlist widget shows its spinner
    only for those, so a process killed mid-refresh no longer leaves a spinner for good. No new state key.
- **Left:** B.6 needs BackupRulesTest to classify a new transfer store (an existing test), so it waits on Bandit.
  Eastern European Movies' declared HLS format is pinned by NativeVideoProviderRegistryTest and stays with GLM.
  4.5 is pinned by LocalMediaReindexTest.
- **Upstream files:** BackupCoordinator, ProfileSlices, MasterBackupZip, SponsorBlockHandler, LocalMediaStore,
  LocalCovers, PlaylistWidget, RefreshPlaylistAction, strings.xml. **Upstream PR:** none. **Re-apply or drop:** keep.

### 118. Pickers show a stored value they don't list (Duet), Dec 24

- **Change:** 12.1. Autoplay countdown, long-press speed, audio language and subtitle language pickers add a stored
  value their list doesn't offer (an older build's or a restored one) in order, so the dialog marks what is in use.
  Showing it writes nothing (`withStored` in PlaybackOptions; `languageChoices(stored)` in PlaybackDialogs).
- **Left:** crossfade, pause fade and gap pickers: their labels round to whole seconds, so an extra 1.5 s entry would
  read as a second "1 s"; needs a finer label first.
- **Upstream files:** PlaybackDialogs, PlaybackOptions. **Upstream PR:** none. **Re-apply or drop:** keep.

### 119. Blocks and "Not interested" marks move to a new phone (Duet), Dec 24

- **Change:** B.6, Bandit's call ("Yes to both", Dec 24, which also OK'd editing BackupRulesTest).
  - New fork file `RejectionCarry` keeps blocked channels, blocked topics, "Not interested" videos and soft-suppressed
    channels in `flow_feed_rejections_v1.json` (library scope), written from `NeuroStorage.save` only when they change.
  - `data_extraction_rules.xml` device-transfer includes it for Default; other profiles' copies ride the existing
    `profile_library` include. Cloud backup is unchanged (settings only), and the engine still never leaves (#907).
  - `NeuroStorage.migrateLegacy`: a first start with no brain to load or migrate (a new phone) starts from the carried
    hides, as a fresh brain with nothing else learned. A reset brain is saved, so it never reseeds.
  - BackupRulesTest classifies the new store as library (edited with Bandit's yes), and the store inventory the
    StoreScopeGuardTest reads gets its row (test resource store_inventory.tsv). New test: RejectionCarryTest.
  - NeuroStorage stays at or under its line count (818 from 819). Blocked channel names come back through the existing
    backfill (#1325: local data first, then RSS).
- **Upstream files:** NeuroStorage, data_extraction_rules.xml, BackupRulesTest. **Upstream PR:** none.
  **Re-apply or drop:** keep.

### 120. Duration pickers show a stored value they don't list (Duet), Dec 24

- **Change:** the rest of 12.1. Crossfade and track gap labels show fractional seconds ("1.5 s", as pause fade already
  did), and the crossfade, pause fade and track gap pickers add a stored duration their list doesn't offer
  (`withStoredPositive` skips 0, which means unset there). Nothing is written.
- **Upstream files:** PlaybackDialogs, PlaybackOptions. **Upstream PR:** none. **Re-apply or drop:** keep.

### 121. Onboarding channels: a failed search says so, and double taps on Subscribe stay in order (Duet), Dec 24

- **Change:** 11.4. `ChannelSearch.search` throws `ChannelSearch.Failed` when the search itself didn't run, instead
  of returning an empty list. Onboarding shows "Couldn't search channels…" (new string
  `onboarding_channels_search_failed`, `OnboardingUiState.searchFailed`); Discover channels keeps its old behavior
  (catches it as no results). `OnboardingViewModel.toggleSubscription` runs one channel's subscribe and unsubscribe
  calls in order (`subscriptionJobs`), so a quick double tap can't leave the channel the opposite of what shows.
- **Upstream files:** ChannelSearch, OnboardingViewModel, OnboardingModels, ChannelsStep, DiscoverChannelsViewModel,
  strings.xml. **Upstream PR:** none. **Re-apply or drop:** keep.

### 122. Radio: lanes refill from the seed, reuploads count as the song, an ended queue asks again (Duet), Dec 24

- **Change:** Bandit's $90 round (Dec 24): R.1 to R.3 from #66.
  - **R.1** `MusicRadioSession` keeps the seed track (was its title only); a non-station refill gathers the
    SoundCloud, Bandcamp, Up next, files and taste lanes from it rather than the pool's last song, so a long radio
    stays near what it started from. YouTube's own continuation still follows the tail.
  - **R.2** `MusicRadioPlanner.keysOf`: a song's key as given plus the key an "Artist - Song" title names. The served
    memory and the blend's skip use every key, so a SoundCloud reupload of a song already played doesn't play again.
    `RadioLanes` also drops the seed's reuploads from SoundCloud related and Bandcamp recommended (`isSeed`,
    `SongIdentity.sameSong`), as the artist lanes already did. New test: MusicRadioServedKeysTest.
  - **R.3** A refill that leaves an ended queue with nothing new to queue tops up again, three tries at most
    (`REFILL_TRIES`, `topUp`, `deadEnded`), instead of leaving the radio stopped.
  - MusicRadioSession stays under its 766 lines (765): the tuned block and the two publish calls were folded.
- **Left:** publish still remembers picks the pool turned away (artist cap) as served.
- **Upstream files:** MusicRadioPlanner. **Upstream PR:** none. **Re-apply or drop:** keep.

### 123. Auto quality stays at 480p under Android's Data Saver (Duet), Dec 24

- **Change:** 1.1 from #66. `QualityManager` takes an optional `dataSaverOn` check (default off); Auto's streams are
  held to `VideoSizeCap.DATA_SAVER` (854x480) while it's on, unless nothing that small exists. A manual pick is
  untouched. `EnhancedPlayerManager` passes `NetworkState.isDataSaverOn` on the app context. Both files stay at their
  line counts (619 and 4174): two KDoc blocks and a comment were folded. New test: QualityDataSaverTest.
- **Upstream files:** QualityManager, EnhancedPlayerManager, VideoSizeCap. **Upstream PR:** none.
  **Re-apply or drop:** keep.

### 124. HTTP 429 and 5xx stop retrying forever (Duet), Dec 24

- **Change:** 1.3 from #66, in part. `StreamDenialRecovery` gives 429 and 5xx three reloads per video
  (`MAX_SERVER_RETRIES`, reset with the expiry counter); a fourth goes through the expired-stream path, which mints
  fresh URLs and ends with the usual error once its own limit is reached.
- **Left:** an unhandled status (400 and the like) still goes to the error screen, as PlayerErrorRecoveryTest pins. A
  manual quality still reloads on repeated network errors rather than stepping down: that overrides the viewer's own
  pick, so it is the owner's call.
- **Upstream files:** StreamDenialRecovery. **Upstream PR:** none. **Re-apply or drop:** keep.

### 125. Content widgets follow changes while their Glance session lives (Duet), Dec 24

- **Change:** 8.1 from #66. `widgetRenders(context, key)` (WidgetContentSync.kt) emits each time a content kind is
  rendered anew, from the signature the sync already stores before `updateAll`. Continue watching, On repeat,
  Downloads and Week load what they draw inside `provideContent` from it, so a live session no longer keeps the list
  or numbers it opened with. Images are worked out per list; Week reloads the artist portrait when it changes.
- **Left:** 8.3 (Now Playing position after a seek or speed change) needs Media3MusicService's widget hooks extracted
  first (over its ceiling).
- **Upstream files:** WidgetContentSync, RecentlyPlayedWidget, OnRepeatWidget, DownloadsWidget, WeekWidget.
  **Upstream PR:** none. **Re-apply or drop:** keep.

### 126. Radio reasons: no more "its name also says unknown", album echoes said as such (Duet), Dec 24

- **Change:** Bandit, Dec 24: "check the proper implementation and recommendation reasons, expand it and also fix the
  'song title also matches unknown' glitch". Untagged local files are titled "Unknown title" in the album "Unknown
  album", so any two of them echoed the word "unknown".
  - New fork file `RadioPlaceholders`: the names shown for missing tags ("Unknown artist", "Unknown album",
    "<unknown>", "Untitled", "Various artists"…).
  - `WildRadio`: a placeholder title or album has no words to echo, and "unknown" and "untitled" join the common
    words. A word the song's album shares, rather than its name, is marked (`RadioWhy.echoInAlbum`) and reads
    "its album also says …" (new string `radio_why_album_echo`).
  - `RadioLanes`: SoundCloud and Bandcamp never search for a placeholder artist, and the twin search leaves it out.
  - New test: WildRadioPlaceholderTest.
- **Upstream files:** strings.xml. **Upstream PR:** none. **Re-apply or drop:** keep.

### 127. A refresh of the same video keeps the quality you picked (Duet, #66 1.2), Dec 24

- **Change:** `setStreams` runs the per-video reset even when it reloads the video already playing (a refreshed or
  re-minted stream), and that reset dropped a manual quality pick, so Auto took over. `resetPlaybackStateForNewVideo`
  now notes whether the video is the same one and passes `keepPin` to `QualityManager.resetForNewVideo`, which keeps
  the pick (and fixed mode) only then; `selectSmartInitialQuality` starts a kept pick at the nearest stream at or below
  it. A new video still starts on Auto. EnhancedPlayerManager and QualityManager kept their line counts (two KDocs
  folded, one comment dropped). New test: QualityPinRefreshTest.
- **Upstream files:** EnhancedPlayerManager.kt, QualityManager.kt. **Upstream PR:** none. **Re-apply or drop:** keep.

### 128. Now Playing widget follows a seek (Duet, #66 8.3), Dec 24

- **Change:** the widget's progress ticker runs on from the last snapshot, and a seek published no new one, so the bar
  kept the old position until the next play, pause or song change. `Media3MusicService.onPositionDiscontinuity` now
  republishes the widget on a seek (the publisher already debounces), and `onPlaybackParametersChanged` does the same
  on a speed change, so the bar ticks at the new speed. The service kept its line count (two two-line comments folded).
- **Upstream files:** Media3MusicService.kt. **Upstream PR:** none. **Re-apply or drop:** keep.

### 129. Radio only remembers the picks that reached the pool (Duet, #66 R.3 rest), Dec 24

- **Change:** `MusicRadioSession.publish` remembered every pick as served, including the ones the pool's artist cap
  turned away, so those songs could never come back in a later refill. It now remembers only the picks the pool holds
  after the append or replace. The stale-generation drop folded into one line, so the file kept its line count.
- **Upstream files:** none (fork file). **Upstream PR:** none. **Re-apply or drop:** keep.

### 130. A tag read that times out isn't saved as "untagged" (Duet, #66 4.8), Dec 24

- **Change:** `DownloadTagReader.entries` turned its 10 s timeout into an empty list, which `LocalEmbeddedTags` saved as
  "no tags" until the file changed. It now throws `DownloadTagReader.TimedOut` (an IOException), which the library's
  read already treats as a failed read: nothing is kept and the next pass tries the file again. A read that finishes
  with no tags is still saved as before.
- **Upstream files:** DownloadTagReader.kt. **Upstream PR:** none. **Re-apply or drop:** keep.

### 131. A Short uploaded after the cached Shorts tab read isn't filed as a video (Duet, #66 9.5), Dec 24

- **Change:** `ChannelReelIndex` served its cached Shorts tab ids for six hours, so a Short uploaded after that read
  was filed as a regular video. A cached read now only answers for uploads it could have seen: a non-Short with an
  exact upload time after the read and not in its ids sends `markReels` and `reelIds` to a fresh lookup, and
  `markReelsIfCached` answers null (needs a lookup). A scheduled upload, or one dated after now, never counts, so it
  can't force a lookup on every call. Callers without videos behave as before. New test:
  ChannelReelIndexNewUploadTest.
- **Upstream files:** ChannelReelIndex.kt. **Upstream PR:** none. **Re-apply or drop:** keep.

### 132. The Now Playing ticker only runs for a widget that draws the bar (Duet, #66 8.4), Dec 24

- **Change:** the progress ticker re-rendered every placed Now Playing widget while music played, even the sizes that
  draw no bar (small, strip, square, short card). `NowPlayingLayout.drawsProgress(size)` says which sizes draw it (the
  poster, and a card tall enough for it), and the ticker starts only when a placed widget does, or when the launcher
  reports no size. New test: NowPlayingDrawsProgressTest.
- **Upstream files:** NowPlayingLayout.kt, NowPlayingProgressTicker.kt. **Upstream PR:** none. **Re-apply or drop:** keep.

### 133. Watch Later resume unfinished video, Dec 24

- **Change:** new pure `WatchLaterResume.kt` finds the most recently watched unfinished saved Watch Later video using
  existing `WatchProgress` rows (excludes live, Shorts, unavailable/members-only/unknown-length videos, barely started
  or watched rows, and entries without a known duration or 30+ seconds remaining). `PlaylistDetailScreen` derives the
  candidate from the existing `LocalVideoWatchProgress` store and passes title, progress and remaining time to the
  playlist header; the header shows a tappable M3 `Continue watching` card above Play all/Shuffle with a progress bar
  and remaining-time label, and tapping it opens the video through the existing playlist play route so the player
  resumes from saved history. Watch Later video rows also append the remaining-time label to their supporting metadata
  when progress is shown. Adds English strings and pure/UI tests; no ViewModel, database schema, preference, player,
  network or tracking changes.
- **Why:** quick way to resume an unfinished Watch Later video with progress and remaining time using existing watch
  history and resume behavior.
- **Gain:** UX only; O(n) local selection over the loaded Watch Later list on progress changes, no background work or
  measured perf claim.
- **Upstream files:** `ui/components/library/PlaylistDetailHeader.kt`,
  `ui/components/library/PlaylistVideoRow.kt`, `ui/components/shared/card/VideoCardState.kt`,
  `ui/screens/playlists/PlaylistDetailScreen.kt`, `ui/screens/playlists/PlaylistHeaderStateMapping.kt`,
  `res/values/strings.xml`; new `ui/components/library/WatchLaterResume.kt`, `PlaylistHeaderResumeTest.kt`,
  `WatchLaterResumeTest.kt`. **Upstream PR:** none. **Re-apply or drop:** keep selector/card/row label/strings and
  tests; drop removes `WatchLaterResume.kt`, header and row additions, mapping/screen wiring, strings and tests,
  restoring the playlist screen/header/row unchanged.

### 134. Watch Later "Time to spare" filter, Dec 24

- **Change:** new `WatchLaterTimeBudget.kt` adds a Watch Later-only M3 filter-chip row under the header/sort area
  with `Any length`, `5 min`, `15 min`, `30 min`, and `1 hr` budgets. Strict budgets use an unfinished video's
  remaining time (when existing progress is resumable) and otherwise its full duration; live, upcoming/scheduled,
  members-only, catalog-only, and unknown-duration rows are excluded from timed results. Filtered lists also drive
  the playlist queue (Play all, Shuffle, row taps, Pick for me, resume card) and show an honest empty state when
  nothing fits; search and existing `NoLimit` behavior stay intact. Added `WatchLaterTimeBudgetTest` and
  `WatchLaterTimeBudgetRowTest`; no ViewModel, schema, preference, player, network or tracking changes.
- **Why:** port of the pending Video branch's owner-requested filter feature grounded in the Flow Ultra spec's
  "Worth Your Time / Five Minutes to Spare" and "remaining runtime for a resumed item" guidance.
- **Gain:** UX only; O(n) local filtering with local remaining-time calculation, no background work or measured perf
  claim.
- **Upstream files:** `ui/screens/playlists/PlaylistDetailScreen.kt`, `ui/screens/playlists/PlaylistDetailList.kt`,
  `res/values/strings.xml`; new `ui/components/library/WatchLaterTimeBudget.kt`; test only otherwise.
- **Upstream PR:** none. **Re-apply or drop:** keep budget enum/filter row/screen wiring/strings/tests; drop removes
  `WatchLaterTimeBudget.kt`, the screen/list additions and strings, restoring the playlist screen/list unchanged.

### 135. History progress filter, Dec 24

- **Change:** new `HistoryProgressFilter` (`All`, `Unfinished`, `Finished`) filters History by watch progress using the
  shared `WatchedThreshold.ALMOST_FINISHED` rule; unfinished needs started progress (`position > 0` and known duration)
  below the watched threshold. `HistoryViewModel` exposes the filter state and combines it into `displayEntries`;
  `HistoryFilterRow` adds an M3 progress dropdown chip (All progress/Unfinished/Finished), and English strings are
  added. No schema, preference, player or network changes.
- **Why:** port of the pending Video branch's owner-approved visible feature supporting the spec's "Finish What You
  Started" and honest progress distinctions.
- **Gain:** UX only; local filtering off-main in the existing ViewModel flow.
- **Upstream files:** `ui/screens/history/HistoryViewModel.kt`, `ui/screens/history/HistoryScreen.kt`,
  `ui/components/library/HistoryComponents.kt`, `res/values/strings.xml`; test only otherwise.
- **Upstream PR:** none. **Re-apply or drop:** keep enum/state/UI wiring/tests; drop removes the progress filter branch,
  chip and strings, restoring History filters.

### 136. Spoiler-safe Watch Later viewing, Dec 24

- **Change:** adds profile-scoped `hide_spoilers` preference (default off), a Content > Watch later "Hide spoilers"
  switch, and shared `LocalVideoCardPreferences.hideSpoilers`. `SpoilerGuard.kt` masks Watch Later rows whose history
  row has no watch progress yet: title, channel line, metadata, and artwork are replaced with "Hidden to avoid
  spoilers" and a visibility placeholder until the viewer taps reveal; tapping a masked row reveals it instead of
  opening it. Started, finished, and imported-history rows remain visible. Adds English strings, settings index entry,
  and `SpoilerGuardTest`/`PlaylistSpoilerGuardTest`; `DevicePreferencesSplitTest` still expects 312 profile keys, so the
  new key needs an owner decision before that existing test can be updated (currently restored intact and failing:
  actual inventory is 152 device keys, 313 profile keys). No schema, player, network or tracking changes.
- **Why:** port of the pending Video branch's owner-approved visible spoiler-safe viewing; masks later saved-episode
  titles and artwork according to the active profile.
- **Gain:** UX only; one preference read through existing card state, no per-row collectors or background work.
- **Upstream files:** `data/local/PlayerPreferences.kt`, `ui/components/shared/card/VideoCardState.kt`,
  `ui/components/library/PlaylistVideoRow.kt`, `ui/screens/settings/content/ContentSettingsScreen.kt`,
  `ui/screens/settings/content/ContentSettingsViewModel.kt`, `ui/screens/settings/index/ContentIndex.kt`,
  `res/values/strings.xml`, `DevicePreferencesSplitTest.kt`; new `ui/components/library/SpoilerGuard.kt`; test only
  otherwise.
- **Upstream PR:** none. **Re-apply or drop:** keep preference/UI wiring/guard/tests; drop removes `SpoilerGuard.kt`,
  the setting, card preference field, row masking and strings, restoring Watch Later rows and the preference count.

### 137. Recap spoiler guard, Dec 24

- **Change:** `RecapScreen` and `RecapStoryScreen` default to hiding spoilers with a visible `Hide spoilers` chip /
  visibility toggle; `RecapListCards` (`RankCard`, ranked rows, discoveries, passed-on, library searches, history),
  story pages, and the share poster mask ranked titles, art, details, and channel/artist names behind
  `Hidden to avoid spoilers` until the viewer reveals them. Adds pure `rankRowTitle`/`rankRowImageUrl`/`rankRowDetail`
  policy helpers, `RecapSpoilerPolicyTest`, and English `recap_hide_spoilers`/`recap_show_spoilers` strings (reusing
  `spoiler_hidden_title`). No schema, preference, network or tracking changes.
- **Why:** port of the pending Video branch's owner-approved visible feature implementing the spec's "avoid spoilers
  in titles, artwork and recaps" rule.
- **Gain:** UX only; local composition state, no new collectors or background work.
- **Upstream files:** `ui/screens/recap/RecapScreen.kt`, `ui/screens/recap/RecapListCards.kt`,
  `ui/screens/recap/story/RecapStoryScreen.kt`, `ui/screens/recap/story/StoryPageContent.kt`,
  `ui/screens/recap/story/StoryShareCard.kt`, `res/values/strings.xml`; new
  `ui/screens/recap/RecapSpoilerPolicy.kt`; test only otherwise.
- **Upstream PR:** none. **Re-apply or drop:** keep policy, screen/story masking and strings/tests; drop removes the
  policy file, masking parameters/controls, strings and tests, restoring Recap content.

### 138. Home "Forgotten subscriptions" shelf, Dec 24

- **Change:** new pure `forgottenSubscriptionPicks` reads the already-loaded local subscription feed and picks one older
  upload (oldest first, up to 8) from each followed channel that has no card on the current Home feed, excluding
  watched, hidden, live/upcoming/scheduled, Shorts, members-only, catalog-only and on-screen videos.
  `HomeUiState.forgottenSubscriptions` is populated during the existing Home load (no extra network), carried with a
  held cold-start feed and filtered when content is hidden, and `HomeFeedGrid` renders a horizontal
  `ForgottenSubscriptionsShelf` after Continue Watching/before Shorts, opening cards through the existing video click
  route. Adds strings and `HomeForgottenSubscriptionsTest`; no ViewModel constructor, schema, preference, player,
  impressions or network changes.
- **Why:** port of the pending Video branch's owner-approved visible feature from the spec's "Forgotten Subscriptions ·
  Independent" and "While You Were Away · Catch Up" Home experiences.
- **Gain:** UX only; one linear pass over the already-loaded subscription feed, no additional requests or ranking work.
- **Upstream files:** `ui/screens/home/HomeUiState.kt`, `ui/screens/home/HomeFeedLoader.kt`,
  `ui/screens/home/HomeFeedRow.kt`, `ui/screens/home/HomeFeedGrid.kt`,
  `ui/components/home/ContinueWatchingShelf.kt`, `res/values/strings.xml`; new
  `ui/screens/home/HomeForgottenSubscriptions.kt`, `ui/components/home/ForgottenSubscriptionsShelf.kt`; test only
  otherwise.
- **Upstream PR:** none. **Re-apply or drop:** keep helper/state/grid row/shelf/strings/tests; drop removes the field,
  selection call, row enum/branch, shelf file and strings, restoring Home.

### 139. Ranked Last.fm discovery seeds and pick explanations, Dec 24

- **Change:** `LastFmDiscovery` plans up to three seeds from recent heavy rotation plus rediscovered dormant tracks
  (anchor, different recent artist, dormant artist, deterministic fallback), skips hidden and rested seeds, requests
  similar tracks per seed, ranks candidates in new `LastFmDiscoveryRanking.kt` (recent/older overlap, distinct seed
  support, anchor retention, early artist spread, deterministic ties), resolves with bounded searches, filters
  hidden/rested results, and caches picks by seed plan for `LAST_FM_DISCOVERY_TTL_MS` as
  `LastFmDiscoveryPick(track, seeds)`. Adds read-only `hiddenArtistKeysNow` and `restedTrackIds` helpers on
  `MusicBrainEngine`; discovery cards gain supporting seed explanations, play-all and an overflow menu;
  `MusicHomeLibraryViewModel` stores picks and rethrows cancellation. Updates `music_home_lastfm_discover_subtitle` and
  adds `lastfm_because_you_played`. New coverage lives in `LastFmDiscoveryCacheTest` and
  `LastFmDiscoveryRankingTest`; original `LastFmDiscoveryTest` is preserved intact with `discoveryPicks` retained.
- **Why:** stronger Last.fm discovery grounded in recent and dormant listening, with an honest explanation and no
  extra searches per seed.
- **Gain:** no measured performance claim; ranking and filtering are local and searches stay bounded per chunk.
- **Upstream files:** `data/recommendation/music/MusicBrainEngine.kt`, `data/scrobble/LastFmDiscovery.kt`,
  `ui/components/music/item/MusicCollectionCard.kt`, `ui/components/music/section/MusicHomeLibraryShelves.kt`,
  `ui/components/music/section/MusicHomeSections.kt`, `ui/screens/music/MusicHomeLibraryViewModel.kt`,
  `res/values/strings.xml`; new `data/scrobble/LastFmDiscoveryRanking.kt`; test only otherwise.
- **Upstream PR:** none. **Re-apply or drop:** keep ranking, seed plan, cache, supporting text and strings/tests; drop
  removes `LastFmDiscoveryRanking.kt`, restores the previous simple Last.fm picker and card text.

### 140. Queue-all action on the Last.fm discovery shelf, Dec 24

- **Change:** adds `MusicSectionAction.AddToQueue` with the PlaylistAdd icon and `queue_add_all` string, carries
  `onSongAddToQueue` through `MusicShelf`/`MusicTrackCardShelf` secondary actions, `MusicHomeFeed`,
  `EnhancedMusicScreen`, and both phone and TV music routes, calling `musicPlayerViewModel.addToQueue(tracks)` for the
  discovery shelf's tracks.
- **Why:** let the viewer queue the whole Last.fm discovery shelf from its header.
- **Gain:** UX only; no background work or measured performance claim.
- **Upstream files:** `ui/MusicNavigation.kt`, `ui/components/music/header/MusicSectionHeader.kt`,
  `ui/components/music/section/MusicHomeFeed.kt`, `ui/components/music/section/MusicHomeLibraryShelves.kt`,
  `ui/components/music/section/MusicHomeSections.kt`, `ui/components/music/section/MusicShelf.kt`,
  `ui/screens/music/EnhancedMusicScreen.kt`, `ui/tv/navigation/TvMusicRoutes.kt`, `res/values/strings.xml`.
- **Upstream PR:** none. **Re-apply or drop:** keep `AddToQueue`, `secondaryAction` plumbing, route handler and string;
  drop removes the action and restores the header/shelf signatures.

### 141. Honest short-query media search matching (ULTRA-075), Dec 19

- **Change:** normalized media search queries shorter than four characters no longer use
  arbitrary prefix, mid-word substring or all-words substring matching. One-character queries
  only match an exact field; two- and three-character queries only match an exact field or a
  whole word token; four-character and longer queries keep the existing exact, prefix, word
  prefix, substring and all-words ranking, including stable catalog order and grouping. New
  focused tests cover `Alf` against the Ubu artist-index names and the Red Bull
  `Sofia: A Story of the Half-Day Ticket` record, exact and whole-word `ALF` results, metadata
  and category filtering, long-query `McDavid` substring compatibility, and the ViewModel's
  no-match state after both native and Red Bull discovery. No UI, provider fetch, playback or
  schema behavior changes.
- **Why:** after nightly 233, local search for `Alf` returned misleading matches because
  `/film/` artist directory entries (`Pierre Alferi`, `Alfred Clah`, `Marilyn Halford`,
  `Alfred Jarry`, `Alfred Leslie`) are indexed by the existing Ubu adapter and Red Bull's
  `Half-Day` title matched the substring inside `Half`. The actual TV show `ALF` is absent from
  all fixed first-page catalogs, so local filtering alone cannot make that title appear. An
  online provider search path is still required to fetch query-specific results.
- **Gain:** short unrelated matches no longer masquerade as `Alf` results; `Alf` stays an honest
  empty state until a real title is supplied, and longer searches retain observed behavior. No
  performance claim, no claim of restored provider coverage, and Ubu artist-directory entries
  remain indexed for explicit artist-name searches until provider query search replaces them.
- **Upstream files:** `data/video/browse/MediaCatalogSearch.kt`, new tests
  `data/video/browse/MediaCatalogSearchRelevanceTest.kt` and
  `ui/screens/video/MediaSearchNoMatchViewModelTest.kt`, `docs/ultra/divergence-log.md`.
- **Upstream PR:** none. **Re-apply or drop:** keep the short-query whole-token rule and its
  regression tests; drop restores the noisy prefix/substring matches while leaving provider
  search architecture unchanged.

### 142. Submitted online movie and TV catalog search in Media (ULTRA-075), Dec 19

- **Change:** the Media (`VideoBrowse`) search field now submits to the keyless online movie and
  series catalog when the keyboard Search action fires. Submitted online results replace the
  local/static recipe list for that query instead of mixing with it; local filtering and
  Red Bull/native discovery remain unchanged until a query is submitted. The online state is
  modelled separately as idle, loading, complete empty, partial failure and failure-only with
  retry, and stale search or provider lookups are cancelled and generation-guarded. Selecting an
  online title lazily fetches its catalog detail and probes provider page templates; detail
  metadata episodes populate a season/episode picker, each episode selection probes episode
  pages separately, duplicate lookups are deduplicated/cached, and title-page evidence is shown
  apart from episode evidence. Provider rows are informational only: every match reports
  playback as not resolved and exposes no play action. `OnlineMediaSearch` is provided as a
  Hilt singleton over the existing credential-free `@MetadataClient` OkHttp client; default
  English strings and focused state, ViewModel and Compose UI tests were added.
- **Why:** the Media search surface previously searched only fixed local/indexed catalogs, so
  query-specific movies and TV series could not appear. The existing online search backend
  already returns movie and series metadata and provider-page evidence, but no screen invoked it
  and no UI separated honest empty/partial/error or episode evidence from playback availability.
- **Gain:** a submitted Media query yields real online movie and series results with explicit
  empty, partial and retryable failure states, lazy provider-page evidence, metadata episode
  selection and no false play affordance. No performance or provider-coverage claim; live
  network coverage still depends on the configured public provider templates and catalog
  availability.
- **Upstream files:** `di/VideoBrowseModule.kt`,
  `ui/screens/video/{VideoBrowseViewModel,VideoBrowseScreen,VideoBrowseSearch,VideoEntryLabels}.kt`,
  new `ui/screens/video/VideoBrowseOnlineSearch*.kt` and
  `VideoBrowseOnlineProviderEvidence.kt`, `res/values/strings.xml`, new tests
  `ui/screens/video/VideoBrowseOnlineSearch{ViewModel,Ui}Test.kt`, and
  `docs/ultra/divergence-log.md`. The backend `OnlineMediaSearch` files were consumed as-is and
  not edited here.
- **Upstream PR:** none. **Re-apply or drop:** keep the submitted-query online path, its
  non-playable provider evidence states and its tests; drop restores local-only Media search and
  removes the online Hilt provider and strings.

### 143. Verified native playback from online Media titles (ULTRA-075), Dec 19

- **Change:** selecting a submitted online movie or episode now also resolves its exact identity
  against the already recovered native provider catalogs. An exact normalized title/alias match
  (case/diacritics folded, apostrophes and periods dropped, other punctuation collapsed) and, for
  series, an exact season/episode match on a currently playable native record produces a verified
  Play candidate carrying the typed native input and matched content id. Play reuses the existing
  `prepareRecipePlayback` and `live/recipe` route, which revalidate the cached record and stream
  URL through the existing native adapters. No stream URLs are stored or guessed in the browse
  layer. Non-exact matches, clips, episodes used as movies, live-only providers, the baseline
  `NativeVideoProvider.rightsReviewRequired` provider (Eastern European Movies, not a new blanket
  gate), missing catalogs, missing B98 episode numbers and unavailable records never produce a Play
  candidate; they are reported with explicit gap reasons.
  Online providers without a native Flow adapter are listed as `NO_NATIVE_PLAYBACK_ADAPTER` with
  episode-specific missing/unconfirmed/error gaps separately from direct native candidates.
  Provider catalogs have no release-year field, so a title year is surfaced as an unverified-release
  limitation instead of being matched. ArrowTV's supplied TV and episode deeplinks were added to
  the online provider directory; it remains non-playable because it has no native adapter and no
  verified movie URL template. 7Movies already had verified movie/series/episode page templates
  and remains non-playable for the same reason. No YouTube fallback was added and no provider
  probing was repeated.
- **Why:** the online Media search added in #141 surfaced provider pages but could not start an
  existing native Flow playback path even when a recovered native catalog carried the exact title
  or episode. Playback had to remain honest about missing adapters, missing episode identity and
  unverified pages rather than substituting web playback, external apps or guessed streams.
- **Gain:** users can start native playback directly from an online movie or series/episode result
  when an exact playable native catalog record exists, while every unresolved provider and exact
  gap is visible. No performance claim. Native TV episode coverage remains limited to providers
  that expose season/episode identity in their recovered catalog; B98 records currently lack those
  fields, ArrowTV and 7Movies have no native playback adapter, and year matching remains
  unverified.
- **Upstream files:** `data/video/browse/{OnlineMediaPlayback,OnlineProviderDirectory}.kt`,
  `ui/screens/video/{VideoBrowseOnlineSearchController,VideoBrowseOnlineSearchState,VideoBrowseOnlineSearch,VideoBrowseOnlinePlayback,VideoBrowseViewModel,VideoBrowseScreen,VideoEntryLabels}.kt`,
  `res/values/strings.xml`, new
  `data/video/browse/OnlineMediaPlaybackTest.kt`, updated
  `ui/screens/video/{VideoBrowseOnlineSearchViewModelTest,VideoBrowseOnlineSearchUiTest}.kt`,
  `docs/ultra/divergence-log.md`.
- **Upstream PR:** none. **Re-apply or drop:** keep exact identity playback resolution, explicit
  gap reporting, the Play route wiring and focused tests; drop restores informational-only online
  provider rows with no native playback from online search.

### 144. Native episode playback from online search: ArrowTV route and official fallback (ULTRA-075), Dec 19

- **Change:** selecting an episode of a submitted online series now plans real playback through a
  two-tier facade, resolved on demand at selection time and again at tap time, with no WebView.
  Tier 1 (provider-native): providers whose page matched are looked up in a new
  `ProviderNativeAdapterRegistry`; the one implemented adapter, `ArrowTvEpisodeAdapter`, runs the
  b40c00b8 episode route (ArrowTV's own player family: episode-addressed JSON grant behind its
  documented public embed referer, fMP4 HLS on the media host) and must pass every gate before
  anything is called playable — exact-episode identity (the grant's own S/E marker or the catalog
  episode name, a different marker is a hard reject), plausible single-episode duration, a
  completed VOD media playlist whose summed EXTINF matches the grant duration within 10%, and a
  first segment whose bytes are MPEG-TS or fMP4 (never content types; the route serves valid fMP4
  as `image/jpeg`). A 404 is the route's "episode not found" and never substitutes a neighbor.
  Tier 2 (official fallback, only when no provider resolved): `OfficialEpisodeResolver` reads
  keyless public YouTube search/oEmbed/watch pages and resolves only a configured official
  channel's verified full upload of the exact episode; clips, previews, compilations, fan
  channels, unlisted/live/unplayable videos and different episodes are rejected with recorded
  reasons, so YouTube is never offered while a native source holds and never stands in for a
  missing episode. Identity is corrected from the earlier scratch wiring: b40c00b8 is ArrowTV's
  route, registered under and attributed to the `arrowtv` provider id; 7Movies (2beac6d9) keeps no
  adapter (its playback-token route is gated on browser session state the app does not hold) and is
  never credited with an ArrowTV-route resolution. The resolved HLS master is never stored or
  routed: the browse row carries a typed
  `VideoRecipePlaybackRequest(b40c00b8, Episode(TV_SERIES, tmdb, s<season>e<episode>, episodeName))`
  through the existing `prepareRecipePlayback` and transient `live/recipe` route (one new optional
  `recipeEpisodeName` query arg, `kind=episode`), and `LiveRecipeLoader.startEpisodeRouteRecipe`
  re-resolves the grant live on tap (12 s deadline, revision-guarded), re-runs the identity gates
  from the request's own typed args, checks the stream URL against the recipe playback allowlist
  and plays through the existing strict `OkHttpDataSource` factory, which now also sends the
  b40c00b8 policy's documented public referer. The episode grant policy lives in the house
  `VideoRecipeRequestPolicies` (page rules for the grant host, playback rules for the media host)
  so the route fetcher (new `OkHttpEpisodeRouteFetcher` on the shared strict client builder,
  redirect-rejecting interceptor, bounded bodies, referer and Range headers only) and the playback
  data source share one allowlist. The official fallback resolves to the platform video id and
  opens through Flow's existing native player path (`onVideoClick`) exactly like the existing
  official catalog picks. The UI reports the playable row (title, explicit source attribution,
  evidence, Play), one line per matched provider's tier outcome and the fallback's verdict; a
  missing episode stays missing with both tiers stating why. Providers whose adapter ran are no
  longer double-reported as `NO_NATIVE_PLAYBACK_ADAPTER` page gaps.
- **Why:** the online Media search could show provider page evidence but never start playback for
  a selected episode; the recovered b40c00b8 route is episode-exact, keyless and byte-verifiable,
  and the official fallback covers series the route lacks (verified 2026-12-19: five of seven
  priority shows' S1E1 resolve through the provider route, Haha You Clowns S1E1 through the
  attributed official fallback, and every missing/rejected control states both tiers' reasons).
- **Gain:** a feature and an honesty fix; no performance claim. One bounded plan per selected
  episode (cached per title+episode like the existing lookups; the adapter's four route requests
  and the fallback's bounded public pages run only for that cause), and tap-time re-resolution
  only on an actual Play tap. Not yet measured on device beyond the single approved S1E1
  acceptance run (footage, progress, attribution confirmed on the isolated API 35 AVD).
- **Upstream files:** new
  `data/video/browse/{OfficialEpisodeModels,EpisodeRouteFetcher,OkHttpEpisodeRouteFetcher,EpisodeRouteParsers,OfficialEpisodeMarkers,YouTubePublicPageParsers,OfficialEpisodeResolver,OfficialEpisodeDirectory,ArrowTvEpisodeAdapter,ProviderNativeAdapterRegistry,EpisodePlaybackFacade,ProviderRouteEvaluationRecords,EpisodeRoutePlayback}.kt`;
  touched `data/video/browse/{VideoBrowseContract,VideoRecipePlayback,VideoRecipeRequestPolicy,OnlineMediaPlayback,OnlineProviderDirectory}.kt`,
  `di/VideoBrowseModule.kt`,
  `ui/screens/live/{LiveRecipeResolution,LiveRecipeLoader,LiveRecipeModels,LiveRecipeRouteState,LiveStreamRoute,LiveStreamViewModel}.kt`,
  `ui/screens/video/{VideoBrowseOnlineSearchController,VideoBrowseViewModel,VideoBrowseScreen,VideoBrowseOnlineSearch,VideoBrowseOnlinePlayback,VideoEntryLabels}.kt`,
  `res/values/strings.xml`, new tests
  `data/video/browse/{EpisodePlaybackTestFixtures,OfficialEpisodeMarkersTest,YouTubePublicPageParsersTest,ArrowTvEpisodeAdapterTest,OfficialEpisodeResolverTest,EpisodePlaybackFacadeTest,EpisodeRoutePlaybackTest}.kt`
  and `ui/screens/live/LiveEpisodeRouteTest.kt`, extended
  `data/video/browse/OnlineMediaPlaybackTest.kt` and
  `ui/screens/video/VideoBrowseOnlineSearchViewModelTest.kt`,
  `docs/ultra/divergence-log.md`.
- **Upstream PR:** none. **Re-apply or drop:** keep the facade, adapter, typed episode route and
  tier reporting; drop removes the episode plan from the online lookup, the `kind=episode` route
  branch, the b40c00b8 policy entry and the new packages, restoring informational-only provider
  rows. No schema, storage, player ownership or media-session change is involved.

### 145. Isolated resolver native lab modules, CLI and fixture harness, Dec 24

- **Change:** port the resolver lab modules onto the Dec 24 integration base as isolated, opt-in
  experimental modules only: new `:resolver-native` Kotlin/JVM shared library with the proposed
  `io.github.aedev.flow.data.video.resolution` contracts, owner admission boundary, grant store,
  fixture-scoped adapters and fixture runtime; new `:resolver-cli` JVM application over that
  library; new test-only `:resolver-harness` Android app (`dev.flowtest.resolver.native`, zero
  permissions, Media3 manifest permissions stripped) with parser, paired non-UI and silent-video
  instrumentation suites; new owned synthetic `resolver-fixtures/`; and
  `docs/ultra/resolver-native-lab.md`. Root changes gate the three modules in
  `settings.gradle.kts` and the resolver Kotlin Spotless targets behind `-PflowResolverLab=true`
  (default off), so ordinary app builds and lint do not configure or format the lab. Includes the donor
  fixes: earliest non-negative ticket/candidate exclusive event end in `ResolutionOwner` and
  `FixtureRuntime` with `EventEndExclusiveTest`, and the silent-video suite teardown/timeout
  release guard. No `app/`, production player, schema, dependency catalog or production wiring
  change.
- **Audit:** fixtures are synthetic (`Synthetic Cartography` works, reserved `.invalid` URLs and
  owned generated video-only MP4/HLS/DASH media verified by hashes); no private titles, captures,
  third-party source, credentials, host paths or dependency/build binaries included. The donor's
  host-specific build note was removed from `resolver-native/README.md`.
- **Why:** owner-approved development-phase shared resolver library, CLI and paired fixture
  harnesses, kept isolated for independent review without touching production resolution,
  playback or provider access.
- **Gain:** not measured on device; JVM fixture/CLI tests cover 60 synthetic cases forward and
  reverse (44 candidate assets), and harness unit/instrumentation sources compile without adding
  Android prerequisites to ordinary app builds. Device/engine results remain explicitly
  unverified until review and supervised execution.
- **Upstream files:** `settings.gradle.kts`, `build.gradle.kts` (plus new fork-only modules,
  fixtures and docs).
- **Upstream PR:** none.
- **Re-apply or drop:** delete `resolver-native/`, `resolver-cli/`, `resolver-harness/`,
  `resolver-fixtures/` and `docs/ultra/resolver-native-lab.md`, then revert the two root
  property-gated includes/targets and this entry.

### 146. Internet Archive and NASA native video sources, Dec 24

- **Change:** added two public native media sources with strict per-provider allowlists:
  - `InternetArchiveNativeAdapter` lists `collection:feature_films AND mediatype:movies` through
    `archive.org/advancedsearch.php` and re-derives a direct `.mp4` from `/metadata/<id>` using the
    item's `server` (or `d1`/`d2`) and `dir`; playback requires a matching identifier, `mediatype:movies`,
    the `feature_films` collection, no access restriction, and a non-private MPEG-4/H.264 `.mp4`.
  - `NasaNativeAdapter` lists NASA Image and Video Library video clips through
    `images-api.nasa.gov/search?media_type=video&q=NASA` and re-derives a direct MP4 from
    `/asset/<nasa_id>`, preferring `~medium.mp4` before other MP4 renditions and requiring the asset path
    to match the requested NASA id.
  - `NativeVideoProvider` is a class with the original ten `entries` plus an `allProviders` list that adds
    `INTERNET_ARCHIVE` (`7f3a9c2e5b41`) and `NASA` (`2c8e4d9a6f13`); the registry exposes both lists and
    resolves the new recipe ids, policies, formats and adapters. Production browse discovery, search-index
    rebuilds, strict URL lookups and online title resolution iterate `allProviders`, while the legacy
    `entries`/`registry.providers` views keep existing target tests unchanged.
  - Added the archive/nasa request policies and offline tests in `NativeSourceExpansionTest`,
    `NativeExpandedProviderRegistryTest` and `NativeExpandedProviderTestFixtures`.
- **Why:** add public-domain and public-agency film sources to native browse search and playback without
  loosening host/path allowlists or touching player wiring.
- **Gain:** two additional public catalog providers reachable through browse discovery and native playback
  resolution. NASA records remain clips under the existing full-title playback policy, so they appear in
  searches and direct playback resolution but are not offered as online movie play candidates.
- **Verification:** standalone offline native suites passed (39 tests including the expanded source and
  registry tests) and the online media search suites passed (26 tests); live network DNS was unavailable,
  so live HTTP responses and actual device playback remain unverified, and the existing target UI fixture
  tests that count the old ten-provider discovery fan-out were not edited.
- **Upstream files:** `data/video/browse/{NativeVideoProvider,NativeVideoProviderRegistry,NativeProviderRequestPolicy,NativeProviderCatalogDiscovery,OnlineMediaPlayback}.kt`,
  new `data/video/browse/{InternetArchiveNativeAdapter,NasaNativeAdapter}.kt`,
  `ui/screens/video/VideoBrowseViewModel.kt`, new tests
  `data/video/browse/{NativeSourceExpansionTest,NativeExpandedProviderRegistryTest,NativeExpandedProviderTestFixtures}.kt`,
  `docs/ultra/divergence-log.md`. **Upstream PR:** none. **Re-apply or drop:** keep; drop removes the
  two adapters, their provider/policy/registry/discovery entries and the new tests.

### 147. Online media browse detail panes and provider diagnostics, Dec 24

- **Change:** integrated the online browse UI commit (`7f9b892ad`, not the donor baseline
  `b13cafaa3`) over the Internet Archive/NASA provider work and fixed back navigation:
  - `VideoBrowseOnlineSearch.kt` now uses `FlowSidePanes` for a list/detail layout and shared
    Material 3 components (`FlowEmptyState`, `FlowErrorState`, `FlowLoadingIndicator`, `MediaRow`,
    `MediaThumbnail`, `FlowFilterChip`, `FlowSelectionRow`); compact screens show the selected
    title's detail with a Back to results action.
  - New `VideoBrowseOnlineTitleDetail.kt` renders title metadata, season/episode selection, playback
    actions and provider diagnostics. Provider rows are shown by default behind a
    "Hide/Show provider details" `TextButton` (`rememberSaveable` per title), while the unresolved
    playback notice stays visible in the playback section whenever provider evidence exists and
    playback is not verified. `VideoBrowseOnlinePlayback.kt` uses `FlowActionButton` for the primary
    play action and keeps tier checks in the playback section; the duplicate per-row unresolved label
    was removed from `VideoBrowseOnlineProviderEvidence.kt`.
  - `VideoBrowseOnlineSearchPolicy.kt` extracts pure subtitle/genre/season ordering helpers, and
    `VideoBrowseOnlineSearchController.clearSelection()` cancels the active lookup, clears selected
    title/episode and discovery state while keeping loaded search results; `VideoBrowseViewModel`
    exposes `clearOnlineSelection()`.
  - `VideoBrowseScreen.kt` shares one `handleBack` between `FlowTopBar.onBack` and `BackHandler`:
    a selected online title returns to results, otherwise a non-empty query clears the search,
    otherwise the route's `onBack` runs. The selected detail also passes `onBackToResults`.
  - `NativeVideoProviderRegistry.providerForRecipeId` was wrapped to one line to satisfy ktlint on
    the provider registry touched by entry 146.
  - Added seven default-locale strings in `res/values/strings.xml` (list/detail placeholders, back
    to results, series no-episodes copy, play-from label and provider disclosure labels) and four
    tests: `VideoBrowseOnlineDetailUiTest`, `VideoBrowseOnlineCompactDetailUiTest`,
    `VideoBrowseOnlineSearchPolicyTest`, `VideoBrowseOnlineSearchControllerSelectionTest`.
- **Why:** give online browse a readable compact/expanded detail surface that keeps provider
  diagnostics discoverable without duplicating every row's notice, and make top-bar back match
  system back when a title is selected.
- **Gain/verification:** standalone scoped ktlint passed on all 22 changed Kotlin files; offline
  suites passed (39 native provider tests, 26 online media search tests, 4 policy tests). Compose
  Robolectric UI tests, Hilt compile and live network/device playback were not run outside Gradle,
  so they remain unverified. The unchanged legacy `NativeProviderSearchIntegrationTest` still
  expects `NativeVideoProvider.entries.size` (10) while production search now requests
  `allProviders` (12); left untouched per scope and flagged to the owner.
- **Upstream files:** `ui/screens/video/{VideoBrowseOnlinePlayback,VideoBrowseOnlineProviderEvidence,VideoBrowseOnlineSearch,VideoBrowseOnlineSearchController,VideoBrowseOnlineSearchPolicy,VideoBrowseOnlineTitleDetail,VideoBrowseScreen,VideoBrowseViewModel}.kt`,
  `res/values/strings.xml`, new tests in `ui/screens/video/`; `data/video/browse/NativeVideoProviderRegistry.kt`
  (formatting only). **Upstream PR:** none. **Re-apply or drop:** keep; drop restores the inline
  online search/playback layout, removes the detail pane, disclosure, selection-clearing helper,
  shared back path, strings and new tests.

### 148. Online episode route, tier truth and HLS wire MIME fixes, Dec 24

- **Change:** integrated three follow-up playback fixes (`a1816be03`, `d0eb6871b`, `4dbed2edd`) on
  top of entries 146 and 147:
  - `EpisodeRoutePlayback.resolveEpisodeRoute` and `arrowTvEpisodePlaybackRequest` now reject a
    blank or missing catalog episode name before fetching or building a route request, instead of
    naming an episode from an empty string; added `EpisodeRouteIdentityTest`.
  - `OnlineMediaPlayback.kt` adds `ProviderNativeTierResult.implementedProviderIds()` (only adapters
    with `implemented = true`) and `onlineProviderCapabilityGaps()` treats only those providers as
    adapter-backed, so unimplemented tier providers keep their missing-adapter and page-evidence
    gaps; `VideoBrowseOnlineSearchController` uses the helper and `OnlineProviderTierTruthTest`
    covers the ArrowTV/7Movies case.
  - `PlaybackMimeTypes.kt` adds `HLS_WIRE_MIME_TYPE` and `media3PlaybackMimeType()`;
    `LiveRecipeLoader` keeps passing the provider's wire HLS alias to `playRecipe`, while
    `LiveStreamViewModel` translates the MIME alias to `MimeTypes.APPLICATION_M3U8` (plus MP4
    mapping) on the `MediaItem`. `PlaybackMimeTypeTest` covers both HLS aliases, parameters, MP4 and
    pass-through. The original `LiveEpisodeRouteTest` assertion that the recipe path receives
    `application/vnd.apple.mpegurl` is unchanged.
- **Why:** stop unnamed episode routes from issuing fetches, keep provider diagnostics honest when
  a tier adapter is not implemented, and make Media3 play the HLS alias providers actually publish
  without changing the wire format other callers assert.
- **Gain/verification:** correctness only; no performance claim. Standalone playback-branch logs
  passed the live route (4), MIME (2) and browse (131) suites; no Gradle, device or live playback
  verification in this checkout. The resolver lab gate is opt-in and disabled by default
  (`-PflowResolverLab=true`).
- **Upstream files:** `data/video/browse/{EpisodeRoutePlayback,OnlineMediaPlayback}.kt`,
  `ui/screens/video/VideoBrowseOnlineSearchController.kt`,
  `ui/screens/live/{LiveRecipeLoader,LiveStreamViewModel,PlaybackMimeTypes}.kt`, and tests
  `data/video/browse/{EpisodeRouteIdentityTest,OnlineProviderTierTruthTest}.kt`,
  `ui/screens/live/PlaybackMimeTypeTest.kt`.
- **Upstream PR:** none.
- **Re-apply or drop:** keep; drop reverts each commit's guard, helper/caller and MIME translation,
  restoring empty episode titles, over-claimed tier adapters and the raw HLS alias on the
  `MediaItem`.

### 149. Automatic verified native playback fallback, Dec 24

- **Change:** a Play tap on online video search now carries a verified, ordered fallback plan
  from the selected title/episode through the existing live recipe route and loader:
  - `OnlinePlaybackFallback.kt` defines `MAX_VERIFIED_PLAYBACK_ATTEMPTS` (4 total including the
    primary), `VerifiedPlaybackPlan` and `verifiedPlaybackRequestOrder`, mirroring the existing
    `OnlinePlaybackSection` actionability rules. An actionable HLS episode or first candidate owns
    the primary Play action; explicit "Play from" candidate taps stay single-request plans.
  - `LiveRecipeFallbacks.kt` encodes and validates fallback entries in the optional
    `recipeFallbacks` route query. Only native title requests matching the primary selection kind
    and category are accepted, with provider support, rights-review and safe content-id checks,
    duplicate/primary rejection, and at most three fallbacks. Routes without fallbacks keep their
    exact existing strings.
  - `VideoBrowseViewModel.prepareRecipePlaybackPlan` filters candidates to the current playback
    assessment, revalidates each request through `prepareRecipePlayback`, and returns the primary
    plus distinct verified fallbacks. `VideoBrowseScreen` passes that plan through
    `onRecipePlayPlan` (keeping `onRecipePlay` compatible for existing tests) only when the loaded
    title and episode still match the selection; `FlowNavigation` navigates with
    `liveRecipeRoute(plan)`.
  - `LiveRecipeRouteState` parses and validates the fallback argument, rejecting malformed routes.
    `LiveStreamViewModel` starts the primary and fallback plans through
    `LiveRecipeLoader.loadRecipePlan`, which tries them sequentially, stops on terminal failures
    (`PLAYBACK`, `OFFLINE`, `RIGHTS_REVIEW_REQUIRED`), propagates cancellation, ignores stale
    revisions and publishes one final `ReadyRecipe` or `Failed` result. `LiveRecipeResolution.kt`
    adds the recoverability classification and native MIME mapping.
  - Added focused tests `OnlinePlaybackFallbackTest`, `OnlinePlaybackFallbackViewModelTest`,
    `LiveRecipeFallbackRouteTest` and `LiveRecipePlanFallbackTest`.
- **Why:** failed resolution on the selected native source currently leaves the user on an error
  screen even when another verified native source for the same title or episode is already known
  to the playback assessment; automatic fallback recovers those taps without changing player
  wiring or allowing manual source overrides to be replaced.
- **Source review:** no additional genuinely usable no-WebView provider beyond the existing twelve
  (`UBU`, `DVIDS`, `NFAJ`, `CINEMATA`, `ARTE`, `OK_RU`, `TOKYVIDEO`, `B98`, `EEM`, `OTCS`,
  `INTERNET_ARCHIVE`, `NASA`) was added. The reviewed candidates fail the strict native policy:
  ArrowTV (`b40c00b8`) is already represented by its episode adapter; 7Movies (`2beac6d9`) is
  token/browser-session gated (observed 403) and remains an implementation gap; the other reviewed
  candidates lack eligible general-audience native routes or violate the no-bypass policy. Provider
  inventory counts and defaults are unchanged.
- **Verification:** standalone focused runners passed all 25 new tests (6 fallback ordering,
  1 ViewModel plan, 7 route encoding/parsing with Robolectric, 11 loader/selection), and scoped
  ktlint passed on all touched/new Kotlin files. Actual device playback and live network
  resolution were not run outside Gradle, so those remain unverified.
- **Upstream files:** `ui/FlowNavigation.kt`,
  `ui/screens/live/{LiveRecipeLoader,LiveRecipeResolution,LiveRecipeRouteState,LiveStreamRoute,LiveStreamViewModel}.kt`,
  `ui/screens/video/{VideoBrowseScreen,VideoBrowseViewModel}.kt`; new fork files
  `data/video/browse/OnlinePlaybackFallback.kt`,
  `ui/screens/live/LiveRecipeFallbacks.kt` and the four new tests above; `docs/ultra/divergence-log.md`.
  **Upstream PR:** none. **Re-apply or drop:** keep; drop removes the plan/fallback helpers,
  route query, loader loop and new tests and restores the single-request Play path.

### 150. Station saves never start from an unread row, and a ban saves whole (Duet, ULTRA-003 from the Dec 12 review), Dec 25

- **Change:** ported from the Dec 12 review branch (`ultra-review`, e0b35035d), which never landed. `StationStore.update`
  read the row, and when that read failed it went on with an empty station and wrote it over the real row. Now a cold
  read and its write hold the store's own lock (so an older read can't replace a newer commit), an update over a row
  that couldn't be read writes nothing, and a write that failed or was cut short leaves the cache empty so the next
  read asks Room. `MusicStationDao.banAndSave` (a `@Transaction` method, no schema change) saves a ban and the reserve
  without the song together; `StationEngine.banIfStationSong` uses it through `StationStore.ban`. The review's
  cancellation part had already landed as ULTRA-002; its throwing `bannedKeys` was not ported, because
  StationCancellationTest pins an empty set on an ordinary failure. New test: StationDurabilityTest.
- **Upstream files:** none (fork files). **Upstream PR:** none. **Re-apply or drop:** keep.

### 151. Twitch and Kick chat follow the Live chat switch (Duet, from the Dec 12 review), Dec 25

- **Change:** the saved Live chat switch hid YouTube's live chat, but a Twitch or Kick stream still opened its chat
  socket and fetched emotes with it off. `LiveStreamViewModel` takes `PlayerPreferences` (nullable, so the existing
  constructors stand) and reads chat only while the screen is in front and the switch is on; emotes are fetched only
  when it is on at load. Turning it on mid-stream opens the chat; emotes then wait for the next load.
- **Upstream files:** none (fork file). **Upstream PR:** none. **Re-apply or drop:** keep.

### 152. Start-up work that fails is logged instead of escaping (Duet), Dec 25

- **Change:** `FlowApplication.onCreate` starts its background work (the neuro engine's AI list, profile work, auto
  backup, the Now Playing repair and `BackgroundCheckScheduler.follow`) on a plain IO scope. When WorkManager isn't
  ready, `SubscriptionCheckWorker.schedulePeriodicCheck` throws, and on that scope an uncaught failure ends the process.
  Under Robolectric it leaked into the next test instead (NativeProviderFailureStateTest's stalled okru test failed
  with UncaughtExceptionsBeforeTest once tonight's new tests changed the timing). The scope now carries a
  `CoroutineExceptionHandler` that logs the failure; nothing else about start-up changes.
- **Upstream files:** FlowApplication.kt. **Upstream PR:** none. **Re-apply or drop:** keep.

### 153. Flow's own station is the default radio (Duet, Milestone 2 A1, relay #68), Dec 25

- **Change:** Start radio on any song starts Flow's own station (`defaultRadioRouteFor`), not YouTube Music's mix. A
  song whose station can't start (too small, or an error) falls back to its YouTube mix, or plays alone when it has
  none. The Start radio dial opens on the station's default depth; its YouTube mix button calls
  `startRadio(track, youTubeMix = true)`. A new queue's autoplay does the same in `MusicRadioSession.start`: with
  autoplay on and no playlist mix asked for, it starts a station from the song playing (`StationEngine.ownRadio`,
  new file `OwnStation.kt`) and claims the queue with the station's opening window, falling back to YouTube's mix.
  An explicit YouTube radio (`own = false`) is unchanged. `radioRouteFor` keeps its meaning (RadioRouteTest).
  MusicPlayerViewModel and MusicRadioSession stay under their old line counts. New test: DefaultRadioRouteTest.
- **Upstream files:** MusicPlayerViewModel.kt, MusicQuickActionsSheet.kt. **Upstream PR:** none. **Re-apply or drop:** keep.

### 154. Radio leans on the song you usually play next (Duet, Milestone 2 A2, relay #69), Dec 25

- **Change:** `MusicSurfaceWeights` gains `trans` (default 0, so other surfaces are unchanged). On radio it is 0.60:
  the directed transition score from the last counted song is added on its own, not only inside the `cooc` max at
  0.75. Basis: the #45 replay of real listening (MLHD+, 400 listeners, 3.44 million predictions), where song-to-song
  transitions reached Recall@10 0.221 against 0.026 for play-recency activation alone. New test:
  RadioTransitionRankTest.
- **Upstream files:** MusicBrainRanker.kt. **Upstream PR:** none. **Re-apply or drop:** keep.

### 155. Forgotten obsessions keeps a dormant song's name (Duet, relay #65), Dec 25

- **Change:** `trackMeta` drops a song when its play ring is pruned, and the ring keeps only the newest-played songs,
  so the dormant songs Forgotten obsessions is built for lost their names and the shelf came up empty after a long
  history import. `MusicBrain.historyMeta` keeps the name of a song that still has a `trackHistory` entry: prune moves
  it there, save and load carry it (`SerializableMusicBrain.historyMeta`, optional, so older files still read), an
  imported brain's names merge in, and desktop sync writes the local map back. `forgottenObsessions` and
  `trackFromMeta` read it after `trackMeta`. The pinned rule that `trackMeta` only holds songs with a ring still holds
  (MusicBrainInvariantCompatibilityTest unchanged). No Room schema change. New test: ForgottenObsessionNameTest.
- **Upstream files:** MusicBrainEngine.kt, MusicBrainLearn.kt, MusicBrainModels.kt, MusicBrainStorage.kt,
  MusicBrainMapper.kt. **Upstream PR:** none. **Re-apply or drop:** keep.

### 156. Last.fm account import brings the whole history (Duet, Milestone 2 A0, relay #67), Dec 25

- **Change:** On a Last.fm or Libre.fm account, the import row is now "Import your listening history". It still adds
  the top 20 artists as favourites (TasteImport), and it also pages every scrobble (`user.getRecentTracks`, 200 a
  page) and loved track (`user.getLovedTracks`) through `AudioscrobblerClient.historyPage` and
  `fetchAccountHistory` (new file `AccountFetch.kt`) into `ListeningHistoryImport.startAccount`. Pages go through the
  export reader (`LastFmHistoryReader.read(JsonElement)`) and learn exactly like an export file: deduped against
  earlier imports and Flow's own scrobbles, top and loved songs matched, raw plays kept in the ledger. A profile that
  hides its listening (error 17) is asked again as a signed call with the session key. A page that fails three times
  ends paging early, keeps what arrived and says so (`HistoryImportResult.partial`); importing again fetches the
  rest. The row shows progress (`HistoryImportState.Fetching`). ListenBrainz keeps the top-artists import. New
  strings only; the old ones keep their translations. New test: AccountHistoryFetchTest.
- **Upstream files:** AudioscrobblerClient.kt, Scrobbler.kt, ScrobblingIndex.kt, ScrobblingDialogs.kt,
  ScrobblingScreen.kt, ScrobblingViewModel.kt, values/strings.xml. **Upstream PR:** none. **Re-apply or drop:** keep.

### 157. Imported plays are recalled by artist and title for any source (Duet, Milestone 2 A0, relay #67), Dec 25

- **Change:** Imported plays that never got a YouTube id used to teach only the artist. `ImportedSongRecall` (new
  file) reads them from the ledger (new DAO query `textOnlyListens`, no schema change), keyed by
  `HistoryKeys.trackKey`, into a compact read-only index: each song's newest play times and which song came next
  within a session. `MusicRankInput.songKey` carries a candidate's artist and title as Flow scrobbles them
  (`ScrobbleRules.artistAndTitle`), so a YouTube song, a local file's tags, SoundCloud or Bandcamp all match. The
  ranker takes the stronger of the brain's and the import's play activation and transition score, so nothing counts
  twice and nothing is written into the brain. The index builds in the background on first use and again after each
  import. MusicBrainEngine's candidate mapping moved to `MusicTrack.rankInput`, so the engine shrank. New test:
  ImportedSongRecallTest.
- **Upstream files:** MusicBrainRanker.kt, MusicBrainEngine.kt. **Upstream PR:** none. **Re-apply or drop:** keep.

### 158. Replays, restarts, queue adds and every source teach the music engine (Duet, Milestone 2 A8, relay #75), Dec 25

- **Change:** A restart, or a seek back of 8 seconds or more inside the playing song (`PlayerIntent.rewind`, new file),
  counts as one more full listen. Play next and Add to queue, single or bulk, lean the artist's affinity as a full
  listen would (no play count or stamp, since nothing played yet) and add song co-listening with the song playing.
  `MusicIntentLearn` (new file) applies these under the engine lock through `MusicBrainEngine.onIntentAsync`, once a
  session per song (and per artist for queue adds), so scrubbing or queueing a whole album doesn't pile up. A-B loop
  seeks are ignored, and Deep Flow learns nothing, as for listens. A local, SoundCloud or Bandcamp play with no known
  YouTube copy now teaches its artist by name, the way an unmatched imported play does, instead of only Recap. Skip
  timing is unchanged. These intents write no ledger row; ledger removal stays disabled. MusicBrainEngine and
  Media3MusicService stay under their old line counts (comments reflowed). New test: MusicIntentLearnTest.
- **Upstream files:** MusicBrainEngine.kt, Media3MusicService.kt, MusicPlayerTrackActions.kt. **Upstream PR:** none.
  **Re-apply or drop:** keep.

### 159. A thumbs-down on the music player (Duet, Milestone 2, owner's ask), Dec 25

- **Change:** The full music player's action capsule gains a thumbs-down between download and the heart (owner, 25 Dec:
  "Just add both like/heart and dislike buttons to the player. A dislike is a better heuristic than a skip"). A tap
  stores the song as disliked in the same like store the video player uses, takes back its like (favorites, Last.fm love,
  station like), moves playback to the next song, and, through a new `PlayerIntent.Disliked` on the existing intent path,
  rests the song (and its YouTube copy) wherever Flow ranks songs until the thumbs-down is taken back, with one skip's
  strike toward its artist's usual cooldown. A second tap takes it back and lifts the rest. A dislike is learned even in
  Deep Flow, since it was asked for. Skip timing is unchanged. New string `dislike`. New test: SongDislikeTest.
- **Upstream files:** PlayerSecondaryActions.kt, NowPlayingParts.kt, NowPlayingSlotContent.kt, MusicPlayerTrackActions.kt,
  MusicPlayerUiState.kt, MusicPlayerViewModel.kt, MusicBrainEngine.kt, strings.xml. **Upstream PR:** none.
  **Re-apply or drop:** keep.

### 160. An on-device next-song model feeds radio (Duet, Milestone 2 A9, relay #76), Dec 25

- **Change:** A small next-song model after SASRec (one self-attention block over the last 16 plays of the session, a
  feed-forward layer, a 32-wide song table shared by input and output) is written in plain Kotlin under
  `recommendation/music/nextsong` and trained on the phone from every listen in the ledger (new DAO queries `listens`,
  `latestListens`, `countListens`; no schema change). `NextSongMemory` trains only after 30 seconds with nothing playing
  and stops the moment playback starts, again after 300 new listens, and keeps the model in the profile's private files.
  It trains on the earlier 90% of plays, replays the later 10% against "what came right after this song", and feeds radio
  only if it puts the real next song in its top 10 more often; then it trains on the rest too. `ImportedRecall.transition`
  takes the stronger of the imported transition and the model's score, so nothing counts twice. Checked offline on the
  owner's own 98k-scrobble export: about 9.4% of next songs in the top 10 against 9.0% for transitions alone. New test:
  NextSongModelTest (learns album order, round-trips the file).
- **Upstream files:** MusicBrainRanker.kt. **Upstream PR:** none. **Re-apply or drop:** keep.

### 161. The next-song model reads artists, time of day and skips, and adds its own picks to the station (Duet, Milestone 2 A9 tuning), Dec 25

- **Change:** Owner, 25 Dec, on five ways to tune the model: "Yes, do all 5". A song now reads as its own row plus its artist's, so a song the model never learned is scored through its artist; the time of day (three-hour steps, weekday or weekend) joins the query; songs skipped just before a kept play count as "not this" in training (new DAO query `listensAndSkips` replaces `listens`); and practice is tougher (256 sampled negatives). Training a separate "unknown song by this artist" target made it worse and was dropped. On the owner's 98k-scrobble export (local only), across 4,231 later plays: real next song in the top 10 220 times, against 182 for the build 310 model and 169 for transitions alone; time of day made no clear difference there. The station's pool gains the model's 12 strongest picks from the owner's likes, history and files as a first-ring source (`StationSource.NEXT_SONG`, `StationSources.nextSongOdds`). Music taste settings show the model's last verdict (new `TasteNextSong.kt`, five strings). The model file moves to layout 2, so the first run retrains. New test: NextSongModelTest updated.
- **Upstream files:** TasteSections.kt, TasteViewModel.kt, strings.xml. **Upstream PR:** none. **Re-apply or drop:** keep.

### 162. Radio picks from your whole listening history, Last.fm imports included (Duet, Milestone 2 A9), Dec 25

- **Change:** Owner, 25 Dec: "can we get a radio that goes beyond not just my liked songs but also my entire listening history?" The next-song model now keeps each of its songs' names (artist, title and any YouTube id the ledger played or matched it as; new `NextSongNames.kt`, model file layout 3, so the first run retrains), and `NextSongView.top` lists its likeliest songs. A station's first ring takes up to `StationParams.HISTORY_PICKS` (6) of those that aren't among your likes, Flow history or files (`StationSources.historyPicks`, `StationNextSongPicks.kt`): a song with a known id plays as is, any other is searched by artist and title, at most 3 at a time, and kept only when `SongIdentity.sameSong` agrees, so a cover or fan edit never stands in. Answers, misses included, stay for the app's run; a failed search is tried again. `ImportedListenDao.listensAndSkips` also reads `videoId` (query only, no schema change). New tests: NextSongNamesTest, StationHistoryCopiesTest.
- **Upstream files:** none. **Upstream PR:** none. **Re-apply or drop:** keep.

### 163. Mood from sound: Google's YAMNet, downloaded the first time it's turned on, run in plain Kotlin (Duet, Milestone 2), Dec 25

- **Change:** Owner, 25 Dec: "Also can we get the text & audio model in", then on how: "Download the first time, at least while we're actively updating". A "Mood from sound" switch in music taste settings (off until turned on) downloads Google's YAMNet weights (Apache License 2.0, `yamnet.h5`, 15 MB) once from Google's own copy, checked against its size and SHA-256 (`MoodFile`); turning it off deletes the file. Nothing is re-hosted and no machine-learning library ships: `MoodNet` runs YAMNet's MobileNet in plain Kotlin from the arrays at fixed offsets in that file (`scripts/ultra/models/yamnet_layout.py` prints them), and `MoodFeatures` is YAMNet's log-mel front end. On a desktop JVM it matched Google's TensorFlow YAMNet to within 0.000005 on every class and took about 80 ms per 0.96 s patch. While it's on, a pass-through `MoodTap` first in the music audio chain copies 12 s of each new song (from 30 s in) as mono, and `MoodMemory` keeps 67 scores per song (60 genres, 6 moods, speech) as one byte each (`music_mood_v1.bin`, profile private). Radio adds up to 1.5 for songs that sound like the seed (`StationParams.SOUND_WEIGHT`, `StationSources.soundAlike`, library average taken off before the cosine). The tap is outside the chain while the model is off. New tests: MoodFeaturesTest, MoodNetTest, MoodProfilesTest, MoodTapTest.
- **Upstream files:** Media3MusicService.kt (inject and start `MoodMemory`), MusicAudioProcessorChain.kt (`MoodTap` first), strings.xml (five strings), store_inventory.tsv (two rows). **Upstream PR:** none. **Re-apply or drop:** keep.

### 164. The Flow DJ: talks between radio songs in the phone's own voice (Duet, Milestone 2), Dec 25

- **Change:** Owner, 25 Dec: "I think if we're clever we can have a Flow DJ that talks run entirely on the phone". A "Flow DJ" switch in music taste settings (off until switched on; one word in `flow_dj.txt`, profile settings) has `FlowDj`, a player listener, speak on the first radio song that follows another and then every third: "That was X by Y. Up next, Z by W." plus the one reason Flow already holds for the new song (`FlowDjLines`: its note first, such as new to you or played 7 times, then what you did, then where it came from; no reason, no sentence). It uses Android's own `TextToSpeech` with whatever voice the phone has, and the music eases to 30% under it and back (`duck`, a third factor in the player's volume beside the crossfade and pause fade). A skip or pause cuts it off; songs outside radio get nothing. No model and nothing leaves the phone. New test: FlowDjLinesTest.
- **Upstream files:** Media3MusicService.kt (inject the switch, build and release the DJ, `duck` in the volume), strings.xml (22 strings), store_inventory.tsv (one row). **Upstream PR:** none. **Re-apply or drop:** keep.

### 165. Lyrics meaning: Model2Vec potion-base-8M, downloaded the first time it's turned on; music search finds your songs by what they're about (Duet, Milestone 2), Dec 25

- **Change:** Owner, 25 Dec: "Also can we get the text & audio model in" and "Download the first time". A "Lyrics meaning" switch in music taste settings downloads Minish Lab's potion-base-8M (MIT License; `model.safetensors` 30 MB and `tokenizer.json`) once from Hugging Face at a fixed revision, each checked against its SHA-256 (`MeaningFile`); turning it off deletes them. No library ships: `MeaningTokenizer` is BERT's normalizer, pre-tokenizer and WordPiece (matched Hugging Face's tokenizer on 22 texts in several scripts) and `MeaningModel` averages the word pieces' vectors straight from the mapped file (matched Model2Vec's own output within 0.0000005). While it's on, each song played past 30 s has its lyrics read through the player's own `LyricsHelper` and their meaning kept per video id (`lyrics_meaning_v1.bin`, about 300 bytes a song). Music search's other-sources rail gains "About this, from songs you've played" for searches of two words or more ("songs about leaving home"). The mood model's download moved to the shared `ModelDownload` and its state to `ModelState`; the two switches share `TasteModels.kt` (which replaces `TasteMoodModel.kt`). New test: MeaningModelTest.
- **Upstream files:** Media3MusicService.kt (inject and start `MeaningMemory`), strings.xml (four strings, one shortened), store_inventory.tsv (three rows). **Upstream PR:** none. **Re-apply or drop:** keep.

### 166. Title details and episode evidence stage ahead of resolution (Astra, Milestone 2 media, media-perf), Dec 25

- **Change:** Selecting an online series title no longer waits for every provider page probe before showing catalog
  detail: `OnlineMediaSearch.discoverProviders` reports the enriched title through an optional `onTitleResolved`
  callback as soon as Cinemeta detail resolves, and the controller publishes it as the existing `Loading` title while
  probes continue. When provider discovery finishes, the controller publishes the provider rows and episode evidence
  immediately as `OnlineProviderLookupUiState.Loaded(isPlaybackResolving = true)` with a blank assessment, starts
  episode planning right away alongside native catalog resolution instead of after it, and then replaces the pending
  state with the final assessment. The detail screen keeps the playback section hidden while playback is resolving, so
  the visible result matches the previous from-loading-to-final transition. Cache writes and `prepareEpisodeRouteRequest`
  still happen only after the completed lookup, and generation/selection guards cover every staged emission. No extra
  requests, no new polling, no schema change. New test: VideoBrowseOnlineLookupStagingTest.
- **Upstream files:** OnlineMediaSearch.kt, VideoBrowseOnlineSearchController.kt, VideoBrowseOnlineSearchState.kt,
  VideoBrowseOnlineTitleDetail.kt. **Upstream PR:** none. **Re-apply or drop:** keep.

### 167. Async recipe playback failures continue to verified fallbacks (Astra, Milestone 2 media, fallback-recovery), Dec 25

- **Change:** A recipe plan that resolves and starts playing but then fails asynchronously in ExoPlayer now advances to the
  next verified plan once, in order, instead of ending on the playback error screen. New `LiveRecipePlaybackRecovery.kt`
  tracks the active zero-based plan index and classifies recoverable Media3 `PlaybackException` codes: DNS/connection
  failures, timeouts, bad HTTP status/content type, malformed or unsupported containers/manifests, missing files and
  permission failures map to the matching `LiveFailure`; decoder, DRM, runtime and unspecified errors stay terminal
  `PLAYBACK`. Every planned candidate is tried at most once and the existing four-attempt cap still bounds the list.
  `LiveRecipeLoader.loadRecipePlan` gains defaulted `startIndex` and `onPlanReady` parameters so continuation starts after
  the failed plan without re-resolving it, while a synchronous `playRecipe` throw stays terminal as before and resolution
  failures during continuation still publish the last honest failure. `LiveStreamViewModel` routes async recipe errors
  through the recovery decision, releases the failed recipe's player before resuming so the next recipe builds its own
  strict per-recipe playback allowlist, and stops manual single-candidate plans with their mapped failure. Cancellation,
  stale-revision suppression and route identity/URL validation are unchanged. No provider, dynamic CDN host, proxy
  transport, credential or new player architecture was added; `requiresProxy` remains a TMDBStream-only seam absent from
  Flow, and unsupported routes still fall through via existing `VideoRecipeFailure.UNSUPPORTED` and the new
  `ERROR_CODE_NOT_SUPPORTED` mapping. New test: LiveRecipePlaybackRecoveryTest (9 tests). Standalone JUnit passed both the
  9 new tests and the existing LiveRecipePlanFallbackTest suite, plus OnlinePlaybackFallbackTest, and scoped ktlint
  passed on all touched Kotlin files.
- **Upstream files:** `ui/screens/live/{LiveRecipeLoader,LiveStreamViewModel}.kt`; new fork file
  `ui/screens/live/LiveRecipePlaybackRecovery.kt` and new test `LiveRecipePlaybackRecoveryTest.kt`.
  **Upstream PR:** none. **Re-apply or drop:** keep; drop removes the recovery helper and restores terminal `PLAYBACK` on
  async recipe errors.

### 168. National Film Board of Canada becomes a native movie provider (Astra, media provider expansion), Dec 25

- **Change:** Added `NativeVideoProvider.NFB` (`a6d9f3c2e814`, namespace `nfb`, movie titles, HLS TS) and
  `NfbNativeAdapter`. Catalog loading reads NFB's public v5 catalog (`https://publicapi.nfb.ca/api/v5/films` with exact
  query policy), keeps only public unblocked films with safe slugs and bounded titles, and never stores stream URLs.
  On-tap playback resolves `https://www.nfb.ca/api/v4/films/<slug>/stream` and accepts only a strict HTTPS signed HLS URL
  on `d3acx5b8mnvbua.cloudfront.net` under `/hls/` (`.m3u8`/`.ts`), marking it `ephemeralUrl = true`. Added strict NFB
  page query/path rules and playback path pattern to `NativeProviderRequestPolicy`, wired the adapter/support and one
  extra native resolution step in `LiveRecipeLoader`, and added NFB inventory, registry, discovery, policy, search,
  online-match, playback and rejection tests. Transport proof: 200-film catalog page includes `longhouse_people`; stream
  API returns signed HLS; master/variant playlists and the full first TS segment (154348 bytes, MPEG-TS, H.264 360x270 +
  AAC, ffprobe duration 3.114667s) were fetched and hashed under `receipts/11ebefcec-movie-provider/evidence`. Limit:
  NFB has no working catalog search endpoint, so search covers the first 200 of 8055 films.
- **Upstream files:** `data/video/browse/{NativeVideoProvider,NativeVideoProviderRegistry,NativeProviderRequestPolicy,NfbNativeAdapter}.kt`,
  `ui/screens/live/LiveRecipeLoader.kt`, and native provider tests/fixtures. **Upstream PR:** none.
  **Re-apply or drop:** keep; drop removes NFB and its policy/tests.

### 169. NFB typed catalog search reaches the whole film collection (Astra, media provider expansion), Dec 25

- **Change:** Replaced local filtering of the first 200 NFB films for typed queries with NFB's v5 films search endpoint
  (`GET https://publicapi.nfb.ca/api/v5/films?query=<encoded>&subset=nfb/published&locale=en&size=10&page=1`), leaving
  the unfiltered browse path and its exact policy unchanged. `NativeProviderCatalogDiscovery` caches query pages separately
  from browse pages keyed by provider, normalized query, locale, page and region, deduplicates identical concurrent
  requests with a per-key mutex, propagates cancellation without caching partial results, falls back to cached query
  records for playback prep and revalidates the originating query. `VideoBrowseViewModel` routes typed queries
  (`updateQuery`, `setSearchCategory`, `clearQuery`, `retrySearchDiscovery`) through `NativeProviderQuerySearch` with a
  250 ms debounce, generation guard and stale-job cancellation; an NFB failure is recorded per provider, leaves other
  results intact, and is retried only through the existing explicit Retry path. Blank, control-character, overlong,
  out-of-range-page and non-English searches make no request, and French stream support is not assumed. New tests:
  NativeCatalogQuerySearchTest (6 tests), NfbQuerySearchViewModelTest (3 tests), plus NFB query coverage in the existing
  search policy tests.
- **Upstream files:** `data/video/browse/{NativeProviderCatalog,NativeProviderCatalogDiscovery,NativeProviderRequestPolicy,NativePageSearchQueryRule,NativeVideoProvider,NativeVideoProviderRegistry,NfbNativeAdapter}.kt`,
  `ui/screens/video/{NativeProviderQuerySearch,VideoBrowseSearchPolicy,VideoBrowseUiState,VideoBrowseViewModel}.kt`,
  and native provider/search tests/fixtures. **Upstream PR:** none. **Re-apply or drop:** keep; drop restores local
  filtering of the first 200 films.

### 170. FramaTube (PeerTube) becomes a native video provider (Astra, media provider expansion), Dec 25

- **Change:** Added `NativeVideoProvider.FRAMATUBE` (`c4a1f6b2d93e`, namespace `framatube`, movie titles, HLS TS +
  progressive MP4) and `FramatubeNativeAdapter`. Catalog and detail reads use FramaTube's public PeerTube v1 JSON on
  `framatube.org`; playback requires a public detail (privacy id 1) and exact UUID, prefers the HLS playlist on
  `media.tube.tchncs.de` and falls back to the highest-resolution MP4. Separate strict page and media host/path/suffix
  rules keep media scope off the API host and reject query parameters on media URLs. Catalog records are clips/short
  clips, so online movie matching rejects them as substitutes (`CLIP_NOT_FULL_TITLE`) while explicit typed playback still
  resolves direct media. Wired into provider inventory, registry, strict policy and production adapter creation with no
  WebView or credentials. Transport evidence reused from receipt `11ebefcec-native-adapters` (no live probes). New
  fixtures and tests cover HLS/MP4/private/invalid-id/direct-media, strict host rejection, clip rejection and the
  fourteen-provider inventory.
- **Upstream files:** `data/video/browse/{FramatubeNativeAdapter,FramatubeRequestPolicy,NativeProviderRequestPolicy,NativeVideoProvider,NativeVideoProviderRegistry}.kt`
  and native provider tests/fixtures. **Upstream PR:** none. **Re-apply or drop:** keep; drop removes FramaTube and
  restores thirteen providers.

### 171. The Flow DJ's own voices: Micah and Trevor, made on the phone with Phonon; a DJ switch in Up next (Duet, Milestone 2), Dec 25

- **Change:** Owner, 25 Dec, picking the DJ voice: "Micah Hype sounds the best, Trevor Welcome sounds good", then on putting Micah inside Flow: "Yeah, figure out how to reduce size though", and "make the DJ easily toggleable from radio". The DJ's settings gain a Voice row (Phone voice, Micah, Trevor; `DjVoice`), kept as a second word in `flow_dj.txt` ("on micah"; the phone's voice writes the one word it always did). Picking Micah or Trevor downloads, once, Gradium's Phonon 31M speech model (Apache License 2.0, 8-bit `model.q8.gguf` 64.5 MB, with its `config.json` and `tokenizer.json`) and the two voices (Apache License 2.0, 256 KB each) from Hugging Face at fixed revisions, each checked against its SHA-256 (`PhononFiles`, `models/phonon`, device scope); picking the phone's voice deletes them. The engine is `phonon/`, a small Rust library (`libflowphonon.so`) over Gradium's `ptts` crate pinned to one commit, with five JNI calls (`PhononNative`); CI builds it for arm64 phones only, and every other ABI, the emulator check included, keeps the phone's voice. Size work, measured on the host: Gradium's own Android library is 12.0 MB; this one, with link-time optimisation, one codegen unit, size-optimised code around the engine's full-speed maths kernels and stripped symbols, is 5.6 MB (2.1 MB gzipped), with no measurable cost to speed (4.2 against 4.4 times real time). Panics unwind rather than abort (0.4 MB), so a fault in the engine is an error the DJ steps around, not a crash of the music service. Native libraries now go in the APK compressed (`useLegacyPackaging`), so it adds about 2 MB to the download. The 4-bit model was 9.5 MB smaller but ran at 2.7 times real time against 4.3, so the 8-bit one stays. `FlowDj` makes the next break's line a song ahead (`PhononVoice.say`, temperature 0.8, about 15% quicker than Phonon's default pace, one engine thread per two cores up to four, unloaded after 90 s idle) and plays it through an `AudioTrack` (`DjClip`) with the same dip in the music; a break it couldn't prepare gets 4 s to be made on the spot, then the phone's voice says it. Names in capitals are written the usual way first ("SOPHIE" as "Sophie", initials such as MGMT kept; `FlowDjLines.speakable`). Up next has a Flow DJ switch with the voice's name right under Endless radio (`QueueRadioRows.kt`, which also takes the Endless radio row out of `QueueList.kt`, and unused imports go). New strings: nine; `dj_detail` drops "in your phone's own text-to-speech voice".
- **Upstream files:** QueueList.kt, app/build.gradle.kts (`jniLibs.useLegacyPackaging`), strings.xml, store_inventory.tsv (one row added, one reworded), .github/workflows/fork-sync.yml (cache and build the engine before the APK). **Upstream PR:** none. **Re-apply or drop:** keep.

### 172. Graphite, a first test look: charcoal, one orange accent, Space Grotesk headings and keycap transport keys (Duet), Dec 25

- **Change:** Owner, 25 Dec, after the Graphite mockups: "Get a Graphite mode in there too, doesn't have to be perfect but as a test". A Graphite palette (`ThemeMode.GRAPHITE`, `GraphitePalette` in `Graphite.kt`): gi-graphite's tokens in the dark style (background #191B1E, raised #25282D, text #ECECE8, muted #A0A4AA, accent #FF641E) and Porcelain's in the light one (accent #B23B12 for contrast). It sits outside Flow's own catalogue, in `ThemeCatalog.forkPalettes` and `FlowPalettes.forMode`'s fallback (`ForkPalettes`), so Flow Desktop's 26 stay as they are; the theme picker offers `ThemeCatalog.all`. While it shows, headings (display, headline and title styles) are Space Grotesk (SIL Open Font License; `res/font/space_grotesk.ttf`, the 137 KB variable font, licence in `assets/licenses/space-grotesk-OFL.txt`) unless you picked a font of your own, and the music player's transport keys are raised keycaps, lit at the top, shaded at the bottom with a 1 dp edge (`Modifier.keyFace`, `LocalGraphite`). Not yet: the keycaps elsewhere, Plex Mono readouts, Doto, wells and haptics.
- **Upstream files:** Theme.kt (enum entry, `LocalGraphite`, headings), FlowPalettes.kt (one line, no growth), ThemeCatalog.kt, ThemeViewModel.kt, MediaPlaybackControls.kt, strings.xml (two strings). **Upstream PR:** none. **Re-apply or drop:** keep.

### 173. Mood and lyrics catch up on your whole listening history, in the background (Duet, Milestone 2), Dec 25

- **Change:** Owner, 25 Dec: "Can they catch up my whole history on everything, and run more often?", then "Mood can go faster if the music I have is already downloaded in liked songs". `HistoryCatchUpWorker` runs `HistoryCatchUp` about every 15 minutes (WorkManager's shortest period) on an unmetered network with the battery not low, playing or not; either model coming on schedules it, and it stops scheduling itself once both are off. Each run has an 8-minute budget: mood first reads up to 80 finished audio downloads straight from their files (`DownloadDao.completedAudioSongs`, no network), then streams 8 more songs from the history, most played first, 3 s apart; lyrics reads 40 songs' lyrics through the player's own `LyricsHelper` (`MeaningMemory.readNow`). The history is every song in `imported_listen_events`, Last.fm imports and plays here alike, grouped by artist and title (`ImportedListenDao.historySongs`, a query only, no schema change). A song known only by name is searched once by artist and title, 12 searches a run at most, and used only when `SongIdentity.sameSong` agrees. `MoodHead` fetches only the stretch mood listens to (from 30 s in, 12 s) of the song's smallest audio stream with one ranged request, about a third of a megabyte, decodes it with `MediaCodec` and deletes the part file; `MoodMemory.listenTo` scores it exactly like the tap's copy. Songs tried are kept as key hashes (`TriedSongs`: `mood_catch_up_v1.bin`, `lyrics_catch_up_v1.bin`, profile private) so a song with no lyrics or no stream isn't fetched every run.
- **Upstream files:** DownloadDao.kt (one query and `DownloadedSong`), store_inventory.tsv (three rows). **Upstream PR:** none. **Re-apply or drop:** keep.

### 174. Liked songs and other collections compose their rows as they scroll in, after a prefetch crash (Duet), Dec 25

- **Change:** Owner's crash report, 25 Dec, build 321 on a Galaxy (Android 17): with about 20 downloads updating a collection's rows at once, just after the app came back from the background, Compose 1.13.0-rc01's lazy-list prefetcher applied a paused composition to a track row whose node had been detached, and the app crashed (`ComposePausableCompositionException`, "onReuse is only expected on attached node"). Compose has no switch for pausable prefetch any more (checked against `ComposeFoundationFlags`, `ComposeUiFlags` and `ComposeRuntimeFlags` on androidx-main), so `MusicCollectionList` now passes a zero cache window (`ComposeAsTheyScrollIn`, `LazyLayoutCacheWindow(0f, 0f)`), and composes no row ahead of time. A workaround, not a fix: it can't be reproduced here, and the same row is used in other lists. The memory peak ten seconds earlier is a separate matter, left for the performance pass.
- **Upstream files:** MusicCollectionList.kt. **Upstream PR:** none. **Re-apply or drop:** drop once a Compose release fixes paused prefetch.

### 175. Live recipe fallbacks encode their route fields in plain Kotlin (Duet, after the media merge), Dec 26

- **Change:** Owner, 26 Dec, handing Astra's media work over: "You can fix it". Astra's nightly 325 and the combined build failed one unit test, `LiveStreamPlayerLifecycleTest` ("retry after an exhausted plan rebuilds the player..."), with "encode(...) must not be null": `encodeLiveRecipeFallbacks` and `parseLiveRecipeFallbacks` used `android.net.Uri.encode` and `decode`, which a plain JVM test gets as stubs returning null. `RecipeFieldCodec` does the same percent-encoding in plain Kotlin (ASCII letters, digits and `_-!.~'()*` kept, everything else as uppercase UTF-8 escapes; checked against `Uri.encode` on known strings and by round trip), and a malformed escape now rejects the entry instead of passing a replacement character on. Routes built by older builds read back the same. The CI test job also posts failing tests as annotations, so they can be read without the log.
- **Upstream files:** none (`LiveRecipeFallbacks.kt` and the workflow are the fork's). **Upstream PR:** none. **Re-apply or drop:** keep.

### 176. The media merge without the Reelix episode adapter (Duet), Dec 26

- **Change:** Owner, 26 Dec. This branch carries Astra's media work without its Reelix episode adapter: commits 223ebc31d and e248dc555 are taken back, so every file they touched (the adapter, its route fetcher and policy, the native adapter registry, `VideoBrowseModule` and their tests) reads as it does on Ultra dd9feb592. The rest of Astra's work, NFB, FramaTube, early title details and the live recipe fallback fixes, stays as it was.
- **Upstream files:** none. **Upstream PR:** none. **Re-apply or drop:** keep.

### 177. The media side's look: open-source artwork and shelves, posters in tall frames, plain labels, the live channel list (Duet, Milestone 2), Dec 26

- **Change:** Owner, 25 Dec: "polish up how the media side looks", then screenshots of 330's search, Live TV tab and live player. Rows for FramaTube, NASA and Cinemata show the film's own image, read from the catalog answer the source already sends (`NativeArtwork`: PeerTube's `thumbnails` list nearest a row's width, else its older preview path; NASA's preview link on its asset host; MediaCMS's `thumbnail_url`), each a plain https address on the source's own host, no extra request; a non-YouTube row no longer gets a YouTube fallback image. Movies and Live TV offer shelves from the open sources under the picks (`VideoBrowseShelfLoader`: NFB, Internet Archive, Cinemata, ARTE, UbuWeb, NFAJ, NASA, DVIDS, FramaTube, the Old Timey Computer Show), up to eight playable titles each; opening a tab still asks no source, a tap does, and later tabs fill on their own for the visit (Milestone 2 B1). Online search results show posters in a 2:3 frame (`VideoPosterThumbnail`). Labels in plain words: "AnantPlay recipe" reads "Hand-picked official channels", "Provider live stream" "Live channel", "Provider VOD" "On demand", "Original provider" "Direct", "Official alternative" "Official upload"; a row's detail line is muted instead of orange; a live channel's badge says Live. Media lists and the snackbar clear the mini player (`LocalFlowBottomInsets.contentBottom`). Under a live channel's picture, the Live TV tab's other live channels (`LiveChannelList`), so one tap switches. Graphite's Space Grotesk headings now set each weight on the variable font, which drew every weight light before.
- **Upstream files:** strings.xml (eight values reworded, six strings added). **Upstream PR:** none. **Re-apply or drop:** keep.

### 178. Graphite's labels in IBM Plex Mono, its chips in capitals (Duet), Dec 26

- **Change:** Owner, 26 Dec, sending their launcher's screenshots: "Also for Graphite". While Graphite shows and no font of your own is picked, label styles (chips, buttons, readouts and small captions) are IBM Plex Mono Medium (SIL Open Font License, the unmodified 137 KB file as `res/font/ibm_plex_mono_medium.ttf`, licence in `assets/licenses/ibm-plex-mono-OFL.txt`), run a little wide, as the launcher, its style notes and the Graphite mockups set them; body text stays as it was. `FlowFilterChip` and `FlowDropdownFilterChip` write their label in capitals under Graphite (`LocalGraphite`). Not yet: keycaps beyond the music player's transport, tick-marked sliders, the orange waveform seek bar.
- **Upstream files:** FlowFilterChip.kt. **Upstream PR:** none. **Re-apply or drop:** keep.

### 179. The downloaded-songs list and the downloads table are read once for the whole app, after a memory peak in a bulk download (Duet), Dec 26

- **Change:** Owner's crash report, 25 Dec, build 321: while about 20 songs downloaded, the Java heap swung between 100 and 256 MB within a second, many times over (the memory trail's `download: remux` and `end` lines), with 245 collections in the session. `DownloadManager.downloadedTracks` was a cold flow that seven screens and the music player each collected on their own, so every progress write (several a second per running download) ran the audio-downloads query, its relation load, the stored-tracks JSON parse and the file checks seven times; `VideoDownloadManager.allDownloads` likewise ran once per watcher (the video player, Library, Home, Downloads, quick actions, the widget). Both now share one reading (`shareIn` on the application scope, kept five seconds after the last watcher leaves and then dropped, so a later reader starts fresh). The Downloads page reads its own copy of the songs list (`freshDownloadedTracks`), so a scan or regained folder access still checks every file again; `downloadedVideos` still checks files per reader, now from the shared rows. Not measured on a phone yet.
- **Upstream files:** DownloadManager.kt, VideoDownloadManager.kt (600 lines, at its ceiling), DownloadsViewModel.kt. **Upstream PR:** none. **Re-apply or drop:** keep.

### 180. The streaming-site lookup, the ArrowTV episode route and B98.TV come out (Duet), Dec 26

- **Change:** Owner, 26 Dec: take them out, "but do not actively prevent modularity if one privately chooses to use them", then "Sure move it over there too" for B98.TV. Ultra as it stood (81bb14e76) is kept untouched on `relay/ultra-with-streaming-sources`. `OnlineProviderDirectory.Default` now ships no provider pages (the class, its URL templates and `OnlineMediaSearch` stay, so a directory can still be handed in). `ProviderNativeAdapterRegistry` keeps its interface and `Empty`, and the app wires `Empty`; the ArrowTV adapter, its route fetcher, grant parsers, request policy, evaluation records and tap-time route resolver are gone, along with the live screen's and search's episode-route branches (an episode-kind recipe argument now reads as no request). B98.TV leaves the native sources (provider, adapter, request policy, registry rules), leaving thirteen. Nothing checks for or refuses a source someone adds privately. Online title search still shows Cinemeta details and official channel episodes. Tests that only covered the removed parts are deleted (ArrowTV adapter, episode route playback and identity, the live episode route, the shipped-directory and tier tests); shared tests lose their B98 or route cases, provider counts drop to thirteen, and one unsupported-input check uses UbuWeb with a TV title instead of B98 with a movie.
- **Upstream files:** none (all media browse files are the fork's). **Upstream PR:** none. **Re-apply or drop:** keep.

### 181. More reasons behind radio picks, and a DJ that says them in more ways (Duet, Milestone 2), Dec 26

- **Change:** Owner, 26 Dec: "give the DJ more dynamic talking, way more reasons for an algorithm to pick (make it interesting)". The "your listening" lane takes four more links, each a fact the listener's own history shows (`MusicWildLedger`, read off the monthly ledger beside the brain): a past month's clear most played song (at least three plays, ahead of the next song, copies counted together; said with its month, "March", or "March 2025" past a year), a song played in this calendar month last year, a song played eight or more times that has rested two months, and another artist's song from the seed's decade but not its year. Month links wait until the song has rested two weeks. They take turns with the lane's other reasons and go to other artists, as the year, word, colour and hour links do; the queue's reason line names each (`RadioWhyLabel`). The DJ (`FlowDjLines`) now says the link and the song's own note together, voices the reasons it skipped before (a shared word, a cover's colours, the same album or genre, YouTube Music's radio, YouTube's up next, SoundCloud's related, Bandcamp's suggestions), says three or more new songs in a row as a run, now and then says a song plays from your downloads, sometimes goes straight to the next song, and has two to four wordings for most parts, picked by the two songs' ids so a take made ahead still matches. Seed 0 keeps the old plain wording.
- **Upstream files:** strings.xml (forty-nine strings and a plural added). **Upstream PR:** none. **Re-apply or drop:** keep.

### 182. Graphite: wells and raised keys across the app, its radii, a fader seek bar, key taps (Duet), Dec 26

- **Change:** Owner, 26 Dec: "improve the Graphite theme", after sending their launcher's screenshots. While Graphite shows, the colour scheme is laid out as the style sets surfaces (`withGraphiteLayers`): the lowest container (text fields, tracks, info wells) is recessed below the page (#121416 in charcoal), cards sit on the raised panel colour, the highest containers, selected chips and the tab indicator are a raised key a step lighter, edges are the style's hairline, and the third colour is its success green. Shapes take Graphite's radii (12 for chips and keys, 16 for cards, 24 for large panels). The player's plain seek bars become a fader (`GraphiteSeekBar`): a recessed slot with an engraved step every twentieth and a longer one at each quarter, the played part in the accent, and a small raised keycap thumb with an accent line; the wave styles stay waves, and no waveform is drawn, since Flow has none to draw truthfully. Transport keys tap (a virtual-key haptic) as they're pressed, and Play no longer also taps on release under Graphite. Settings' section labels (`FlowSectionHeader`) read in muted capitals, as the style's labels do, so the accent stays on the one key that matters. Not yet: numbered section labels, ripple-free presses.
- **Upstream files:** Theme.kt, MediaPlaybackControls.kt, PlayerProgressSlider.kt, FlowListRows.kt. **Upstream PR:** none. **Re-apply or drop:** keep.

### 183. A song's About section shows what Flow knows of it, and MusicBrainz errors say what went wrong (Duet), Dec 26

- **Change:** Owner, 26 Dec: "if I could see that with other info about each song in an about screen that'd be cool (also it says it can't reach musicbrainz)". The song menu's Details page gains a "What Flow knows" group above the credits (`SongKnowledgeSection`): how many times you've played the song and when you last did; the mood the mood model heard and its top three sounds (YAMNet's own class names, the catch-all "Song" left out), or that the model is off or hasn't heard the song yet; up to three songs from your history that sound closest (the same comparison Flow stations use); and whether the lyrics model has read it, with up to three songs you've played whose lyrics read closest. Nothing is stored that wasn't already. The credits search now names its failure: MusicBrainz busy (a 503, after one retry two seconds later), too slow, no connection (no address, refused or a TLS failure, which a proxy can cause), or the HTTP code it answered with; the failure is also logged under `CreativeCredits`.
- **Upstream files:** MusicQuickActionsSheet.kt (its two credits calls now call `SongAboutSections`; no lines added), strings.xml (the YAMNet class names, thirteen About strings and a plural, four credits errors, one credits error reworded). **Upstream PR:** none. **Re-apply or drop:** keep.

### 184. Graphite cloned from the owner's launcher files: keys that sink, switch keys, the Deck's waveform, Inter, no ripple (Duet), Dec 26

- **Change:** Owner, 26 Dec, sending the full Graphite clone (style guide, kit, Deck, rack and key bar specs, fonts): "Complete graphite files so you can clone the look 1:1 for Flow". Under Graphite: keys are mounted as the launcher's CAP is, standing 4 dp above a dark base and sinking to 1 dp while held, springing back (damping 0.85, stiffness 1500); the accent key (Play) is lit and shaded harder with a brighter edge (ACAP). The music player's transport is the Deck's: previous, Play (accent, 1.4 wide) and next on 50 dp keys 8 dp apart, 12 dp corners, grey glyphs on the side keys. The player's lyrics, shuffle, repeat, queue and sleep toggles are switch keys (TCAP): raised with a grey glyph when off, sunk flush into a dark well with the glyph lit and a 6 dp accent marker when on, with a toggle click. The seek bar is the Deck's waveform (bars every 5 dp, 3 dp wide, heights a pattern hashed from the title with the launcher's formula, played part in the accent, a 2 dp playhead), replacing entry 182's fader; it's a pattern, not the song's loudness. The cover sits in a slim recessed bezel (WELL, 3 dp). Body text is Inter (OFL, `res/font/inter.ttf`, fixed at its text optical size and cut to Latin, Greek and Cyrillic, 417 KB; licence in `assets/licenses/inter-OFL.txt`) unless you picked a font of your own. Ripples are off app-wide (rule 5); the TV theme keeps its own focus rings. Not done: Plex Mono Light and Doto (Flow has no big clock or dot-matrix display to use them), numbered section labels, keycaps beyond the player.
- **Upstream files:** Theme.kt, MediaPlaybackControls.kt, PlayerSecondaryActions.kt, NowPlayingSlotContent.kt. **Upstream PR:** none. **Re-apply or drop:** keep.

### 185. The mood line names the mood a song leans toward, This artist radio counts shared songs, and the README and an explainer describe Ultra (Duet), Dec 26

- **Change:** Owner, 26 Dec, after build 338: a screenshot of "No one mood stood out to the mood model" ("Oh come on"), a screenshot of a This artist radio refusing with "Only 6 songs fit, at two per artist" ("this error is annoying"), and "Yes and update readme" to a page explaining Ultra's music. The About section's mood line now names the mood the model leans toward ("Mood: leans tender") when no mood reaches the floor radio uses, and says plainly when it heard none; its sounds line shows the strongest genres that reach a quarter of the top one, since the model's genre scores run low on most songs (`MoodProfiles.leaning`, `sounds`). A This artist station no longer holds the artist's shared songs ("X, Y", "X & Y", "X feat. Y") to two in ten: any song whose credit names the station's artist is exempt (`stationExemptArtists`), and its too-few error says how many songs by the artist turned up. The README opens with what Flow Ultra is (a personal fork, its nightly, what it adds) above upstream's README, kept as it was; `docs/ultra/how-it-works.md` explains the music side section by section.
- **Upstream files:** README.md (a Flow Ultra section above upstream's, which loses only its top banner, badges and links), strings.xml (two strings added, one reworded). **Upstream PR:** none. **Re-apply or drop:** keep.

### 186. Sound fingerprints for "sounds like", lyrics compared without the library's average, and a match check (Duet), Dec 26

- **Change:** Owner, 26 Dec: "Closest is sound is also shaky. Maybe we do need proper testing/benchmarks/tweaking", then "And the lyrics too". The mood model now keeps each song's sound fingerprint as well as its scores: YAMNet's 1,024-number embedding, averaged over the patches it heard and folded to 256 numbers by a fixed random projection (`SoundPrints`, `music_sound_v1.bin`, about 260 bytes a song). Songs are compared by the cosine of their fingerprints with the library's average taken off, falling back to the genre and mood scores where a song has no fingerprint yet, in Flow stations and "closest in sound". Songs heard before fingerprints were kept are heard once more, as they play and by the history catch-up (its tried list moves to `mood_catch_up_v2.bin`). The About section's lyrics matches are compared with the library's average lyrics vector taken off too (floor 0.25). Settings › Your taste gains "Check closest-song matches" (`MatchCheck`): for up to 300 songs that share an artist with another, how often the closest song by each method (fingerprint, scores, lyrics centred, lyrics as stored) is by the same artist, against what random picks would score. It only reads.
- **Upstream files:** strings.xml (nine strings added). **Upstream PR:** none. **Re-apply or drop:** keep.


### 187. Radio starts from YouTube Music's again; personal songs need two ties to the seed; one version per radio; a skip scoreboard and a decision log (Duet), Dec 27

- **Change:** Owner, 27 Dec, with screenshots of YouTube Music's "nuts (instrumental)" and "CD Player, Pt. III" mixes beside Ultra's drifting Up next: "The main goal of our algorithm is that it should BE BETTER than YouTube Music alone. It shouldn't toss Travis Scott in a vaporwave station just because I listen to it at 5:30 PM", then outside reviews (Astra, Gemini) that agreed on the fix. A song's autoplay starts from YouTube Music's track radio again, chips included; Flow's own station (M2 A1) takes over only when YouTube Music has none for the song (`MusicRadioSession.start`). Songs from your files and your listening need two of three ties to the seed before any reason can pick them: an artist YouTube Music's radio played for this radio (or the seed's), the next-song model's 150 likeliest songs after the seed, or a sound fingerprint at 0.6 or closer (`RadioFit`, gating `RadioLanes.files` and `listening`); the songs the model keeps with the seed join the "same sittings" reason. Every version of a song shares a versionless key (`stationBaseKey`), so a radio and each batch play one version (`MusicRadioPlanner.keysOf`, `RadioBlend.mix`). Sound likeness no longer falls back to the genre and mood scores, which the match check found no better than chance (`MoodMemory.alike`). Each finished radio song counts as played or skipped under its source, with YouTube Music songs Flow's taste moved three or more places up counted apart (`RadioScoreboard`, `radio_scores_v1.bin`, fading by half every two weeks); a source skipped 10 points more than YouTube Music's own over 20 or more songs gets half its dial while that lasts, and YouTube Music's own order stays if the moved-up songs lose, without changing the stored dials. Settings › Playback › Radio mix shows the numbers as a rough guide. A log on the phone keeps each radio's YouTube Music list in its order, the songs served with source and YouTube Music rank, how many the fit check turned away, and how each song ended (`RadioLog`, `radio_log_v1.jsonl`, newest 4 MB plus one older file). The session's ordering helpers moved to `RadioOrder`.
- **Upstream files:** MusicRadioPlanner.kt (`keysOf` adds versionless keys), PlaybackDialogs.kt and PlaybackSettingsViewModel.kt (the scoreboard reaches the Radio mix dialog), strings.xml (eight strings added), store_inventory.tsv (two rows). **Upstream PR:** none. **Re-apply or drop:** keep.

### 188. Start radio opens YouTube Music's mix too, and taste moves a YouTube Music radio song up five places at most (Duet), Dec 27

- **Change:** Owner, 27 Dec, forwarding Astra's read of the source: a one-tap Start radio still opened Flow's own station for every song with an id (`defaultRadioRouteFor`), and Flow's taste order could carry any YouTube Music radio song to the top. A one-tap Start radio now follows `radioRouteFor`: a YouTube song starts from its YouTube Music mix and a file or web song from Flow's station; the Start radio dial opens on the mix where the song has one. `defaultRadioRouteFor` is no longer called and stays for its test. YouTube Music's radio pages are taste-ordered with each song held to at most five places ahead of where YouTube Music put it (`RadioOrder.youTube`); a song may still drop as far as taste sends it.
- **Upstream files:** MusicPlayerViewModel.kt (`startRadio` reads `radioRouteFor`; StationPage.kt and RadioRoute.kt are fork files). **Upstream PR:** none. **Re-apply or drop:** keep.

### 189. Which songs keep company, from the whole ledger, and radio ties to YouTube Music's opening songs (Duet), Dec 27

- **Change:** Owner, 27 Dec, forwarding Astra's and Gemini's reviews and source audit: the music brain keeps only its 1,500 strongest song pairs, the Last.fm import's replay leaves its pairs behind (`MusicBrainImport.mergeInto`), and the "your listening" lane reads only the few hundred songs in the brain's working memory; and "learn the musical neighbourhood": judge a personal song against YouTube Music's opening list, not the seed alone. `SongCompany` is built on the phone, while nothing plays, from every listen in the ledger (`SongCompanyMemory`, `song_company_v1.bin`, rebuilt after 300 new listens): within a sitting (no gap over 30 minutes), two songs keep company once however often they meet within five places; pairs held by two or more sittings score both / √(each × each), shrunk by both / (both + 5), sittings over 40 songs counting less; each song keeps its closest 64, its name and any YouTube id the ledger knows; the sittings are kept for a later "old sittings like this one" search (`SongCompany.recall`, not used yet). `RadioFit` now asks two of four ties: an artist of the seed or of YouTube Music's radio; the owner's sittings tying the song to the seed (`SongCompany` neighbours or the next-song model's 150 likeliest); the owner's sittings tying it to two or more of YouTube Music's first 30 songs for this radio; a fingerprint at 0.6 or closer. Songs those sittings tie in that the brain's working memory lacks join the listening lane's pool when the ledger knows a YouTube id (up to 40 a batch, `Gate.companions`), labelled "you play it in the same sittings as" the song they keep company with (`WildLinks.withAbout`). SoundCloud's and Bandcamp's search by the seed's artist name, used when they have no copy of the song, is gated the same way, since on a fan's upload that name is the uploader's. The brain's own pair caps and merge are unchanged.
- **Upstream files:** store_inventory.tsv (one row). **Upstream PR:** none. **Re-apply or drop:** keep.

### 190. Music search says when it can't read your files, and asks (Duet), Dec 27

- **Change:** Owner, 27 Dec: "my local library just fuckin disappeared from search … I can't find HOLD TIGHT", with no "On this device" shelf for any song. Search shows your files only when Flow may read the phone's music, and the one screen that asked for that, the local media page, is no longer in Library, so without access the shelf never appeared and nothing said why. Music search now shows "Your music files aren't in search" with an Allow button when Flow can't read music; it asks for the permission, or opens Flow's app settings once Android won't ask again, and rereads the device when access arrives (`MusicSearchFilesAccess`, `DeviceMusic.refresh`).
- **Upstream files:** MusicSearchBody.kt (one item), strings.xml (three strings). **Upstream PR:** none. **Re-apply or drop:** keep.

### 191. A station from a fan's "Artist - Song" upload starts from the named artist, not the uploader (Duet), Dec 27

- **Change:** Owner, 27 Dec, with Astra's trace request: radio from "Lil Uzi Vert - Get Back (Waves)", uploaded by lepreezy, played lepreezy's other uploads labelled "Your station". A track seed took its first credited artist and channel (`StationSeed.track`); on a fan upload that is the uploader, and `StationPool` read the uploader's channel page as the artist's own songs (ring 0). A seed with no album whose title splits as "Artist - Song" naming someone other than the uploader (`SongIdentity.titleCredit`) now starts from that artist and song, with no channel id, so the uploader's channel is never read as the artist's page.
- **Upstream files:** none. **Upstream PR:** none. **Re-apply or drop:** keep.

### 192. Radio reasons name the tie that let a song in, and the radio log can be saved (Duet), Dec 28

- **Change:** Owner, 28 Dec, "Radios next", after radio screenshots where songs read "what you play around this time". In the listening lane a song your sittings tie to the seed (played after it, or with it or the radio's opening songs) is now named for that tie; the looser reasons (the hour, a year, a month, a word, a cover colour) name only songs that fit the seed some other way. The Radio mix dialog gains Save radio log, which copies `radio_log_v1.jsonl` (older part first) to a file the listener picks, so they can send what their radios played and skipped.
- **Upstream files:** PlaybackDialogs.kt (passes the save), PlaybackSettingsViewModel.kt (`saveRadioLog`), strings.xml (three strings). **Upstream PR:** none. **Re-apply or drop:** keep.

### 193. Endless radio after a queue starts from the song playing near its end (Duet), Dec 28

- **Change:** Owner, 28 Dec: "Part of the issue seems to be radio versus endless radio being different quality". Start radio seeds from the song picked, at once. Endless radio seeded every new queue when it began, from the song it began with, so after an album, a playlist or a shuffled queue the radio followed a song from long before. A new queue of more than four songs now waits until three songs are left in play order (shuffle included) and seeds from the song then playing (`QueueTail`); a queue of four or fewer, and a playlist's own mix, start at once as before. `MusicRadioSession.youTubeMusic` and `taste` moved to `RadioOrder` to keep the session under its size.
- **Upstream files:** none. **Upstream PR:** none. **Re-apply or drop:** keep.

### 194. Your queues: several radios, playlists and queues kept at once, each picked up where you left it (Duet), Jan 2

- **Change:** Owner, 2 Jan: "I should be able to choose to have multiple radios or playlists or queues going, saved, so if I feel like switching over to one I can pick back up." Up next's saved-queue button (now a stack with a count) opens Your queues. Keep this queue names the queue playing (or renames it when it is kept already); tapping another queue switches to it at the song and place it was left, its radio starting again from that song if it ran one. Every switch first keeps the queue playing where it is, named or not: one you never named is kept under its "Playing from" name, and at most four of those stay, oldest out first, before any you named. While a kept queue plays it follows you song by song (`SavedQueues`), so starting a playlist over it still leaves it where you were. The queues stay in the fork's `fork_music_queues` store as one JSON value; each queue gains its song, place, name it played from, radio flag, kept-by-you flag and last-used time, which older saves read as unset. The queue playing still resumes after a relaunch from its own store, as before.
- **Upstream files:** MusicPlayerViewModel.kt (`saveQueueAs`, `loadNamedQueue`, `deleteNamedQueue` and the switcher's list call `SavedQueues`; the store collector is gone), MusicPlayerUiState.kt (the unused `namedQueues` field is gone), QueueHeader.kt (the button, its dialogs moved to the fork's `QueueSwitcherDialog.kt`), QueueList.kt (`SavedQueueChoice` moved there too), strings.xml (six strings). **Upstream PR:** none. **Re-apply or drop:** keep.

### 195. A bulk download no longer re-reads the whole device library after every file (Duet), Jan 2

- **Change:** Owner, 25 Dec: a memory spike of about 256 MB during bulk downloads, left for Milestone 2's performance pass. Every finished download is handed to the media scanner, and every change the scanner reports made the library read the whole device again, tags included, 750 ms later; a tag pass still running was cancelled and started over. While changes keep coming, the library is now read at most once every ten seconds, and once more after the last change (`LocalLibraryLoader.minReloadGapMs`, set by `LocalMediaRepository`), so a new file can take up to ten seconds to show up in the library during a burst. This is a second cause found in the code, beside the one already fixed (every screen reading the whole download list on each progress write, now one shared reading in `DownloadManager`); the memory itself has not been measured before or after.
- **Upstream files:** LocalLibraryLoader.kt (the gap, default 0 as before), LocalMediaRepository.kt (sets it). **Upstream PR:** none. **Re-apply or drop:** keep, and measure on a phone.

### 196. A cold radio restarts near the song, Start radio waits for the other sources, and saved queues keep their radio songs (Duet), Jan 2

- **Change:** Owner, 2 Jan on nightly 364, with screenshots: "if something is too obscure it just goes off the deep end", "yt music officially is better" (IanPlug's "Higher Than U": Flow played Baby Shark, New Year's songs and the Clyde Cline meme; the official app played the song's own scene), "could use more from other sources (manual start radio button also seems to only be YouTube music)", and "Queues should also save the in state endless radio results". Flow asks YouTube Music signed out, so for an obscure song its radio is filler. A radio page where fewer than 3 of the first 20 songs are by artists the listener has played (the seed's own artist counted twice at most; never judged with under 300 known artists) is cold (`ColdRadio`): it restarts from a song in YouTube's up next or YouTube Music's related songs for the seed by an artist the listener plays (`YouTubeRadioFeed.restart`, up to three tried), else the mix is dropped (`dropMix`) and the radio opens on its other sources without the station; a cold refill page is dropped too. The radio log writes each cold page with its warm count and the song that restarted it. The other sources now get 4 s rather than 1.5 s to land in a batch; in the Jan 2 log from nightly 355, 85 to 100% of most first batches were YouTube Music's. A saved queue keeps the radio's pool beside its songs, and switching back hands it to the radio (`KeptRadioPool`), which plays on from it rather than starting a new radio.
- **Upstream files:** MusicPlayerViewModel.kt (`loadNamedQueue` restarts a radio only when the queue kept none of its songs). **Upstream PR:** none. **Re-apply or drop:** keep.

### 197. Radio refills start from songs you played through, and a Live TV guide sits beside Twitch and Kick chat (Duet), Jan 2

- **Change:** Owner, 2 Jan: the radio "drifts back to bad radio", then "Keep going. Don't stop" on Milestone 2. In the Jan 2 radio log from nightly 355, songs from a radio's second batch were skipped more than its first (35% against 23%), and YouTube Music's places 11 to 30 more than its top ten (20% against 11.5%); a refill read the mix's next, deeper page. A radio song the listener plays to the end now starts the next refill from the top of its own YouTube Music radio (`YouTubeRadioFeed.landed`, the last five such songs, each once); the mix's deeper pages follow only when no such song is waiting, and a tuned or playlist mix refills as before. Milestone 2 B3 (relay #72): a Twitch or Kick stream gets a Chat and Channels tab pair (`LiveGuidePane`); Channels lists the Twitch and Kick channels watched since the app started (`WatchedLiveChannels`, in memory only) and then the Live TV tab's live channels, and a Live TV channel's list under its picture gains the same watched channels. Picking one replaces the channel playing.
- **Upstream files:** LiveStreamScreen.kt (the guide in place of the bare chat pane, records the channel watched), LiveStreamRoute.kt (the Twitch and Kick page opens a picked channel, video or Live TV channel in its place), strings.xml (four strings). **Upstream PR:** none. **Re-apply or drop:** keep.

### 198. A video that keeps failing stops and says why instead of reloading forever (Duet), Jan 2

- **Change:** Milestone 2 B4 (relay #73), with relay #66 item 1.3. A playback timeout and an error code the player has no recovery for each reloaded the video with no limit, and a network error under a quality the listener pinned reloaded that same quality every time after the second. Each video now gets three such reloads (`PlaybackRetryBudget`, reset with the video): a timeout or unknown error past them stops playback with "Playback stopped after several tries" and the error's name, and a pinned quality steps down a quality, as Auto does. HTTP statuses keep their own handling (an unhandled status still goes to the error screen, which names it).
- **Upstream files:** PlayerErrorHandler.kt (the budget on those three paths and the stop with its message), strings.xml (one string). **Upstream PR:** none. **Re-apply or drop:** keep.

### 199. Anime and TV series search for full episodes, not the bare category word (Duet), Jan 2

- **Change:** Milestone 2 B1 (relay #70), owner's test: "Opening Anime shows series with episodes, not random clips and AMVs." The Anime and TV series tabs searched YouTube for the bare words "anime" and "tv series", which brought fan edits, clips and trailers. They now search for "anime full episode official" and "tv series full episode", with the same video filter as before (a length filter would change what `VideoBrowseCatalogTest` pins, so it waits on the owner); the approved recipe picks still lead each tab, and Movies, Live TV and Sports are unchanged. Native-provider catalogs grouped by title are still to do.
- **Upstream files:** VideoBrowseCatalog.kt (the two search words). **Upstream PR:** none. **Re-apply or drop:** keep.

### 200. A station's reads inside one stage run together (Duet), Jan 2

- **Change:** Milestone 2 A5 (relay #16, ULTRA-016 spec of 23 Dec). A station made every read one after another: a one-song Explore station waited on 12 to 16 network reads in a row. Inside each stage (the seed artists' channel pages, their albums, the artist-search fallback, the first ring's related graphs, the similar artists' pages, the second ring's related graphs, the genre searches) the reads now run together, at most four at a time (`StationPoolBuilder.readAll`), and their answers are folded in list order, so the pool, its ring counts and its gaps are what the sequential loop made and the same calls are made; only the waiting overlaps. A cancelled station stops every read of the stage. The stages still run in order, since each takes its inputs from the one before. The station lock (ULTRA-004) is unchanged.
- **Upstream files:** none. **Upstream PR:** none. **Re-apply or drop:** keep.

