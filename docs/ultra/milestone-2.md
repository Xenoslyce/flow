# Flow Ultra · Milestone 2: algorithm and media

Set by the owner on 25 December 2026, word for word:

> Set the goal for Milestone 2 to be algorithm and Media improvement (the movie/TV/anime/live TV side).

> my lastfm import should do a LOT more than import the top 50 artists. that's real listening history

Milestone 1 is `ultra` at `607ed22f4` (build 288, [CI run 51743072815](https://github.com/Xenoslyce/flow/actions/runs/51743072815), installs over 287). Milestone 2 starts there. The board is flow-relay: GitHub milestone **Milestone 2: algorithm and media**, tracking ticket **#74**.

## Why this milestone exists

Milestone 1 closed with an audit of what actually plays (25 December, code at `607ed22f4`):

- **Radio is mostly YouTube's.** Start radio and autoplay on a YouTube song play YouTube Music's own radio for that song, re-sorted by Flow's taste (`MusicRadioSession.start`, `RadioShares` default 6 of 12 on the YouTube Music lane). Flow's own station engine (`StationEngine`) runs only for device files and off-YouTube songs (`radioRouteFor`), or when the listener opens the dial next to Start radio and picks a depth. The dial itself opens on YouTube's mix.
- **Home is mostly YouTube's.** Most music Home shelves are YouTube Music's own Home, trending, new releases and playlist searches, re-sorted by `MusicBrainEngine.rankTracks`. Re-sorting a list YouTube picked still sounds like YouTube.
- **The research didn't reach the ranker.** The 13 December research (flow-relay `docs/music-intelligence`, `docs/video-intelligence`, `docs/unification`) became correctness fixes, test harnesses and background-only modes. Its strongest real-data result (#45: MLHD+ shard, 400 listeners, 3.44 million next-song predictions, Recall@10 song-to-song transitions 0.221, co-occurrence 0.157, ACT-R activation alone 0.026, popularity 0.013) never fed back. `MusicBrainRanker.surfaceWeights` was last changed on 7 December.
- **Built but not switched on:** queue occurrence model (shadow only), Home coordinator (Diagnostics opt-in, off), sample graph (credits only, no ranking), evening planner and video project seam (no caller), history batch removal (constant off).
- **Last.fm account import is thin.** `TasteImport.importTopArtists` turns the account's top 20 artists into favourites. Real listening history only arrives from an export file (`LastFmHistoryReader`).

## What counts as done

1. **The owner can see or hear it in an installable build.** A test, harness, fixture, shadow comparison, diagnostic log, spec, or a switch that is off by default is not done. If an item needs a switch, it ships on unless the owner says otherwise in writing.
2. **Every item says how the owner can tell it worked within a day of normal use,** and its report repeats that line.
3. **Build features, not test campaigns.** The owner, 25 December: "I feel like the AI have been doing more testing than working and it's annoying." So each change gets one small new test that proves it, then ships. No test-only tickets, harnesses, fixture sets, replay or benchmark runs, device-check scripts or review-only passes unless the owner asks for one, or the item itself is about speed (B5). The existing suite and fork CI (`.github/workflows/fork-sync.yml`) still have to pass, with an APK that installs over the previous build (`upgrade_from_run`). The owner again: "we shouldn't compile gradle every two seconds" and "tests are good but not if it turns into bureaucracy". So no Gradle per edit: lint locally with ktlint, then one CI run per finished batch of changes (AGENTS.md's batched Gradle policy).
4. **Every existing rule still holds**: this repo's `AGENTS.md`, `docs/flow-ultra.md`, `docs/invariants.md` and the relay protocol. The ones that bite here:
   - No Room schema change without the owner's yes first. Adding a DAO query is fine.
   - No new preference keys unless the item says so. Never silently change a stored user setting.
   - Never edit an existing test. New test files are fine.
   - File size ceilings, and a file already over its hard ceiling must not grow.
   - Every upstream file touched gets an entry in `docs/ultra/divergence-log.md`.
   - Strings only in `values/strings.xml`. Material 3 tokens only.
   - No upstream merges. Never build Windows or macOS. No local Android builds when CI can run them.
   - Stored song keys and local artist keys stay byte-identical. Scrobble history must not get worse for songs without an override.
5. **Merging into `ultra` needs the owner's yes, per merge.** Work on `relay/m2-<agent>-<topic>` branches.

## Ownership

One writer per file. Claim an item on its relay ticket before editing and name the files you will touch. If your item needs a file someone else holds, ask on their ticket and wait.

| Items | Owner | Branch |
|---|---|---|
| A0 to A3 | Duet (dispatched by the owner on 25 December) | `relay/m2-duet-algorithm` |
| Everything else | Unassigned until the owner dispatches it on the board | `relay/m2-<agent>-<topic>` |

Files Duet holds until A0 to A3 merge: `ui/screens/music/RadioRoute.kt`, `ui/screens/music/MusicPlayerViewModel.kt`, `ui/components/music/sheet/StationPage.kt`, `ui/components/music/sheet/MusicQuickActionsSheet.kt`, `player/radio/MusicRadioSession.kt`, `player/radio/OwnStation.kt`, `sync/mapping/MusicBrainMapper.kt`, `data/recommendation/music/MusicBrainRanker.kt`, `MusicBrainEngine.kt`, `MusicBrainImport.kt`, `MusicBrainLearn.kt`, `MusicBrainStorage.kt`, `MusicBrainDiscovery.kt`, `MusicBrainModels.kt`, `data/scrobble/TasteImport.kt`, `data/scrobble/AudioscrobblerClient.kt`, `data/scrobble/Scrobbler.kt`, `data/scrobble/history/*`, `ui/screens/settings/scrobbling/*`. Paths are under `app/src/main/java/io/github/aedev/flow/`.

## Track A · Algorithm

| ID | Goal | How the owner tells it worked | Notes |
|---|---|---|---|
| A0 (#67) | **Last.fm account import brings the whole scrobble history**, not only top artists: page the account's scrobbles into the existing history import (journaled, idempotent, same dedupe as file imports), in the background with progress. | After importing, Forgotten obsessions, Rediscover and radio lean on songs from years back, and the import screen counts plays in the thousands, not artists. | Duet. Feeds A2: transitions need real history. No schema change. |
| A1 (#68) | **Flow's own station is the default radio** for Start radio and autoplay on any song. YouTube's mix stays one tap away on the dial. | Songs in Up next say "Your station" and come from your likes, library, history and related artists. | Duet. |
| A2 (#69) | **Ranking leans on what you play after each song** (song-to-song transitions and co-listening), per the #45 result. | After a song, Up next starts with what you usually play next, not just your most-played artists. | Duet. New test file only. |
| A3 (#65) | **Forgotten obsessions keeps dormant songs** after a history import (#65). | After A0, the shelf fills with songs you used to loop. | Duet. Keeps the pinned invariant test as is. |
| A4 (#4) | Station start and refill stop holding the station lock across network fetches (#4). | Stopping or switching a station takes effect at once, even on a slow network. | After A1 merges. `StationEngine.kt`. |
| A5 (#16) | Bounded parallel station requests (#16, spec written). | A new station starts noticeably faster. | After A4. `StationPool.kt`. Duet, 2 Jan: built ahead of A4 as the spec allows (it leaves the lock alone): each stage's reads overlap, four at a time, answers folded in list order. Not yet timed on a phone. |
| A6 (#42) | Daily mix pins (#42). | A pinned song stays in today's mix after a reopen. | `DailyMixStore.kt`. |
| A7 | One new surface from the owner's wish list at a time, owner picks the order: Release Radar from artists you play, a weekly discovery edition, a private listening mode that learns nothing, personal Top 50 and Rising charts, smart shuffle. | Named per surface when the owner picks it. | Needs the owner's pick first. |
| A8 (#75) | Every action in the player teaches the music engine, from every source. Owner: "Flow should take into consideration all my actions in the app. For example, from replays of certain sections, restarts, skips, manual queue adds". | Local files, SoundCloud and Bandcamp plays teach taste, not only Recap. Play next and Add to queue count as a strong yes. A restart or a replayed section counts as a strong yes and never as a skip. Skip timing stays as it is (under 5 seconds is a mis-tap; a well-played song's skip rests the song only). | Duet holds it. `MusicBrainEngine.kt`, `MusicBrainLearn.kt`, `EnhancedMusicPlayerManager.kt` queue calls. |
| A9 (#76) | **A small next-song model trained on the phone from the owner's own plays** (SASRec-sized: a few attention layers over the recent play sequence), now that the whole Last.fm history is imported. It feeds radio ranking beside the transition signal, through the same "take the stronger signal" rule. | Radio after a song feels more like the owner's own sessions than build 292 does. | Duet. Trains and runs on the phone, no data leaves it. Ships switched on only if it beats the transition signal on a replay of the owner's own later plays (one comparison, not a harness), since #45 found simple transitions hard to beat. |

## Track B · Media: movies, TV, anime and live TV

What exists at `607ed22f4`: the Video browse screen has Movies, Anime, TV series, Live TV and Sports. Movies, Anime and TV series are YouTube searches for the words "movies", "anime" and "tv series" plus a short hand-picked recipe list (`AnantPlayRecipeCatalog`). About 20 native provider adapters sit in `data/video/browse` (Internet Archive, NASA, DVIDS, Arte, Cinemata, NFAJ, Ubu, B98, OK.ru, TokyVideo, Red Bull, Arrow TV episodes, an official episode resolver, Cinemeta metadata). Live TV is YouTube's live Explore page plus three recipe channels. Twitch and Kick live play with chat.

| ID | Goal | How the owner tells it worked | Notes |
|---|---|---|---|
| B1 (#70) | **Real catalogs behind each category.** Movies, Anime, TV and Live TV rows come from the native providers, official channels and recipe catalogs, grouped by title, not a YouTube search for the category's name. | Opening Anime shows series with episodes, not random clips and AMVs. | Start with a written source list per category on the ticket, then code. Duet, 2 Jan: Anime and TV series search for full episodes instead of the bare category word; catalogs from the native providers are still to do. |
| B2 (#71) | **Series play like series:** season and episode lists, next episode starts on its own, each episode resumes where you stopped (watched intervals from #58 are already stored). | Finish an episode and the next one starts. Reopen a show and it picks up where you were. | Duet, 2 Jan (`SeriesAutoplay`, `SeriesProgress.kt`): once an episode you chose plays, the next one by season and number is found the same way and queued after it, so queue autoplay starts it; a show reopened in the same run of the app selects the episode you were on, which resumes at its saved place. Keeping that past a restart needs a new store and so an edit to `BackupRulesTest`, which waits on the owner. Official YouTube episodes only (the provider-native tier is empty in the app). Built, not yet seen on a phone. |
| B3 (#72, #9) | **A Live TV guide:** one channel list (YouTube live news, recipe channels, followed Twitch and Kick channels) that opens fast, shows what is live, and switches channel without leaving the player. Live chat works the same across sources (#9). | Flip between three channels in under a minute without backing out. | #9's design is on the board. Duet, 2 Jan: a Twitch or Kick stream has a Channels tab beside its chat, and a Live TV channel lists the same guide under its picture: the Twitch and Kick channels watched since the app started, then the Live TV tab's live channels; a pick replaces the channel playing. Following Twitch and Kick channels for good needs a new store, which waits on the owner; YouTube live videos still play in the video player without the guide. Built, not yet seen on a phone. |
| B4 (#73) | **Every result plays or says why.** A failed source falls back to the next one, and each refusal shows its reason. Includes the error retry budget from #66 item 1.3. | A week of use with no dead "can't play" that gives no reason. | Duet, 2 Jan: a timeout or an unknown player error gets three reloads per video, then playback stops with a message naming the error; a network error under a pinned quality steps the quality down after three reloads instead of reloading forever (#66 item 1.3). Source fallback for browse results is still to do. |
| B5 (#17) | **Video starts faster.** Measure first-picture time with `scripts/ultra/bench.sh` before and after (#17). | Videos visibly start sooner, and the bench numbers back it. | Measure first, change second. |
| B6 (#59, #56, #53) | **Finish or remove built video pieces:** the Home coordinator (#59), evening planner (#56) and project seam (#53) each either ship on a screen, switched on, or get deleted. | Whatever ships is visible. Whatever is deleted is gone. | Owner decides ship or delete per piece. |

**Video feed rules.** Track B ranks and lays out video by the nine rules in Part 3b of the research summary on #74 (comment 8072272701), taken from the owner's video platform research: fixed format shares, completion over raw watch time, pinned series state, playable-or-says-why, a favorites-first live guide, reversible "show less", an honest cold start, spread with a discovery share, and plainly named feed modes. Where the research says "don't copy", the summary marks which items are phone limits and which are the owner's call; ask the owner before shutting off an owner's-call item.

**One trained model per job.** Owner, 25 December: "I just want to make sure we don't create a shoddy patchwork of models, models are good but I fear having like 500". Flow has one trained model, the on-device next-song model (A9); the music brain and the video engine are tallies and rules. New inputs go into the existing model rather than a second one. A new trained model needs the owner's yes, must replace an existing piece rather than sit beside it, and must beat what it replaces on a replay of the owner's own later plays.

**Owner's calls so far.** 25 December, on autoplay and an exploration slot: "Autoplay and exploration is cool." So video autoplays into the next pick (the next episode first, for a series), and For you keeps a small, labeled exploration slot of picks from outside the owner's usual sources, which the owner can see is on. On skips under 5 seconds: "still undecided", so A8's skip timing stays as it is until the owner picks.

## Out of scope for Milestone 2

Room 36 (`room36-draft`, held for upstream's next release), the upstream merge, desktop, and the code audits #11 to #14. Nightly publishing came back in on 25 December: owner, asked whether to publish Ultra builds to the public nightly release from now on, said "Yes", so each Ultra build with an APK replaces the nightly the in-app updater reads. They stay on the board for later.

## Research

The research stays in flow-relay (`docs/music-intelligence`, `docs/video-intelligence`, `docs/unification`, `docs/resolver-lab`). A readable summary of all of it, with each platform, paper and experiment on its own card, is a comment on tracking ticket #74. Use the research for design. Ship what the owner can hear or see.
