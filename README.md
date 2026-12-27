# Flow Ultra

**A personal fork of [Flow](https://github.com/Flow-Tube/Flow)**, the privacy-first YouTube and YouTube Music client for Android by A-EDev and the Flow community. Ultra is built by and for one person. It isn't made, reviewed or supported by Flow's developers, so please don't report Ultra's problems to them.

Everything upstream Flow does is still here. Ultra's own work is mostly on the music side: it learns from your whole listening history, builds its own radio with a reason for every song, and runs two small models on your phone that listen to songs and read their lyrics. Nothing it learns leaves your phone.

## Get it

- **[Ultra nightly](https://github.com/Xenoslyce/flow/releases/tag/nightly)**: the only build. Each one installs over the last.
- It's signed with this fork's own key, so it can't update a copy of upstream Flow, and upstream's signing certificate further down doesn't apply to it.
- Android 8.0 or newer.

## What Ultra adds

### Music that learns from you
- Your whole Last.fm history comes in, matched to the same song across YouTube, SoundCloud, Bandcamp and your own files
- Radio that starts from YouTube Music's own and adds your files and history only where they fit the song, using which songs keep company across your whole listening history, with Flow's own stations (This artist, Like this, Related, Wider, Explore) in the radio menu, no more than two songs per artist in any ten
- A reason on every radio song in Up next: your top song of a past month, this month last year, a favourite that's been resting, the same decade, and more
- A next-song model trained on your phone, switched on only when it beats "what you usually play next"
- Like and dislike on the player; replays and queue adds count as a strong yes, skips under 5 seconds count for nothing
- A Blend dial for familiar versus new, and a learned appetite for new artists
- SoundCloud fan edits, 8D and bass-boosted copies kept out of radio; sped-up and slowed versions kept, one version of a song per radio
- A scoreboard of how often you skip each radio source next to YouTube Music's own radio, and a log of each radio's decisions on your phone

### On-device models
- Mood from sound (YAMNet): listens to 12 seconds of each song and keeps songs that sound alike together in stations
- Lyrics meaning (potion-base-8M): music search finds your songs whose lyrics are about what you typed
- Both download once, run offline, and catch up your whole history in the background
- A song's menu › Details › "What Flow knows" shows your plays, its mood and sounds, and your closest songs by sound and by lyrics

### Radio DJ
- Talks between songs in an on-device voice and says why the next song plays, using only what the ranking used or your history shows
- One switch in Up next

### Look
- Flow Next is the default look
- Graphite: matte charcoal hardware with one orange key, raised keycaps that sink when pressed, switch keys, a waveform seek bar, Space Grotesk, Inter and IBM Plex Mono

### Also
- Movie and TV search with details, and official channel episodes
- Encrypted full backups with a passphrase
- Song credits from MusicBrainz

## How it works

**[How Flow Ultra picks music](docs/ultra/how-it-works.md)** explains the music side section by section, with the numbers from the code. Upstream's [How it works](https://flow-tube.org/how-it-works) page still describes the video side, which Ultra hasn't changed.

## Working on Ultra

- [AGENTS.md](AGENTS.md) and [docs/flow-ultra.md](docs/flow-ultra.md): the rules and the brief
- [docs/ultra/divergence-log.md](docs/ultra/divergence-log.md): every change to upstream's files, why, and how to re-apply or drop it
- [docs/ultra/milestone-2.md](docs/ultra/milestone-2.md): the current milestone

---

# Upstream Flow

What follows is upstream Flow's own README, kept so its features, credits and license stay with the code. Its download links and certificate are for upstream's builds, not Ultra's.

<div align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://assets.flow-tube.org/v1/banners/flow-android-dark.svg">
    <img alt="Flow. Privacy-first YouTube and YouTube Music for Android, with recommendations that stay on your phone." src="https://assets.flow-tube.org/v1/banners/flow-android-light.svg" width="100%">
  </picture>
</div>


## Why Flow?

Most open-source YouTube clients give you playback but no way to discover new content. You either use the official app and get tracked, or you use an alternative and lose recommendations entirely.

Flow gives you both. The recommendation engine learns what you like by analyzing your watch behavior locally. It never leaves your devices. You can inspect everything it knows about you, adjust it, or wipe it at any time.

---

## Features

### Video
- High-quality playback via ExoPlayer (Media3) with resolution switching (1080p, 720p, 480p, 360p)
- SponsorBlock — automatically skips sponsors, intros, outros, and filler
- DeArrow — replaces clickbait thumbnails and titles with community-sourced alternatives
- Return Youtube Dislike (RYD)
- Background playback — listen to audio with the screen off
- Picture-in-Picture — keep watching while using other apps
- Casting to smart TVs and streaming devices
- Playback speed control (0.25x to 2x)
- Video chapters with seek jumping
- Gesture controls for brightness, volume, and seeking
- Subtitles with customizable font size, color, and background
- Downloads with VP9, AV1, and standard format support
- Resume playback from where you left off

### Music
- Dedicated music player with album art and audio visualizations
- Queue management with add, remove, and reorder
- Shuffle and repeat (single/all)
- Persistent mini player across the app
- Synchronized lyrics display
- Fetches tracks from YouTube Music
- Playback speed control for music playback

### Recommendations (FlowNeuro Engine)
- Runs 100% on-device — no server, no telemetry, no account needed
- Learns from what you watch, skip, like, dislike, search for, and how long you watch
- Distinguishes weekday and weekend patterns, morning and night preferences
- Detects when you're getting bored of a topic and mixes in new content
- Prevents your feed from collapsing into the same 2-3 topics
- Surfaces related videos from your recent watches to create natural topic transitions
- Uses engagement signals (like-to-view ratios) to filter out low-quality content
- Full transparency dashboard — see what the algorithm knows and why it recommended something
- Export/import your entire recommendation profile as a file

### Library
- Local watch history
- Favorites and custom playlists
- Shorts feed with bookmarking
- Continue watching shelf
- Subscription management with cached feeds

### Privacy
- No Google account required
- No ads, analytics, or tracking
- All data stored locally on your device
- Import subscriptions and history from NewPipe
- Export or delete everything at any time

### Appearance
- 11 themes: Light, Dark, OLED Black, Ocean Blue, Forest Green, Sunset Orange, Purple Nebula, Midnight Black, Rose Gold, Arctic Ice, Crimson Red
- Built entirely with Jetpack Compose and Material 3

---

## Screenshots

<div align="center">
  <table>
    <tr>
      <td align="center"><b>Home Feed</b><br><img src="Assets/Home.jpeg" width="240"></td>
      <td align="center"><b>Video Player</b><br><img src="Assets/VideoPlayer.jpeg" width="240"></td>
      <td align="center"><b>Shorts</b><br><img src="Assets/Shorts.jpeg" width="240"></td>
    </tr>
  </table>
  <details>
    <summary><b>More screenshots</b></summary>
    <table>
      <tr>
        <td align="center"><b>Subscriptions</b><br><img src="Assets/Subscriptions.jpeg" width="240"></td>
        <td align="center"><b>Channel View</b><br><img src="Assets/Channel.jpeg" width="240"></td>
        <td align="center"><b>Playlist</b><br><img src="Assets/Playlist.jpeg" width="240"></td>
      </tr>
      <tr>
        <td align="center"><b>Music Hub</b><br><img src="Assets/Music.jpeg" width="240"></td>
        <td align="center"><b>Music Player</b><br><img src="Assets/MusicPlayer.jpeg" width="240"></td>
        <td align="center"><b>Lyrics</b><br><img src="Assets/Lyrics.jpeg" width="240"></td>
      </tr>
      <tr>
        <td align="center"><b>Artist Page</b><br><img src="Assets/Artist.jpeg" width="240"></td>
        <td align="center"><b>Album</b><br><img src="Assets/Album.jpeg" width="240"></td>
        <td align="center"><b>Your Library</b><br><img src="Assets/Library.jpeg" width="240"></td>
      </tr>
      <tr>
        <td align="center"><b>Your Taste</b><br><img src="Assets/YourTaste.jpeg" width="240"></td>
        <td align="center"></td>
        <td align="center"></td>
      </tr>
    </table>
  </details>
</div>

---
## Download

### Stable Release

<div align="center">
  <a href="https://github.com/Flow-Tube/Flow/releases/latest"><picture><source media="(prefers-color-scheme: dark)" srcset="https://assets.flow-tube.org/v1/badges/pill/get-github-dark.svg"><img alt="Get it on GitHub" src="https://assets.flow-tube.org/v1/badges/pill/get-github-light.svg" height="60"></picture></a>
  <a href="https://apt.izzysoft.de/packages/io.github.aedev.flow"><picture><source media="(prefers-color-scheme: dark)" srcset="https://assets.flow-tube.org/v1/badges/pill/get-izzyondroid-dark.svg"><img alt="Get it on IzzyOnDroid" src="https://assets.flow-tube.org/v1/badges/pill/get-izzyondroid-light.svg" height="60"></picture></a>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Flow-Tube/Flow/"><picture><source media="(prefers-color-scheme: dark)" srcset="https://assets.flow-tube.org/v1/badges/pill/get-obtainium-dark.svg"><img alt="Get it on Obtainium" src="https://assets.flow-tube.org/v1/badges/pill/get-obtainium-light.svg" height="60"></picture></a>
</div>

#### Which APK should I download?

Each release has six APKs: three device types, each in a GitHub build and a FOSS build.

| Your device | GitHub build | FOSS build |
| :--- | :--- | :--- |
| Most phones and tablets (64-bit, `arm64-v8a`) | `flow-arm64-v8a.apk` | `flow-foss-arm64-v8a.apk` |
| Older 32-bit phones (`armeabi-v7a`) | `flow-armeabi-v7a.apk` | `flow-foss-armeabi-v7a.apk` |
| Any device (universal, larger download) | `flow.apk` | `flow-foss.apk` |

- **Not sure?** `flow-arm64-v8a.apk` works on almost every phone. `flow.apk` works on all of them.
- **GitHub build:** updates itself from inside the app and supports Discord Rich Presence.
- **FOSS build:** the same app without the built-in updater and the Discord integration. This is the build on IzzyOnDroid; update it through IzzyOnDroid or Obtainium.
- `checksums.txt` in each release lists the SHA-256 of every APK.

### Nightly Build
> ⚠️ Nightly builds are unstable and may contain bugs. Use at your own risk.

Flow Nightly is built from every commit to `main`. It installs next to the stable app as a separate app called **Flow Nightly**, keeps its own data, and updates itself to each new nightly from inside the app.

<div align="center">
  <a href="https://github.com/Flow-Tube/Flow/releases/tag/nightly"><picture><source media="(prefers-color-scheme: dark)" srcset="https://assets.flow-tube.org/v1/badges/pill/get-nightly-dark.svg"><img alt="Try the Nightly build" src="https://assets.flow-tube.org/v1/badges/pill/get-nightly-light.svg" height="60"></picture></a>
</div>

### Requirements 
**Minimum Requirement:** Android 8.0+
<a id="cert"></a>
### Verifying Authenticity
To ensure the authenticity of the APK and verify it has not been tampered with, you can check the signing certificate fingerprint using tools like [AppVerifier](https://github.com/soupslurpr/AppVerifier).

**Release Certificate SHA-256 Fingerprint:**
`43:22:29:4E:D4:CA:A2:D4:29:41:40:09:58:18:08:0F:FE:8A:CC:1F:BE:3C:DC:76:10:7D:F4:5C:52:86:BE:40`

---

<a id="support--donations"></a>
## 💰 Support Development

Flow is a free and open-source project. As an independent developer without traditional banking access, keeping this project alive relies entirely on community support. 

**The easiest way to support Flow is [Open Collective](https://opencollective.com/flow-tube)**, where every contribution and expense is public. Patreon is also available for card, PayPal or Apple Pay, monthly or as a one-time tip.

<a href="https://opencollective.com/flow-tube"><picture><source media="(prefers-color-scheme: dark)" srcset="https://assets.flow-tube.org/v1/badges/pill/support-opencollective-dark.svg"><img alt="Support Flow on Open Collective" src="https://assets.flow-tube.org/v1/badges/pill/support-opencollective-light.svg" height="60"></picture></a>
<a href="https://patreon.com/A_EDev"><picture><source media="(prefers-color-scheme: dark)" srcset="https://assets.flow-tube.org/v1/badges/pill/support-patreon-tonal-dark.svg"><img alt="Support Flow on Patreon" src="https://assets.flow-tube.org/v1/badges/pill/support-patreon-tonal-light.svg" height="60"></picture></a>

<br>

**Prefer to send Crypto directly?**
If you already use crypto, you can send it directly to my wallets below:

| Coin | Network | Address |
| :--- | :--- | :--- |
| **USDT** | TRC20 (Tron) | `TRz7VDrTWwCLCfQmYBEJakqcZgbFNWfUMP` |
| **Bitcoin** | BTC | `bc1qgmkkxxvzvsymtpfazqfl93jw6k4jgy0xmrtnv8` |
| **Ethereum** | ERC-20 | `0xfbac6f464fec7fe458e318971a42ba45b305b70e` |
| **Solana** | SOL | `7b3SLgiVPb8qQUvERSPGRWoFoiGEDvkFuY98M1GEngug` |
| **Monero** | XMR | `8AgaxZnpEvT8VXJpczpL7BQejwSEw97saJmKYqq4zKErbe9bkYSwUhJ813msPPbdYhF11oz4N7tfEj4Zi6k27fKD83ca1if` |

*Your support helps me maintain the project and add amazing new features!*

---

## 🙏 Acknowledgments

Flow stands on the shoulders of giants. Special thanks to:

*   **[NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor):** Where Flow's data extraction began, and the source of the relative-date word lists Flow still ships.
*   **[NewPipe](https://github.com/TeamNewPipe/NewPipe):** For inspiration from their solid foundation for YouTube data handling.
*   **[PipePipe](https://codeberg.org/NullPointerException/PipePipe):** For their SABR and InnerTube playback implementation, which guided Flow's YouTube streaming pipeline.
*   **[PipePipe Developer Docs](https://priveetee.github.io/Docs-PipePipe/):** For their reference documentation on SABR, BotGuard/PoToken attestation, and InnerTube extraction internals.
*   **[MetroList](https://github.com/MetrolistGroup/Metrolist):** Inspiration for the Hybrid Music fetching approach, Lyrics handling and some icons design references.
*   **[LibreTube](https://github.com/LibreTube/LibreTube):** Inspiration for SponsorBlock and DeArrow handling and some icons design references.
*   **[ExoPlayer](https://github.com/google/ExoPlayer):** The gold standard for Android media playback.
*   **[Jetpack Compose](https://developer.android.com/jetpack/compose):** For enabling the beautiful, modern UI.
*   **[Material Design 3](https://m3.material.io/):** For the design system and guidelines.

---

<div align="center">

<a id="translate"></a>
## Translations
Help translate Flow into your language! 

<a href="https://hosted.weblate.org/engage/flow/"><picture><source media="(prefers-color-scheme: dark)" srcset="https://assets.flow-tube.org/v1/badges/pill/translate-dark.svg"><img alt="Help translate on Weblate" src="https://assets.flow-tube.org/v1/badges/pill/translate-light.svg" height="60"></picture></a>

[![Translation status](https://hosted.weblate.org/widget/flow/strings/horizontal-auto.svg)](https://hosted.weblate.org/engage/flow/)
</div>

---

## 📄 License & Copyright

**Flow** is Free Software: You can use, study, share, and improve it at your will.
It is distributed under the **GNU General Public License v3 (GPLv3)**.

**Copyright © 2025-2026 A-EDev**

> 🚨 **For Developers:**
> This license requires that any project using Flow's source code (including the `FlowNeuroEngine` algorithm) must also be **Open Source** under the GPLv3 license. You may not use this code in a proprietary or closed-source application.

---

## Star History

<a href="https://github.com/Flow-Tube/Flow/stargazers">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://assets.flow-tube.org/v1/stars/stars-flow-android-dark.svg">
    <img alt="Star history of Flow for Android" src="https://assets.flow-tube.org/v1/stars/stars-flow-android-light.svg" width="100%">
  </picture>
</a>

---

<div align="center">
  <a href="https://github.com/Flow-Tube"><picture><source media="(prefers-color-scheme: dark)" srcset="https://assets.flow-tube.org/v1/badges/pill/part-of-flow-dark.svg"><img alt="Part of the Flow ecosystem" src="https://assets.flow-tube.org/v1/badges/pill/part-of-flow-light.svg" height="60"></picture></a>
  <br><br>
  <sub>Made with ❤️ by A-EDev</sub>
</div>
