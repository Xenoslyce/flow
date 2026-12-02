# Flow fork: handoff notes

Written 2026-12-01 by the agent that built the fork so far, for the next agent (opencode) and for the owner. Read this file first, then `AGENTS.md` at the repo root. Where they disagree, the owner's rules in section 2 win, then `AGENTS.md`.

The owner may send extra asks alongside this file. Treat those as part of the job.

---

## 0. The short version

- This repo is a personal fork of Flow (`Flow-Tube/Flow`), an Android YouTube and YouTube Music client (Kotlin, Jetpack Compose, Material 3, Hilt, Media3). The fork adds a "scrobble this video as music" override, seven Poweramp-style local playback features, Last.fm and YouTube Music history import for the music recommendation engine, and its own CI and updater.
- Branch `bandit` is the one that gets built and shipped. It's at `a302e6046`. Everything is pushed and nothing is uncommitted.
- Nothing after `160c92bad` has been compiled by CI yet. That covers the Last.fm import, the Takeout hook, the player refactor and the Settings rows. Local checks passed (ktlint, unit tests run with plain kotlinc and JUnit), but no Gradle build has run here because Google's Maven host was blocked on the old build machine. The first CI run will be the first real compile, so expect to fix small compile slips.
- The repo is still private. The owner will make it public. Only the owner changes repo settings, secrets or visibility.
- **Next job: song recognition phase 1** (section 8). It upgrades the existing Shazam recognition with what Audile does better: progressive sampling, retries, AudD and ACRCloud as extra sources, and Odesli cross-service links.
- **The one compatibility rule that must never break:** a new build has to install over build 7 (run 46553814158) and keep its data. See section 3.

---

## 1. Repos, branches, remotes

| Repo | Role |
|---|---|
| `Xenoslyce/flow` | This repo. The Android fork. Default branch `bandit`. |
| `Xenoslyce/flow-desktop` | Sister fork of Flow Desktop (Tauri 2). It has only the music override, the fork updater and fork CI. It stays private until the owner says otherwise. Don't touch it unless asked. |
| `Flow-Tube/Flow` | Upstream. Read-only for us: **never** open a PR or push there. |

Branches in `Xenoslyce/flow`:

| Branch | What it holds |
|---|---|
| `bandit` | Everything. This is what CI builds and publishes. |
| `history-import` | Same commit as `bandit` (`a302e6046`). Old work branch, safe to ignore. |
| `feat/music-override` | Goal 1 only, on upstream `943158cb8`. Historical. |

Suggested local setup:

```fish
git clone https://github.com/Xenoslyce/flow.git ~/src/flow
cd ~/src/flow
git checkout bandit
git remote add upstream https://github.com/Flow-Tube/Flow.git
```

Work on a feature branch (for example `feat/recognition-sources`), then fast-forward `bandit` with a plain push when it's green. Don't force-push.

Fork commits on top of upstream `943158cb8`, oldest last:

```
a302e6046 feat(settings): show hi-res output and ReplayGain in Playback settings
52879ca5b refactor(scrobble): drop comments that restate the code
0baa4565b refactor(player): move fork audio and scrobble code out of the music service
913fcfd02 feat(scrobble): learn YouTube Music plays and likes from a Google Takeout
c3cbf6d8e feat(scrobble): import Last.fm history from Scrobbling settings
31600fc96 feat(scrobble): teach the music engine listening history from Last.fm exports
281643069 feat(update): make the fork's update token optional and keep it in DataStore
160c92bad docs(fork): say on the front page that this is a personal fork
4b2983609 ci(fork): run tests and the APK side by side on any runner size
fc1a851d8 ci(fork): build only when started by hand
58009e7a8 feat(audio): add a hi-res output switch to the music player
a03279bb3 test(profile): list picked covers in the store inventory
e30e0f990 feat(localmedia): find cover art for songs on MusicBrainz
7a9c298a3 feat(localmedia): play music folders in track order
355259dd0 feat(eq): pick an equalizer preset for each output
3de5defcc feat(eq): import GraphicEQ.txt onto the graphic equalizer
a31d7ce42 feat(localmedia): play audio files opened from other apps
3bde340ef feat(audio): level files on this device by their ReplayGain tags
1d3538845 test(profile): list the fork's update token store in the inventory
7df4623c2 fix(scrobble): ask for the override view model only when a video shows
... CI lockdown commits ...
0fdc219b9 feat(update): update from the private fork with a GitHub token
631c42e25 feat(scrobble): add treat-as-music toggles and list
e999036e1 feat(scrobble): scrobble videos marked as music
468e37899 feat(scrobble): store videos and channels marked as music
```

---

## 2. Rules (the owner's, plus the ones from AGENTS.md that bite)

The owner's standing rules:

