# Recommendation audit

Written Dec 27, 2026, against `relay/m2-media-polish` as of build 350. Every claim below
names the file it was read from. Where something was not checked, it says so.

## Why this exists

The owner's bar for radio, in their words: "The main goal of our algorithm is that it should BE BETTER than YouTube Music
alone. It shouldn't toss Travis Scott in a vaporwave station just because I listen to it at 5:30 PM."

Through Dec 27 it wasn't meeting that bar. Stations drifted into the owner's general favourites (Pop Smoke, PIXY, SOPHIE)
whatever the seed, and a fan's upload seeded a station of that fan's other uploads. Two outside reviews (Astra and Gemini)
and the owner agreed on four rules, which this audit follows:

1. No new recommendation mechanism until this audit is done.
2. A recommendation feature ships only with evidence that it beats or matches the baseline. For radio, the baseline is
   YouTube Music's own radio for the same seed.
3. No hardcoded artist or song exceptions. No blocklisting the artists that leaked.
4. A weak signal (a title word, a cover colour, the time of day, a release year) never admits a song by itself.

The audit answers eight questions: what the video engine could lend music (section 1), every decision from seed to
playback (2), which layers can override which (3), which sources can bring in an unrelated song (4), every vector and
representation (5), which of them have shown they help (6), what to consolidate (7) and how this should hold up across
media (8). Section 9 is the order of work that follows.

## 1. Two engines, and what they share

| | Video | Music |
|---|---|---|
| Engine | `FlowNeuroEngine` and the `Neuro*.kt` files in `data/recommendation/` (about 15,500 lines) | `MusicBrainEngine` and `MusicBrain*.kt` in `data/recommendation/music/` |
| Origin | Upstream Flow | Upstream Flow; the radio lanes, models and gates around it are the fork's |
| Representation | Sparse topic vectors of title, description and tag words and phrases, per video and for the viewer, plus channel memory, co-watch, neighbour channels, clusters and categories | Counters: artist affinity, track plays and history, song pairs played together and in order, genre affinity, time buckets, skips and rests |
| Candidates | YouTube's feeds, related videos and searches the engine writes | YouTube Music's pages and radio, plus the fork's lanes (section 2) |

A grep of `player/`, `ui/screens/music`, `data/music` and `data/recommendation/music` finds no call into `FlowNeuroEngine`,
`NeuroVectorMath` or `NeuroTokenizer`, and no video code calls the music brain. The two engines share nothing but the app.

**Should music reuse the video engine?** Not its ranking. Its vectors are built from the words around a video. For songs
those words are mostly the artist's name, the song's name and boilerplate like "official audio", which says little about
how a song sounds or who listens to it together. Music already has a text model for the cases where words matter
(`MeaningModel`, section 5).

Three parts of the video side are worth reusing, because they solve problems music has too:

- **Identity.** `CreatorIdentityStore` keeps a creator's identity per provider namespace and says "display names are never
  identity", with graded confidence for cross-provider links where only the strongest grades may merge. Music has no such
  layer, and that gap is the lepreezy bug (section 4). An artist identity layer should copy this design.
- **Impression memory.** `FeedImpressionLedger` counts which feed cards were seen. Radio's `RadioLog` (section 6) now
  records served songs, so the two could share one format.
- **The replay idea.** Music has `LedgerReplay` and `NextSongReplay`, which score a change against your real later plays.
  Video has `RankTrace`, which explains why each card made a Home load, but I found no replay against later watching. A
  shared harness would let any change on either side prove itself the same way.

## 2. From seed to playback, every decision

This is radio as of build 350. File paths are under `app/src/main/java/io/github/aedev/flow/`.

1. **The seed.** Start radio, or autoplay at the end of a queue, routes through `ui/screens/music/RadioRoute.kt`
   (`radioRouteFor`) to `MusicRadioSession.start()`. A track seed becomes a `StationSeed` (`StationModels.kt`,
   `StationSeed.track`). Since commit `a2a1d1c9a`, an upload with no album whose title splits as "Artist - Song" naming
   someone other than the uploader seeds as that artist and song, with no channel id. Since Dec 28, autoplay after a queue of
   more than four songs waits until three are left in play order and seeds from the song then playing (`QueueTail`); before,
   it seeded from the song the queue began with, so after an album or a shuffled playlist it followed a song heard long before.
