# Flow Ultra

> [!WARNING]
> **Flow Ultra is a personal, unofficial fork of [Flow](https://github.com/Flow-Tube/Flow), made for one person's own use.** It isn't affiliated with, endorsed by or supported by the Flow team.
>
> - Builds from here are unofficial. Please don't report problems with them to the Flow project.
> - There's no support: issues and pull requests here aren't watched.
> - Things change when the maintainer needs them to, and can break without warning.
> - If you want Flow, get it from the [official repository](https://github.com/Flow-Tube/Flow).

## What it is

Flow is an Android app for YouTube and YouTube Music, written in Kotlin with Jetpack Compose and
Media3. Flow Ultra is Flow's code plus:

- features Flow doesn't have, mostly for music: SoundCloud, Bandcamp and your own files alongside
  YouTube Music, a radio that mixes them, scrobbling and listening history tools, encrypted backups;
- speed work that is measured before and after, with the floor proven where a target can't be met;
- its own name, build, update channel and CI.

It merges upstream Flow regularly and stays close to it on purpose, so Flow's own features and fixes
keep coming in.

## How it differs from upstream

| | Flow | Flow Ultra |
| --- | --- | --- |
| App id | `io.github.aedev.flow` | `io.github.aedev.flow.nightly.pr`, so it installs beside Flow, not over it |
| Signed by | the Flow team | this fork's own key |
| Updates from | Flow's releases | the `nightly` release of this repository |
| Look | Material 3 Expressive | Flow Next by default, a quieter look you can switch off |
| Code | upstream | upstream plus the changes listed in the [divergence log](../docs/ultra/divergence-log.md) |

Every change Flow Ultra makes to Flow's own files is in the divergence log: what changed and why,
what it measured, which files it touches, and how to keep or drop it at the next upstream merge.

## Features, and where to find them

Everything Flow has, plus the following. Settings also has a search box that finds each switch
named here.

### Music from more places

- **SoundCloud and Bandcamp:** the Music tab's search looks across YouTube Music, SoundCloud,
  Bandcamp and your files at once. Music home has SoundCloud's charts and Bandcamp's best sellers,
  and artist and album pages merge in matches from all of them.
- **One identity per song:** the same song from YouTube, SoundCloud, Bandcamp or a file on the phone
  counts as one song, so play counts, scrobbles and recognized songs don't split into duplicates.
- **Song details:** a song's menu > Details shows where it came from (file, download, site) and its
  links.

### Radio

- **One radio for every source:** a song's, album's or playlist's menu > Start radio. It blends
  YouTube Music's own radio, YouTube videos, your files, SoundCloud, Bandcamp and Flow's taste
  engine, and each radio song's row in the queue says why it's playing.
- **Radio mix:** Settings > Playback > Radio mix sets how much each source gets.
- **Not this:** a radio song's menu in the queue > Not this, and the radio won't pick it again for
  a while.
- How it works, and where each idea came from: [docs/radio.md](../docs/radio.md).

### Your own files

- **Open audio files from other apps:** open a song in a file manager and pick Flow Ultra; the rest
  of its folder queues after it, in disc and track order.
- **Cover art:** a song's menu > Find cover art. Covers come from MusicBrainz and the Cover Art
  Archive and are kept in the app; your files aren't changed.
- **Tags from WAV files** are read like any other format's.

### Sound

- **Raise quiet songs, ReplayGain and hi-res output:** Settings > Playback > Music, or the music
  player's menu > Audio Effects. Files with no ReplayGain tags are levelled by Flow Ultra's own
  loudness meter.
- **An equalizer preset per output** (speaker, wired, Bluetooth and so on): Settings > Playback >
  Equalizer > Presets > Per output.
- **AutoEQ and EqualizerAPO import:** Settings > Playback > Equalizer > Presets > Import a file.
- **A-B loop:** the A-B button in the music player repeats part of a song, seamlessly.

### Queue and history

- **Saved queues and DJ order:** the queue sheet's header saves and loads named queues and can
  reorder the queue by your taste.
- **Replay:** the Replay button on the Music tab's top bar shows top tracks, artists and genres,
  listening time and an activity heatmap for a period you pick.
- **Picks up where you left off** after closing the app or watching a video.

### Scrobbling

- **Scrobble videos as music:** a video's menu, or the video player's settings > Scrobble as music,
  for one video or its whole channel. Settings > Scrobbling lists them.
- **Last.fm history import:** Settings > Scrobbling > Last.fm > Import Last.fm history. Your
  scrobble and loved-track exports teach the music recommendations.
- **YouTube Music history:** Settings > Backup & restore > YouTube and Google Takeout > Import from
  Google Takeout also feeds plays and likes into the music recommendations.
- **Learn from song titles:** an opt-in switch in Settings > Playback, off by default.

### Song recognition

- **Recognize music:** the Music tab, or the Recognize song quick settings tile. It sends short,
  growing samples and stops at the first match, retries bad connections, can listen to audio
  playing on the phone, and shows Open in links from song.link.

### Podcasts

- **Podcasts:** the Podcasts button on the Music tab's top bar. Follow RSS feeds and YouTube
  podcast playlists and channels; every episode resumes where you stopped, and episodes stay out of
  your music taste, scrobbles and radio.

### Downloads

- **Downloads that wait out YouTube's limits:** a big batch (a library sync, hundreds of songs) is
  paced, and when YouTube says it is limiting the network the whole queue pauses and resumes on its
  own instead of failing download by download.

### Backups

- **Encrypted full backup:** Settings > Backup & restore > Encrypted full backup. Everything a full
  backup holds plus your scrobbling sign-ins, locked with a passphrase (Argon2id and AES-GCM) and
  restorable on another phone. Details: [docs/ultra/encrypted-backups.md](../docs/ultra/encrypted-backups.md).
- **Encrypted automatic backups:** the Encrypt backups switch on the Backup page's Auto backup tab.
- **Import a playlist from CSV:** Settings > Backup & restore.

### Video

- **Stats for nerds** adds a Tap to picture line (how long the video took to show, in three legs)
  and an Autoplay picture line.
- **Autoplay** no longer leaves a frozen thumbnail over a playing video for good (see Known limits).

### Look

- **Flow Next:** a quieter look with calmer type, smaller controls and colours from the theme. It
  is on out of the box; Settings > Appearance > Flow Next switches it off, and the app keeps that
  choice.

### Updates

- **Updates from this repository:** Settings > Check for Updates.

## Screenshots

Screenshots come with the new icon.

## Benchmarks

Every number here was measured, before and after, the same way and in the same place. The method,
every run and its raw numbers are in [docs/ultra/benchmarks.md](../docs/ultra/benchmarks.md).

**Method.** One command runs every benchmark: `scripts/ultra/bench.sh` (JVM microbenchmarks, the
APK's size, and on a phone or emulator the `:benchmark` macrobenchmarks). The "before" is the
`ultra-baseline` branch: upstream's code with only the benchmarks added. Before and after always run
on the same machine in the same run (CI against CI, phone against phone).

**Engine and library work** (JVM, fork CI run 137, baseline and Flow Ultra on one runner):

| Measure | Before | After | Faster |
| --- | --- | --- | --- |
| Recommendation rank, median | 24.3 ms | 16.2 ms | 1.50x |
| Build a 10,000 song library | 181 ms | 91 ms | 1.99x |
| Slowest search in that library | 54.7 ms | 16.1 ms | 3.39x |
| Radio from your files around a song | 103 ms | 13.8 ms | 7.47x |
| Radio, mix five sources into a batch | 9,153 µs | 1,173 µs | 7.81x |

**Floors.** The goal is 50x. For the library steps, the least any correct version could cost was
measured on the same runner (run 172), and none of them can reach 50x from the baseline:

| Step | Before | After | Floor | Most possible |
| --- | --- | --- | --- | --- |
| Build library | 142.6 ms | 40.4 ms | 7.1 ms | 20x |
| Fold for search | 26.2 ms | 20.9 ms | 5.9 ms | 4.4x |
| One search | 4.0 ms | 2.5 ms | 0.6 ms | 6.7x |
| Radio from your files | 59.0 ms | 8.0 ms | 1.4 ms | 42x |

**Tap to picture** on a phone (four videos, Stats for nerds): 0.31 to 0.70 s, of which YouTube's
lookup was 80 to 140 ms. So 50x (6 to 14 ms) is impossible for any app that looks the video up
after the tap.

**Startup and size.** Warm start reached first display 1.33x sooner after the stored theme was read
from application start (run 139). Cold start was about 6% slower than the baseline after the fork's
features landed (run 137), and has no gain claimed. The universal APK is about 20 MB, the same as
the baseline.

## Install

1. Download the newest `flow-nightly-<number>.apk` from this repository's
   [`nightly` release](https://github.com/Xenoslyce/flow/releases/tag/nightly).
2. Install it. It installs beside official Flow, not over it, and later builds install over it with
   your data kept.
3. Settings > Check for Updates finds the next build.

Android 8.0 (API 26) or newer.

## Build

You need JDK 21 and the Android SDK.

```bash
./gradlew :app:assembleGithubDebug                    # a debug build (installs beside the nightly)
./gradlew spotlessCheck :app:testGithubDebugUnitTest  # formatting and unit tests
./gradlew :app:assembleGithubNightly -Pflow.prBuild=true  # the build the nightly release ships
scripts/ultra/bench.sh                                # the benchmarks
```

The nightly build is signed with the fork's nightly key when `NIGHTLY_STORE_PASSWORD`,
`NIGHTLY_KEY_ALIAS` and `NIGHTLY_KEY_PASSWORD` are set and `nightly.keystore` is present, and with
a debug key otherwise. A debug-signed build can't update a nightly one.

Fork CI (`.github/workflows/fork-sync.yml`) runs the same steps on Linux, started by hand. It runs
no Windows or macOS jobs, and `fork-guard.yml` switches off any other workflow that shows up.

## How upstream is synced

- `.github/fork/merge-upstream.sh` merges upstream `main` and leaves upstream's own workflows out.
  Fork CI can also merge upstream inside the runner before building, without pushing anything.
- Every upstream merge is followed by a benchmark run, so a regression shows up as a number.
- Each change to an upstream file has a [divergence log](../docs/ultra/divergence-log.md) entry
  that says how to re-apply or drop it.
- Measurable wins are drafted as small pull requests for upstream, with before and after numbers.
  None has been sent yet.

## Known limits

- **Unofficial and unsupported.** See the warning at the top.
- **Upstream is behind.** The next upstream merge waits for upstream's next full release. Both sides
  made a database version 35 that differ, so that merge needs a version 36 that holds both.
- **Cold start** is about 6% slower than upstream's code after the fork's features, and is the next
  speed target. Scrolling and navigation frame times, and battery, haven't been measured yet.
- **Autoplay** can still show a frozen picture for up to 3 seconds on some videos before it recovers.
  The cause is being tracked with the Autoplay picture line.
- **Download pacing** uses yt-dlp's published figure for signed-out clients (about 300 videos an
  hour), not a limit measured on this app.
- **English only** for the fork's own text; Flow's translations cover Flow's text.
- **Android only.**

## Credits

Flow Ultra is built on [Flow](https://github.com/Flow-Tube/Flow) by the Flow team, and on everything
Flow builds on: see [Flow's acknowledgments](../README.md#-acknowledgments) and the app's About >
Open source notices. Flow Ultra adds no libraries of its own.

What Flow Ultra's own code learned from, read but never run:

- [Audile](https://github.com/AudileTeam/Audile) (GPL-3.0-or-later): song recognition's growing
  samples and stop-at-the-first-match loop.
- [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) (GPL-3.0): how SoundCloud's
  and Bandcamp's own APIs are asked and read.
- [Camper](https://github.com/knoopx/camper) (MIT), [bandcamp-player](https://github.com/eremef/bandcamp-player)
  (MIT) and [bcp](https://github.com/erasmas/bcp) (CC0): how Bandcamp's release details and
  streams are fetched.
- [cobalt](https://github.com/imputnet/cobalt): finding SoundCloud's client id from its own pages.
- [yt-dlp](https://github.com/yt-dlp/yt-dlp)'s wiki: YouTube's documented rate limits.

Services the fork's features talk to: SoundCloud, Bandcamp, MusicBrainz and the Cover Art Archive,
song.link, Last.fm, Libre.fm and ListenBrainz.

## License

GPL-3.0, the same as Flow. See [License](../License).