1. **Room schema:** if a feature needs a Room schema change, stop and ask the owner first. Don't edit the schema, the DB version or migrations on your own.
2. **Scrobbles:** scrobble history must never get worse for anything that isn't overridden. Unmarked videos and normal music scrobble exactly like upstream.
3. **Version and docs:** don't bump the app version. Don't edit upstream's markdown docs. Fork-only docs (`.github/README.md`, this file) are fine when asked for.
4. **Strings:** only in `app/src/main/res/values/strings.xml`. Never touch other locales.
5. **UI:** Material 3 tokens only. No hardcoded colors, no gradients, no glass, no glows. Read AGENTS.md's "Anti-Slop" section.
6. **Code:** use existing libraries before writing your own. No new app-owned `getInstance()` singletons. No polling loops (event-driven).
7. **Commits:** one change per commit, written as `type(scope): short description`.
8. **Git:** never force-push, rewrite history or delete branches. Push only to `Xenoslyce/flow` (and `flow-desktop` if asked). No PRs upstream.
9. **Builds:** Linux and Android only. **Never** add Windows or macOS builds, ever. Builds start only by hand (no push, schedule or PR triggers). `fork-guard.yml` turns off any other workflow that shows up.
10. **Secrets:** the owner creates every account, API key, token and signing key and puts them in place. Never commit a secret. Never write one into code, tests, docs or logs. API keys the user pastes into the app stay on the device (DEVICE-scope store, never backed up or synced).
11. **Ambiguity:** if something is unclear, ask the owner instead of guessing.
12. **Third-party code:** Audile and other repos are reference material. Don't run their build scripts or code. Port by reading.