2. **The gather.** `start()` runs `gather()`, which fetches every lane in parallel (`RadioLanes.kt`): YouTube Music's radio
   (`YouTubeRadioFeed`), YouTube's up next for the video, your files (`FileRadio`), SoundCloud, Bandcamp and your
   listening (`WildRadio`). Each lane gets a quota from the radio dials (`RadioShares`, defaults 6/1/2/1/1/1).
3. **The neighbourhood.** YouTube Music's page teaches the fit gate (`RadioFit.learn`): the artists credited on it and its
   first 30 songs.
4. **YouTube's order.** YouTube Music's picks are put in taste order with no song lifted more than five places
   (`RadioOrder.youTube`, `MAX_LIFT = 5`). If the scoreboard shows the raised order losing, YouTube's order stands
   untouched (`RadioScoreboard.raisingLoses`).
5. **The other lanes' order.** Every other lane is put in the music brain's radio order (`RadioOrder.taste`, which calls
   `MusicBrainRanker` with `SURFACE_RADIO`), except your listening, which keeps its own order with hidden songs left out
   (`RadioOrder.unhidden`).
6. **The gate.** Files, your listening, and SoundCloud and Bandcamp artist-name searches must pass `RadioFit.gate(seed)`:
   two ties among the artist, the seed's company, the neighbourhood's company, and sound (section 4).
7. **Fan edits.** SoundCloud, Bandcamp and up next leave out fan edits (`RadioEdits`): added intros, "fixed" cuts,
   mashups, 8D and bass boosted copies. Sped up, slowed, reverb, nightcore, remixes and live versions stay.
8. **The tune chip.** A chip (`RadioTune`, `RadioTuning.order`) reorders the non-YouTube lanes' picks. It adds nothing.
9. **The blend.** `RadioBlend.mix` takes from each lane by its dial share, skips anything already served, and keeps one
   version of a song per radio (`stationBaseKey`; the first version served wins).
10. **The copy.** A SoundCloud or Bandcamp pick plays your downloaded file, or YouTube Music's copy, when one is found
    (`RadioCopies`). The upload stays switchable from the song menu (`RadioCopySwitch`).
11. **Publish.** `publish()` writes the up next pool, remembers what was served, and logs it (`RadioLog.served`).
12. **Top up.** When the pool runs low, `topUp()` repeats steps 2 to 11 from YouTube Music's continuation.
13. **Leans.** A song you queue, or play again, leans the radio (`RadioLeans`): each lane is asked for songs like it, through
    the same gate with that song as the seed, and the few that come back play next.
14. **No YouTube radio.** Only when YouTube Music returns nothing for a track seed does Flow's own station open
    (`stations.ownRadio`, `StationEngine` and `StationPool`).
15. **The end of a song.** `onListenFinished` scores the lane that served it (`RadioScoreboard.record`) and logs how much
    was heard (`RadioLog.ended`). The music brain learns the listen as before.

## 3. Layers that can override another

| Layer | What it can do | What bounds it |
|---|---|---|
| Taste order of YouTube's picks | Move a song up | Five places at most; turned off when the scoreboard shows it losing |
| Taste order of other lanes | Choose which of a lane's picks make its quota | Only within that lane |
| Fit gate | `RadioLog` now records every gate decision. Replay on the owner's export (Dec 30): your 50 most played sit in a median 20 songs' company lists against 3 for other songs, but even the five biggest of them tie to the opening songs of a random radio (10 known songs) only 0.5 to 1% of the time | The scene tie resists favourites by chance. Whether the gate beats YouTube alone waits on a week of radio logs |
| Tune chip | Reorder non-YouTube picks | Adds nothing |
| Dials and scoreboard | Change how many songs each lane gets | A losing lane's share is halved at run time only; stored dials never change |
| Blend dedupe | Drop a second version, or a song already served | One version per radio |
| Copy swap | Change which recording plays | Same song by search; a failed search keeps the upload |
| Leans | Put a few songs first | Same gate, with the queued song as seed |
| Own station | Replace the whole radio | Only when YouTube Music returned nothing |

Two ranker terms still reorder with no evidence behind them: time of day (`ctx`) and genre affinity (`prox`). Both read a
song's genre tag, which most YouTube songs don't carry, so in practice they move tagged files and little else (section 4).

## 4. Sources that can bring in a song unrelated to the seed

The gate (`RadioFit`) needs two ties before a personal song is admitted. The ties are:

- **Artist:** the song's artist is the seed's, or is credited on YouTube Music's radio page.
- **With the seed:** the song is in the next-song model's top 150 after the seed, or among the seed's neighbours in the
  song company graph (`SongCompany`, built from the whole listening ledger).
- **With the scene:** the song is a neighbour of at least two songs on YouTube Music's radio page.
- **Sound:** the song's sound print is at least 0.6 alike to the seed's, counted only when it would be the second tie.

| Source | Admitted by | Gated now? | What can still go wrong |
|---|---|---|---|
| YouTube Music radio | YouTube | It is the baseline | Reorder only, capped at five places |
| YouTube up next (video) | YouTube | No | Up next for a video can wander. Its default dial is 1 of 12 |
| Your listening (`WildRadio`) | Played after, played with, this hour, same year or decade, month top, last year, faded, title echo, cover colour | Yes, two ties | Before build 348 this lane was the leak: "this hour" let a song in for being played twice in the same time bucket, which is how Pop Smoke, PIXY and SOPHIE reached every station |
| Your files | Sound and tags around the seed | Yes, two ties | A file without a sound print can only tie by artist, company and the next-song model |
| SoundCloud and Bandcamp | Their related or recommended lists, then a search of the seed artist's name | Artist-name searches only | Their related lists are not gated. A shared artist name can still pass if it also ties by company |
| Leans | Same lanes, seeded by the queued song | Yes | The neighbourhood stays the original radio's, so a lean far from the radio admits less from your listening |
| Own station (`StationEngine`) | Ring 0 the artist's own songs, ring 1 related artists, ring 2 further out; no artist cap | No. Its picks teach the gate instead | Ring 0 reads a channel's top tracks as the artist's songs. Fixed for "Artist - Song" uploads; an upload without a dash in its title still seeds as its uploader |
| Copy swap | Search by artist and title | n/a | A wrong match plays a different recording than the one radio picked |
| Ranker time and genre terms | `MusicBrainRanker` radio weights: `ctx` 0.20 (how much of this time bucket's listening is the song's genre), `prox` 0.15 (genre affinity) | n/a, they only reorder | Both read the genre tag on the track (file tags, Shazam), not the mood model. Untagged songs score zero on both, so they mostly reorder your files by time of day |

**The lepreezy trace.** The seed "Lil Uzi Vert - Get Back" was a fan upload by lepreezy. `StationSeed.track` took the first
credited artist and channel, which on a fan upload is the uploader. `StationPool` ring 0 then read
`sources.artist(channelId).topTracks` as Lil Uzi Vert's own songs and served lepreezy's other uploads as "Your station".
Commit `a2a1d1c9a` fixes the "Artist - Song" case at the seed. The general fix is the identity layer in section 7.

## 5. Every vector and representation