From AGENTS.md (read the whole file, it's long):

- Use flavor-prefixed Gradle tasks: `assembleGithubDebug`, `compileGithubDebugKotlin`, `testGithubDebugUnitTest`. Never bare `assembleDebug`.
- Before committing Kotlin: `./gradlew ktlintCheck` (or `ktlintFormat`, then review the diff). Spotless uses `ratchetFrom`, so any file you touch must pass ktlint in full.
- graphify: if `graphify-out/graph.json` exists, use `graphify query "..."` before grepping, and `graphify update .` after changing code.
- Every new data store must be classified in `app/src/test/resources/profiles/store_inventory.tsv`. `StoreScopeGuardTest` and `BackupRulesTest` fail the build otherwise (section 4).

---

## 3. Compatibility contract with build 7 (don't break it)

The owner runs build 7 (Actions run 46553814158) day to day and will keep it until the next good build. Every new build must install over it and keep its data:

- **Signing:** same keystore, from secrets `NIGHTLY_KEYSTORE_BASE64`, `NIGHTLY_KEY_ALIAS`, `NIGHTLY_STORE_PASSWORD`, `NIGHTLY_KEY_PASSWORD`. Don't rename them and don't add a second key.
- **App id:** `io.github.aedev.flow.nightly.pr`, from `-Pflow.prBuild=true` (see `app/build.gradle.kts`, `applicationIdSuffix`).
- **versionCode** = `GITHUB_RUN_NUMBER`, so every run is higher than the one before. Don't hardcode or bump `versionName`.
- **Updater:** the app reads the `nightly` release of `Xenoslyce/flow`. The asset must be named `flow-nightly-${RUN}.apk`, and the release body keeps its fork-state line (`Run N: bandit <sha> merged with upstream <sha>.`).
- **Room:** no schema change (rule 1).
- **Stores:** don't rename or move existing keys or stores (`music_overrides` in `player_preferences`, `fork_updates`, `fork_audio`, `fork_eq_output_presets` in `audio_settings`, `replaygain_*` in `player_preferences`, `flow_listen_imports_v1.bin`, `filesDir/cover_picks/`).

Known build 7 quirk: it always sends the updater token. If that token expires, its update checks fail until the token is cleared in Settings > Check for updates. Newer builds retry without the token on a 401.

---

## 4. Building and testing

### CI (the real build)

Workflow `.github/workflows/fork-sync.yml`, started by hand only:

```fish
gh workflow run fork-sync.yml -R Xenoslyce/flow                    # build bandit, publish if green
gh workflow run fork-sync.yml -R Xenoslyce/flow -f force=true      # even if nothing moved
gh workflow run fork-sync.yml -R Xenoslyce/flow -f branch=feat/x   # any branch, artifact only, no publish
gh run watch -R Xenoslyce/flow
```

What a run does:
- Merges upstream `main` into the branch **inside the runner only** (`.github/fork/merge-upstream.sh`, which also drops upstream's workflows). Nothing gets pushed back.
- Runs two jobs side by side:
  - `test`: `./gradlew spotlessCheck :app:testGithubDebugUnitTest -Pflow.prBuild=true`
  - `apk`: `./gradlew :app:assembleGithubNightly -Pflow.prBuild=true`, signed with the nightly keystore.
- Publishes to the `nightly` release only for `bandit`, and only when both jobs are green, so a red run can't replace build 7.
- On a merge conflict it stops before building and lists the files in the run summary.
- It skips the build if neither `bandit` nor upstream moved since the last published build, unless `force=true`.

Installing a published build:

```fish
gh release download nightly -R Xenoslyce/flow -p '*.apk' -D ~/Downloads --clobber
adb install -r (ls -t ~/Downloads/flow-nightly-*.apk | head -n 1)
```

### Local (on the owner's machine)

A local debug build has a different app id and signature from build 7, so it installs **beside** build 7, not over it. That's fine for testing.

```fish
./gradlew :app:compileGithubDebugKotlin            # fast compile check
./gradlew :app:testGithubDebugUnitTest             # unit tests
./gradlew ktlintCheck                              # or ktlintFormat
./gradlew :app:assembleGithubDebug                 # APK
```

### Guard tests that catch fork mistakes

- `StoreScopeGuardTest` (`app/src/test/.../data/profile/`): every DataStore, SharedPreferences file, DB and private file must have a row in `app/src/test/resources/profiles/store_inventory.tsv` with a scope (DEVICE, PROFILE, CACHE, DEFAULT_ONLY). Look at the `fork_updates` row as the example.
- `BackupRulesTest` (`app/src/test/.../data/backup/`): stores that must never be backed up go in its `installOnly` set (`fork_updates` is there). Secrets and API keys belong there.
- `MusicBenchmarkTest`: the music engine benchmark. Base `943158cb8` and the fork score the same (quick picks 1.000, discovery 0.100 / 0.800, max run 2, cold pass-through true, 0 blocked leaks). If you touch the engine, re-run it and compare.

---

## 5. What's done, and where the code is

### Goal 1: scrobble a video as music
- A video's menu and the video player's settings have "Scrobble as music" (for the video or the whole channel). Settings > Scrobbling > "Treated as music" lists and removes marks.
- Stored as one JSON string `music_overrides` in the `player_preferences` DataStore (`{"videos":[{id,title,channel}],"channels":[{id,name}]}`), capped at 2,000 videos and 500 channels. It's synced through `SettingsMapper` and carried by backups.
- Main files: `MusicOverrideStore.kt` (with `scrobbleTrack(track, fromVideoList)`), the hooks in `service/VideoPlayerService.kt`, `service/PlaybackServiceEntryPoint.kt` and `service/Media3MusicService.kt`, and the UI in `VideoQuickActionsSheet.kt`, `PlayerSettingsMainPage.kt` and `ScrobblingScreen.kt`.

### Goal 2: Poweramp-style local playback (all CI green at run 46496826733)

| Feature | Commit | Stored in |
|---|---|---|
| ReplayGain for local files (REPLAYGAIN_*, Opus R128_*) | 3bde340ef | `player_preferences`: `replaygain_mode`, `replaygain_preamp_db`, `replaygain_untagged_db` |
| Open audio files from other apps | a31d7ce42 | nothing |
| GraphicEQ.txt (AutoEQ) import | 3de5defcc | ordinary graphic EQ preset |
| EQ preset per output | 355259dd0 | `audio_settings`: `fork_eq_output_presets` |
| Track order in music folders | 7a9c298a3 | reads MediaStore TRACK |
| Find cover art (MusicBrainz + Cover Art Archive) | e30e0f990, a03279bb3 | `filesDir/cover_picks/` (device only) |
| Hi-res output switch | 58009e7a8 | SharedPreferences `fork_audio` / `float_output` |

- Hi-res stays on SharedPreferences on purpose: it's read on the main thread right before ExoPlayer is built, and a DataStore read there would block startup.
- The music service hooks live in `player/audio/HiResOutput.kt` (`HiResRenderersFactory`), `LocalReplayGain.localFileGainDb` and `MusicOverrideStore.scrobbleTrack`. That leaves about 37 fork lines in `Media3MusicService.kt`.

### Goal 3: listening history into the music engine
- Last.fm: Settings > Scrobbling > Last.fm > "Import Last.fm history" takes the scrobbles export (CSV or JSON from lastfm.ghan.nl) and the loved tracks export together. Code: `data/scrobble/history/ListeningHistoryImport.kt` (app-scoped, states `Idle / Reading / Matching / Done / Failed`), UI `ui/screens/settings/scrobbling/ScrobblingHistoryImport.kt`, index entry `ScrobblingIndex.historyImport`.
- YouTube Music: upstream's "Import from Google Takeout" now also feeds the engine from JSON watch history plus music likes (`YouTubeTakeoutImporter.kt` has a new `learnMusic` param, wired in `BackupRepository.kt`).
- Dedupe file `flow_listen_imports_v1.bin` (profile, private), so importing an export twice teaches nothing twice. Checked on a real 97,909-play export: 96,235 kept, re-import keeps 0.
- BitChord, ListenBrainz and Spotify importers were written and then parked at the owner's request. They're kept outside the repo, so don't rebuild them unless asked.

### Fork updater and CI
- Updater: `data/update/fork/ForkUpdates.kt`. The token is optional (DataStore `fork_updates`, DEVICE scope, migrated from SharedPreferences), and a 401 retries without it. The row sits under Settings > Check for updates.
- CI: `fork-sync.yml`, `fork-guard.yml`, `.github/fork/merge-upstream.sh` (section 4).
- Public-repo prep is done: personal-fork notice in `.github/README.md`, disclaimer in release notes, fork-guard ignores PRs from strangers.

### Discoverability (a302e6046)
- Settings > Playback > Music now also has "Hi-res output" and "ReplayGain", found by Settings search and shown with the New badge. File: `ui/screens/settings/playback/PlaybackForkRows.kt`, plus one line each in `PlaybackSections.kt` and `PlaybackIndex.kt`.
- New badges are automatic: any new `SettingEntry` key added to an index's `all` list is marked new for a while (`NewSettingsPolicy`).
- `.github/README.md` has "What's different, and where to find it". Keep it up to date when you add a feature.

### Upstream files the fork touches (where merges conflict)
`service/Media3MusicService.kt` (most likely), `service/VideoPlayerService.kt`, `service/PlaybackServiceEntryPoint.kt`, `sync/mapping/SettingsMapper.kt`, `data/update/GitHubRelease.kt`, `UpdateRepository.kt`, `updater/UpdateDownloadWorker.kt`, `AndroidManifest.xml`, `FlowNavigation.kt`, `IncomingIntents.kt`, `FlowApplication.kt`, the local media files (`LocalMediaStore.kt`, `LocalMediaItem.kt`, `MediaStoreThumbnails.kt`, `LocalFileMenu.kt`, `LocalMediaFilters.kt`, `LocalMediaControls.kt`, `LocalMediaScreen.kt`, `LocalMediaViewModel.kt`), the EQ files (`AutoEqFormat.kt`, `EqLimits.kt`, `EqualizerViewModel.kt`, `EqualizerDialogs.kt`, `EqualizerPresetsPage.kt`), `AudioSettingsSheet.kt`, `VideoQuickActionsSheet.kt`, `PlayerSettingsMainPage.kt`, `ScrobblingScreen.kt`, `SettingsHomeContent.kt`, `YouTubeTakeoutImporter.kt`, `BackupRepository.kt`, `ScrobblingIndex.kt`, `PlaybackSections.kt`, `PlaybackIndex.kt`, `res/values/strings.xml`, `store_inventory.tsv`.

Keep new work in new fork files, with one-line hooks in upstream files, so merges stay cheap. A test-merge with upstream `0cfa7606b` on 2026-12-01 was clean.

---

## 6. What hasn't been checked on a device yet

None of the fork has been tried on a phone by an agent. The owner is testing build 7. Things only read, never run:
- Every menu, sheet and real scrobble.
- Hi-res output (built from reading Media3 1.11's source).
- MusicBrainz and Cover Art Archive live calls (parsing is tested on JSON shaped like their docs).
- The updater token against GitHub's private-repo API.

Device test list (Flow Nightly fork, app id `io.github.aedev.flow.nightly.pr`):
1. Video menu > Scrobble as music. Settings > Scrobbling lists it under "Treated as music".
2. Local tagged file > music player > Audio Effects > ReplayGain mode and preamp. Also Settings > Playback > Music > ReplayGain.
3. File manager > open an audio file > pick Flow. Its folder queues after it.
4. Equalizer > Presets > Import a file or paste an AutoEQ `GraphicEQ.txt`.
5. Equalizer > Presets > Per output. Plug and unplug headphones.
6. Music tab > a music folder plays in disc and track order.
7. Long-press a local song > Find cover art > Search > pick one.
8. Hi-res output on, stop music, play a 24-bit FLAC.
9. Settings > Scrobbling > Last.fm > Import Last.fm history, picking both files.
10. Settings > Backup & restore > YouTube and Google Takeout > Import from Google Takeout, picking every ZIP.

---

## 7. Open items

- [ ] **Owner:** make the repo public, then start a build (`gh workflow run fork-sync.yml -R Xenoslyce/flow -f force=true`). That run is the first CI compile of everything after `160c92bad`.
- [ ] **Agent, after that run:** if it's red, fix the compile or test slips in small `fix(...)` commits and re-run. Don't touch the signing or release steps to make it pass.
- [ ] **Owner decision, pending:** whether `flow-desktop` gets the same public prep. Don't do it unless asked.
- [ ] **Agent:** song recognition phase 1 (section 8).
- [ ] **Owner:** extra asks sent alongside this file.

---

## 8. Spec: song recognition phase 1

### 8.1 Goal

Make Flow's existing "Recognize music" find more songs, faster, and do more with the match. Don't port all of Audile, only what improves recognition quality and sources:

1. **Progressive sampling:** stop always recording a fixed 12 seconds. Send short growing samples and stop at the first match.
2. **Retries:** back off and retry on network errors and 5xx.
3. **More sources:** add AudD and ACRCloud next to Shazam, as the main source or as a backup when Shazam finds nothing. The user pastes their own keys.
4. **Odesli links:** after a match, fetch links to the same song on other services, and use them to fill in the YouTube video id so Flow's Play button works for every source.

Not in phase 1 (phase 2, only if the owner asks): recognizing audio playing on the phone (MediaProjection), a quick settings tile, an offline queue, auto or continuous recognition, lyrics from AudD, a widget redesign, and the native SongRec fingerprint library.

Hard limits:
- **No Room schema change.** Everything maps into the existing `RecognitionResult` and `RecognitionHistoryEntity` fields.
- **No keys in the repo.** Shazam and Odesli need none. AudD and ACRCloud keys are typed in by the user.

### 8.2 What Flow has today

All under `app/src/main/java/io/github/aedev/flow/`. It's built on Metrolist's implementation, so keep the existing credit comments.

| File | What it does |
|---|---|
| `data/recognition/MusicRecognitionRepository.kt` | The orchestrator. Checks mic permission, `AudioRecorder.record()` (a fixed 12 s), resample to 16 kHz, `VibraSignature.fromI16`, `ShazamClient.recognize(signature, ms)`. Exposes `status: StateFlow<RecognitionStatus>`. Errors are matched by message text ("No match", "Too many requests", "timeout"). |
| `data/recognition/audio/AudioRecorder.kt` | `object`. MIC, 44.1 kHz, mono, PCM16, records exactly 12,000 ms into a `ByteArray`. |
| `data/recognition/audio/AudioResampler.kt`, `DecodedAudio.kt` | Resample to the 16 kHz the fingerprint needs. |
| `data/recognition/signature/ShazamSignatureGenerator.kt`, `VibraSignature.kt` | Kotlin Shazam fingerprint (no native lib). Keep it. |
| `data/recognition/shazam/ShazamClient.kt`, `ShazamModels.kt` | Ktor `HttpClient(OkHttp)` built on the app's `OkHttpClient`. POSTs to Shazam's `discovery/v5` tag endpoint with random timezone, geolocation and user agent. Returns `Result<RecognitionResult>`. Same request shape as Audile, so no change needed there. |
| `data/recognition/RecognitionModels.kt` | `RecognitionResult(trackId, title, artist, album, coverArtUrl, coverArtHqUrl, genre, releaseDate, label, lyrics, shazamUrl, appleMusicUrl, spotifyUrl, isrc, youtubeVideoId)` and `RecognitionStatus { Ready, Listening, Processing, Success, NoMatch, Error }`. |
| `data/recognition/RecognitionHistoryRepository.kt` + `data/local/dao/RecognitionHistoryDao.kt` + `data/local/entity/RecognitionHistoryEntity.kt` | Room history. The DAO has `insert` (REPLACE, returns id), `getById`, `setLiked`, `delete`, `search`. |
| `ui/screens/recognition/RecognitionScreen.kt`, `RecognitionViewModel.kt`, `RecognitionHistoryScreen.kt` | The UI. The result card has Play (only when `youtubeVideoId` is set) and Search. The ViewModel's `saveToHistory(result)` saves once per result. |
| `ui/screens/music/EnhancedMusicScreen.kt` (mic icon in the top bar), `ui/MusicNavigation.kt`, the "Recognize music" widget | Entry points. |

Today's weak spots: the user always waits 12 s, there's one sample and one source, no retries, errors are matched on message text, and AudD or ACRCloud matches would have no YouTube id to play.

### 8.3 What to take from Audile

Audile: https://github.com/AudileTeam/Audile, read at commit `12ce80f`. Package `com.mrsep.musicrecognizer`.

**License:** Audile is GPL-3.0-or-later ("Copyright (C) 2023-2026 Aleksey Saenko", per its README) and Flow is GPL-3.0, so porting is allowed. Audile's source files carry no per-file header. For any file you port or closely adapt:
- Add a header comment: "Adapted from Audile (https://github.com/AudileTeam/Audile), Copyright (C) 2023-2026 Aleksey Saenko, GPL-3.0-or-later."
- Add Audile to the fork README's credits.
- Don't copy any API key from Audile. Its Odesli key constant is empty anyway.

Files worth reading (paths are relative to the Audile repo):

| Audile file | Take |
|---|---|
| `core/domain/.../recognition/model/RecordingScheme.kt` | The `RecordingScheme(steps, fallback, encodeSteps)` model and its validation. Port as is. |
| `core/recognition/.../BaseRemoteRecognitionService.kt` | `recognizeUntilFirstMatch(samples: Flow<AudioSample>)`: consume samples in order, stop at the first non-NoMatch result, retry BadConnection or 5xx up to 2 times with backoff (1 s base, doubling, 5 s max, plus 0 to 1 s jitter), and give up 10 s after the last sample. Port the logic. |
| `core/recognition/.../shazam/ShazamRecognitionService.kt` | Shazam's scheme: steps `[3s, 6s]`, then `[3s, 6s, 9s]`, fallback 10 s, `encodeSteps = false`, and a 12 s sample limit. The request itself matches Flow's `ShazamClient`, so only take the scheme. |
| `core/recognition/.../audd/AuddRecognitionService.kt` + `audd/json/AuddResponseJson.kt` + `AuddResponseJsonMapper.kt` | REST only: POST multipart to `https://api.audd.io/` with `api_token`, `return`, `file`. Audile uses `return=lyrics,spotify,apple_music,deezer,napster,musicbrainz,isrc!`; for phase 1 use `apple_music,spotify,deezer`. Scheme: steps `[4s, 8s]`, then `[7s]`, fallback 10 s. **Skip the websocket path**: it adds a session class and reconnect logic for little gain. |
| `core/recognition/.../acrcloud/AcrCloudRecognitionService.kt` + `acrcloud/json/AcrCloudResponseJson.kt` + `AcrCloudResponseJsonMapper.kt` | POST multipart to `https://{host}/v1/identify` with `access_key`, `sample_bytes`, `sample`, `timestamp` (epoch seconds), `signature`, `data_type=audio`, `signature_version=1`. Signature = Base64(HMAC-SHA1(secret, "POST\n/v1/identify\n{access_key}\naudio\n1\n{timestamp}")). Same scheme as AudD. The server cuts samples over 12 s from the **start**. |
| `core/recognition/.../ConfigValidatorImpl.kt` | How Audile tests a pasted key. Copy the idea for the "Test key" button. |
| `core/metadata/.../tracklink/odesli/OdesliTrackLinksFetcher.kt` + `OdesliResponseJson.kt` + `OdesliResponseJsonMapper.kt` | GET `https://api.odesli.co/v1-alpha.1/links?url=<song url>&userCountry=<cc>&songIfSingle=true`, and which source link to query with (Apple Music, then Spotify, then YouTube Music, then the rest). Use the **API without a key**; skip Audile's HTML scraping fallback. Without a key Odesli allows only a few calls a minute (about 10, check their current docs), which is plenty for one call per match. |
| `core/domain/.../recognition/model/RemoteRecognitionResult.kt` | The result shape: `Success(track)`, `NoMatches`, `NoSoundDetected`, `Error.BadConnection`, `Error.BadRecording`, `Error.AuthError`, `Error.ApiUsageLimited`, `Error.HttpError(code, message)`, `Error.UnhandledError`. Copy the idea so errors stop being matched by message text. |

Things to skip: `ShazamSignatureGeneratorSongRec.kt` (needs the native `songrecfp` library built with the NDK), the Mp4 or AAC encoder, the queue, workers, auto recognition and the device-audio sound source. All of those are phase 2.

### 8.4 Design

#### Recording: one capture, many samples
- Replace `AudioRecorder.record()` with a capture that records continuously into a growing PCM buffer and emits **slices** following the active provider's `RecordingScheme`:
  - Step k starts at offset O_k, the sum of the last (longest) duration of every earlier step.
  - For each duration d in step k, emit the slice `[O_k, O_k + d]` as soon as the buffer reaches `O_k + d`.
  - Shazam therefore gets 0 to 3 s, 0 to 6 s, then 6 to 9 s, 6 to 12 s and 6 to 15 s. Recording stops as soon as there's a match or the last slice is out (15 s at most).
- Keep MIC, 44.1 kHz, mono, PCM16. Fifteen seconds is about 1.3 MB in memory, which is fine.
- Make it a cold `Flow<PcmSlice>` (or a `callbackFlow`) driven by `AudioRecord.read`. Cancelling the collector stops and releases the recorder (`awaitClose` or `finally`). Don't use timers or polling. The read loop is the clock.
- Keep `fallback` (a 0 to 10 s slice) in the model, because the backup provider uses it (below).
- Turn `AudioRecorder` into an injectable class (`@Inject constructor`) instead of an `object` if that helps tests. Don't add a `getInstance()`.

#### Providers
```kotlin
// data/recognition/provider/RecognitionProvider.kt (new)
enum class RecognitionProviderId { SHAZAM, AUDD, ACRCLOUD }

interface RecognitionProvider {
    val id: RecognitionProviderId
    val scheme: RecordingScheme
    suspend fun recognize(sample: PcmSlice): RemoteResult   // one request, no retries
}

sealed interface RemoteResult {
    data class Success(val result: RecognitionResult) : RemoteResult
    data object NoMatch : RemoteResult
    sealed interface Error : RemoteResult {
        data object BadConnection : Error
        data class Http(val code: Int) : Error
        data object BadKey : Error          // AudD bad token, ACRCloud bad key or signature
        data object LimitReached : Error    // 429, AudD or ACRCloud quota
        data class Other(val cause: Throwable?) : Error
    }
}
```
- `ShazamProvider` wraps the existing `ShazamClient` plus resample and signature. Change `ShazamClient` to return a typed result instead of failing with "No match" text, keeping its HTTP code as is.
- `AuddProvider` and `AcrCloudProvider` use the same Ktor and `OkHttpClient` setup `ShazamClient` already uses. Don't add a new HTTP library. Use `kotlinx.serialization` with `@Serializable` models, like `ShazamModels.kt` does (Ktor's kotlinx-json plugin is already in the catalog).
- **Audio format for AudD and ACRCloud:** send WAV (RIFF header plus PCM16 mono 44.1 kHz). Ten seconds is about 0.9 MB, which is acceptable. Check `libs.versions.toml` and Media3 for an existing WAV writer first (AGENTS.md rule). If there's none, a 44-byte RIFF header is fine; say so in the commit message. AAC encoding (MediaCodec) can come later if uploads feel slow.

#### Orchestration (`MusicRecognitionRepository`)
1. Read settings: primary provider (default Shazam) and backup provider (default none, or the first one with a key).
2. Run `recognizeUntilFirstMatch(primary, capture(primary.scheme))` with Audile's retry rules.
3. If the primary returns NoMatch, a backup is set, and the backup is a different provider, send the backup **one** request with the 0 to 10 s slice. Keep that slice from the same capture rather than recording again. If the capture ended before 10 s, use what's there as long as it's at least 4 s.
4. Also fall through to the backup when the primary ends with `LimitReached` or `BadKey`, but still tell the user about the primary's problem (see the errors below).
5. On Success: map to `RecognitionResult`, publish `RecognitionStatus.Success`, then enrich with Odesli (below).
6. Status updates: `Listening` while capturing, and `Processing` only after capture ends with no result yet. Optionally add `val provider: RecognitionProviderId` to `Success` so the UI can say which service found it. `RecognitionStatus` isn't stored, so that's fine.

#### Mapping into `RecognitionResult` (no schema change)

| Field | Shazam | AudD | ACRCloud |
|---|---|---|---|
| `trackId` | as today (Shazam key) | `"audd:" + (isrc ?: song_link ?: "$artist - $title")` | `"acr:" + acrid` |
| `shazamUrl` | as today | null | null |
| `spotifyUrl` | as today | `spotify.external_urls.spotify` | `https://open.spotify.com/track/` + `external_metadata.spotify.track.id` |
| `appleMusicUrl` | as today | `apple_music.url` | null (Odesli may fill it) |
| `isrc` | as today | `spotify.external_ids.isrc` or the top-level isrc | `external_ids.isrc` |
| `youtubeVideoId` | as today | null (Odesli) | `external_metadata.youtube.vid` if present, else Odesli |
| cover art | as today | `spotify.album.images[0]` or `apple_music.artwork` (fill `{w}x{h}` with real numbers) | null (Odesli `thumbnailUrl`) |

Use Audile's mappers as the source of truth for field names, and verify against the AudD and ACRCloud docs.

#### Odesli enrichment
- After any Success, if there's a `spotifyUrl` or `appleMusicUrl` (or a YouTube id), call Odesli once with a short timeout (about 4 s). It's a live UI extra, so don't block showing the result on it.
- From `linksByPlatform`, take `spotify`, `appleMusic`, `youtubeMusic`, `youtube`, `deezer`, `tidal`, `soundcloud`, `amazonMusic`, plus `pageUrl` (song.link).
- If `youtubeVideoId` is null and Odesli has a `youtubeMusic` or `youtube` URL, parse its `v=` id and set it, so **Play in Flow** works for AudD and ACRCloud matches too.
- Keep the link list in the ViewModel's UI state (not in Room). To persist the filled-in `youtubeVideoId`, have `RecognitionHistoryRepository.save` return the row id, and after enrichment call `insert(entity.copy(id = id, youtubeVideoId = …))`. REPLACE keeps it one row. Read `getById` first so a quick Like isn't overwritten. Same table, so no schema change.
- On failure, show no links and log nothing personal.

#### Settings and key storage
- New DataStore `fork_recognition` through `safePreferencesDataStore(name = "fork_recognition", scope = StoreScope.DEVICE)`. Copy `data/update/fork/ForkUpdates.kt`, without the migration.
  - Keys: `primary_provider` (string), `backup_provider` (string), `audd_token`, `acr_host`, `acr_access_key`, `acr_access_secret`, `odesli_links` (bool, default true).
  - Add a row to `store_inventory.tsv` (DEVICE, "Fork only: song recognition choices and the user's AudD and ACRCloud keys; never backed up or synced.").
  - Add `fork_recognition` to `installOnly` in `BackupRulesTest`.
  - **Don't** add it to `SettingsMapper` (no sync).
- UI: a "Song recognition" group on Settings > Integrations, next to SponsorBlock, DeArrow and Discord. Use a new fork index object (for example `ForkRecognitionIndex` with `SettingEntry` keys like `integrations.recognition.primary`) that's appended to `SettingsIndex.kt`'s list, plus a new `integrations/RecognitionSection.kt`. Copy how `DiscordSection.kt` and the Playback fork rows (`PlaybackForkRows.kt`, `entryRow`) do it. Rows:
  1. **Main service:** Shazam / AudD / ACRCloud. A service without a key is shown but disabled, with "Add a key below".
  2. **If nothing's found, also try:** None / AudD / ACRCloud.
  3. **AudD API token:** masked text field, with paste and "Test key".
  4. **ACRCloud:** host (for example `identify-eu-west-1.acrcloud.com`), access key and access secret (masked), with "Test key".
  5. **Links to other services (Odesli):** switch, on by default. Its summary says the matched song's link is sent to song.link.
  - One line saying keys stay on this phone and aren't backed up or synced.
- Add a small settings icon to `RecognitionScreen`'s top bar that opens this group.
- Use existing shared rows (`FlowNavRow`, `FlowSwitchRow`, the text field patterns already in Settings). Every string goes in `values/strings.xml`.

#### Errors the user sees (new strings)
- No match from every source: "No match found. Try again closer to the speaker." If no backup is set, add "You can add AudD or ACRCloud in Settings for a second try."
- Bad key: "Your <service> key didn't work. Check it in Settings > Integrations."
- Limit reached: "<service> says you've hit your limit." When a backup was used, show the match and mention it quietly.
- Offline or bad connection: keep the existing "needs an internet connection" wording.

#### Result screen
- Keep Play (now usually present) and Search.
- Add a row of "Open in" chips from Odesli (Spotify, Apple Music, YouTube Music, Deezer, Tidal, SoundCloud, song.link). Use M3 `AssistChip` or `SuggestionChip`, no brand colors, and open with an `ACTION_VIEW` intent.
- Small "Found with AudD" or "Found with ACRCloud" supporting text when it wasn't Shazam.

### 8.5 Files

New (all fork-only):
- `data/recognition/provider/RecognitionProvider.kt` (interface, ids, `RemoteResult`)
- `data/recognition/provider/RecordingScheme.kt` (ported, with Audile header)
- `data/recognition/provider/UntilFirstMatch.kt` (ported loop and retry, with Audile header)
- `data/recognition/provider/ShazamProvider.kt`
- `data/recognition/audd/AuddProvider.kt`, `AuddModels.kt`
- `data/recognition/acrcloud/AcrCloudProvider.kt`, `AcrCloudModels.kt`, `AcrSignature.kt`
- `data/recognition/odesli/OdesliClient.kt`, `OdesliModels.kt`
- `data/recognition/audio/PcmCapture.kt` (sliced capture), `Wav.kt` (only if no library has one)
- `data/recognition/RecognitionSettings.kt` (the `fork_recognition` store)
- `ui/screens/settings/integrations/RecognitionSection.kt`, `ui/screens/settings/index/ForkRecognitionIndex.kt`
- a Hilt module to bind the providers, if needed

Touched upstream files (keep each change small):
- `MusicRecognitionRepository.kt` (orchestration), `AudioRecorder.kt` (replaced or delegated), `ShazamClient.kt` (typed result)
- `RecognitionModels.kt` (optional `provider` on `Success`)
- `RecognitionHistoryRepository.kt` (`save` returns the id)
- `RecognitionViewModel.kt`, `RecognitionScreen.kt` (links, provider label, settings icon)
- `SettingsIndex.kt` (one line), the Integrations page composer (one line)
- `res/values/strings.xml`, `store_inventory.tsv`, `BackupRulesTest.kt`
- `.github/README.md` (where to find it, and the Audile credit)

### 8.6 Tests (unit, JVM)
- `RecordingScheme`: the slice offsets for Shazam's and AudD's schemes; validation rejects bad schemes.
- Until-first-match: stops at the first Success; keeps going on NoMatch; retries BadConnection or 5xx at most 2 times; doesn't retry 4xx; gives up after the last sample plus timeout (use `runTest` virtual time).
- ACRCloud signature: a known input gives the known Base64 output (compute the expected value once with `javax.crypto` in the test).
- AudD, ACRCloud and Odesli JSON mapping: success, no match, bad key, limit. Use small hand-written JSON shaped like the docs, never real responses with personal data.
- Odesli YouTube id parsing: `music.youtube.com/watch?v=…`, `youtube.com/watch?v=…&list=…`, `youtu.be/…`.
- Orchestration with fake providers: primary match; primary NoMatch then backup match; primary BadKey then backup; backup not called when it's the same as the primary or unset.
- `StoreScopeGuardTest` and `BackupRulesTest` still pass with the new store.
- `./gradlew ktlintCheck` clean.

### 8.7 Done when
- [ ] With no keys set, recognition works like today but usually answers in 3 to 6 s instead of a fixed 12 s.
- [ ] With an AudD token as backup, a song Shazam misses can come back from AudD, labeled as found with AudD, and Play works through the Odesli YouTube id.
- [ ] Same with ACRCloud.
- [ ] A bad key shows the bad-key message, and "Test key" catches it.
- [ ] "Open in" chips appear for a match, and switching Odesli off hides them and makes no Odesli call.
- [ ] Keys aren't in a backup file or in sync (check a Settings backup export).
- [ ] No Room change, no version bump, build installs over build 7, CI green.
- [ ] README updated with where it lives and the Audile credit.

### 8.8 Gotchas
- Shazam rate-limits (429). Don't retry 429 in a tight loop; treat it as `LimitReached`.
- ACRCloud cuts samples over 12 s from the start, and Shazam's limit is also 12 s. Keep every slice at or under 12 s.
- Apple Music artwork URLs carry `{w}x{h}` placeholders. Replace them before loading.
- Don't log keys, tokens, signatures or full request URLs that contain them.
- `RecognitionHistoryEntity.trackId` is indexed but not unique, so prefixed ids are safe.
- Mic permission handling stays as it is today.
- The owner makes the AudD and ACRCloud accounts. Don't sign up for anything, and don't put trial keys in tests.

### 8.9 Phase 2 (not now, only if asked)
Recognizing audio playing on the phone (MediaProjection `AudioPlaybackCaptureConfiguration`, which Audile's `DefaultSoundSource.kt` shows), a quick settings tile, an offline queue that keeps the fallback recording and retries later, auto or continuous recognition, AudD lyrics, AAC uploads, and the native SongRec fingerprint.

---

## 9. How to pick back up, step by step

1. Pull `bandit`, read this file and `AGENTS.md`, and run `graphify query` if the graph exists.
2. Check CI status: `gh run list -R Xenoslyce/flow -L 5`. If the owner already started the first public build and it's red, fix that first (section 7).
3. Branch: `git checkout -b feat/recognition-sources bandit`.
4. Build phase 1 in this commit order (one change each):
   1. `refactor(recognition): return typed results from the Shazam client`
   2. `feat(recognition): record growing samples and stop at the first match` (scheme, capture, until-first-match, Shazam provider)
   3. `feat(recognition): retry recognition on bad connections`
   4. `feat(recognition): add AudD as a recognition source`
   5. `feat(recognition): add ACRCloud as a recognition source`
   6. `feat(settings): choose recognition sources and keys in Integrations`
   7. `feat(recognition): show links to other services from Odesli`
   8. `docs(fork): say where song recognition settings live`
5. After each commit: `./gradlew ktlintCheck :app:compileGithubDebugKotlin`, and the relevant unit tests.
6. Push the branch, then run CI on it as an artifact build: `gh workflow run fork-sync.yml -R Xenoslyce/flow -f branch=feat/recognition-sources`.
7. When it's green, fast-forward `bandit` (`git push origin feat/recognition-sources:bandit`, plain push) and tell the owner it's ready to build.
8. Give the owner device test steps for section 8.7.

---

## 10. Decisions so far (so they don't get re-asked)

- The override is stored as JSON in DataStore, not Room, to avoid a schema change.
- Builds went manual-only after a confusing run of daily builds. Windows and macOS are banned.
- Import was narrowed to Last.fm (CSV, JSON, loved) and YouTube Music through Takeout; the other importers are parked.
- The repo goes public with a personal-fork notice on the README and a disclaimer in release notes. The Last.fm API key from secrets ships inside the public APK, like any app's.
- Hi-res and ReplayGain stay in Audio Effects and are also mirrored in Settings > Playback > Music.
- Song recognition: improve Flow's own flow with Audile's ideas, don't import the whole app. Keys belong to the user.