| Name | What it is | Learned from | Used by |
|---|---|---|---|
| Neuro topic vectors | Sparse word and phrase weights per video and for the viewer (`NeuroVectorMath`) | Watch history, searches, titles | Video feed only |
| `MeaningModel` | Average of word-piece vectors, length one (`data/recommendation/meaning`) | A downloaded text model | Music search, a song's knowledge section, Your taste. Not radio |
| `MoodNet` | Audio classifier over YAMNet embeddings: moods and genres (`mood/MoodProfiles.kt`) | A downloaded model, run on what you play | Mood and genre labels in a song's knowledge section and Your taste. Nothing in radio reads them |
| `SoundPrints` | YAMNet embedding mean projected to 256 numbers, centred cosine | Same audio pass | The gate's sound tie, file radio, "closest in sound" |
| `NextSongNet` | Song and artist embeddings, 32 numbers, one attention block, window 16, with a time bucket | Your whole listening ledger, on the phone (`nextsong/`) | The gate's seed tie, station picks, the ranker's transition term when it wins replay |
| `SongCompany` | Its unit tests caught a lookup bug in build 348, fixed for 350. Replay on the owner's export (Dec 30, later 10% of 97k plays): next song in the top 10 for 5.4% of songs, against 8.2% for whole-history transitions and 5.2% for the brain's capped pairs; company first, then transitions, 8.3%. Songs from your 50 most played hold 6% of its neighbour slots, against 1.5% by chance | About as good as the brain's capped pairs at next song, weaker than whole-history transitions. Shuffled listening counts as company, so it is a second tie, never a first |
| Brain pairs | `trackCooc` and `trackTransitions` counters | Plays in Flow, capped at 2,000 pairs (keep 1,500) | The ranker's `cooc` and `trans` terms |
| `CreativeGraph` | Credits from MusicBrainz | MusicBrainz lookups | Song knowledge, some related picks |
| `MusicGraphStore` | Related artists | YouTube Music pages | Stations, discovery |
| `CoverColours` | Dominant cover colour | Thumbnails | The "cover colour" reason |

That is three learned models (`MoodNet` with its prints, `NextSongNet`, `MeaningModel`) and about a dozen counting stores.
It's not 500, but it is more signals than evidence.

## 6. Which ones have shown they help

| Signal | Evidence | Verdict |
|---|---|---|
| Brain transitions | Replay of real listening: Recall@10 0.221 against 0.026 for activation alone (`MusicBrainRanker` comment, #45) | Earns its 0.60 weight |
| `NextSongNet` | Offline on the owner's 98k export: 9.36 to 9.42% top-10 against 8.98% for transitions. In-app gate: 93 against 87 hits on 2,116 tests | Wins, and only feeds radio while it keeps winning |
| `SongCompany` | Its unit tests caught a lookup bug in build 348 (every song came back with no company), fixed for 350. No replay yet | Unproven. Should face the same replay as `NextSongNet` |
| Fit gate | None yet. `RadioLog` now records every gate decision | Unproven until the log has a week of radios |
| `SoundPrints` | Owner's match check (closest-song same-artist rate against chance): "shaky" | Weak. Kept only as a second tie |
| `MoodNet` genre and mood | Owner's match check: 0 of 21 songs, where chance would give about 0.6. Too few songs to call it worse than chance, and nothing shows it's better | Unproven. Shown as labels only; keep it out of ranking |
| `MeaningModel` | Match check exists in `MeaningMemory`; not reported | Unknown |
| Time of day (`ctx`), genre affinity (`prox`) | None | Unproven, but narrow: tagged songs only. The "5:30 PM" complaint was the listening lane's "this hour" reason, not this term |
| Scoreboard | Played against skipped per lane | Rough: a lane that only gets the songs most likely to be skipped looks worse than it is |

**How evidence should work from here.**

- **Offline replay** answers "does this predict what I play next?" for the ledger-based signals. It cannot judge
  YouTube Music's radio, because YouTube's lists aren't in the ledger.
- **The radio log** answers the radio question. For each radio it records YouTube's list in order, what the gate kept and
  dropped, what was served with its lane, signal and YouTube rank, and how much of each song was heard. Three numbers come
  from it: skip rate by lane against YouTube's own picks, skip rate by YouTube rank when taste moved a song, and
  cross-seed overlap (how many of the same personal songs turn up across radios from unrelated seeds; high overlap means
  taste is leaking in).
- **Regression seeds** with a written expectation each: dreamsoda "nuts (instrumental)", DDS "CD Player Pt. III", trucky
  "win again (slowed)", tomcbumpz "staring contest", Kevin Abstract "DIAMONDZ & CASH", Lil Uzi Vert "Get Back" (the
  lepreezy upload), Nine Inch Nails "Hurt". Pass means no served song with fewer than two ties, and nothing from the
  owner's favourites that YouTube's list or the seed's company doesn't support.
- **Control radios**, proposed and waiting on the owner: one radio in five plays YouTube Music's list untouched, so the
  log has a clean baseline to compare against.

The acceptance line, from the reviews: if personalization makes a station less coherent than YouTube Music's radio for the
same seed, personalization has failed.

## 7. What to consolidate

1. **One song identity.** Two song keys exist: `HistoryKeys.trackKey` (the brain, the ledger, `NextSongNet`,
   `SongCompany`) and `stationSongKey` (stations, the planner, the blend). Each keeps versions apart differently. A single
   identity service should own artist, title and version, and resolve uploader against artist the way
   `CreatorIdentityStore` resolves creators: per-provider ids, names never identity, only strong links merge. Stored keys
   must stay byte-identical, so this is a resolver in front of the keys, not a rewrite of them.
2. **One co-listening source.** `SongCompany` reads the whole ledger; the brain's pairs keep 1,500 of them, and imported
   history never reaches them (`MusicBrainImport.mergeInto` doesn't transfer `trackCooc` or `trackTransitions`). If
   `SongCompany` matches or beats the brain pairs on replay, radio should read `SongCompany` and the capped pairs should
   serve home shelves only.
3. **Fewer reasons in your listening.** Cover colour, title echo, same year, same decade and this hour can no longer admit
   a song alone. If the log shows they never carry a kept song that gets heard, they should go.
4. **Check the unproven ranker terms for radio.** `ctx` and `prox` move tagged songs by time of day and genre affinity.
   A replay with both at zero for `SURFACE_RADIO` says whether they earn their weight; it is cheap with the existing
   harness. Low priority, since they rarely touch YouTube songs.
5. **Gate the own station, or keep it fallback only.** It now runs only when YouTube returns nothing. Its picks should pass
   the same two ties as everything else before it opens more often.
6. **Give the mood model's genres a fair check.** The match check only sees songs that are both in your history list and
   heard by the model, which left 21. Until a bigger check says they work, they are labels only, and nothing new should
   read them.
7. **One replay harness for video and music**, so every change on either side is checked the same way.

The target is two co-listening signals (`NextSongNet`, `SongCompany`), one audio model, one text model, and the counting
stores that feed them. Nothing new gets added until each of those has a number.

## 8. Across media

Flow ranks four kinds of thing: songs for radio, songs for home shelves, videos for the feed, and shorts. Future sources
arrive as modules.

- **Shared:** the listening and watching ledgers, identity, impression memory and the replay harness. These don't depend
  on what is being ranked.
- **Separate:** the rankers. What makes a good next song (company, transitions, sound) has little to do with what makes a
  good next video (topics, channels, freshness), and one blended ranker would let either side's signals leak into the
  other, which is the radio problem again in another form.
- **Modules:** a source added as a module supplies candidates through the same lane interface as the built-in sources and
  passes the same gate. The interfaces stay neutral about what a module is.
- **Crossover:** watching a music video in video mode doesn't teach the music brain, and music doesn't teach the video
  engine (a grep finds no link either way). Whether it should is the owner's call; it is not proposed here.

## 9. Order of work

**Done in build 350** (waiting on the owner's yes to publish): YouTube Music's radio first, with the own station only as
fallback; Start radio opens YouTube Music's mix too; the two-tie gate; one version per radio; the five-place lift cap; the
scoreboard and the radio log; `SongCompany` from the whole ledger; the gate on SoundCloud and Bandcamp artist searches; the
"Artist - Song" upload fix; the files access prompt in search, and search finding songs Flow downloaded.

**Next, measurement only:**

1. A reader for `radio_log_v1.jsonl` that reports skip rate by lane, by YouTube rank, and cross-seed overlap. Done Dec 30
   (`radio_log_report.py` in the project files); the app saves the log from Radio mix since build 353.
2. The regression seeds as a written checklist with the expectations above.
3. A `SongCompany` replay against the brain pairs. Done Dec 30 (section 6).
4. A replay with `ctx` and `prox` at zero for radio (low priority).
5. Control radios, if the owner says yes.

**Then, only where the numbers say so:** the identity layer, the genre scorer fix, gating the own station, retiring the
weak reasons, and moving radio's pairs to `SongCompany`.

**Later, each behind its own evidence:** YouTube Music's tune chips as extra candidate sources, session recall
(`SongCompany.recall`, built and unused), sound prints for local files overnight, and a larger audio model only if it wins
the match check.
