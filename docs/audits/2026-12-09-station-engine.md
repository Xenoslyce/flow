# Session 10: stations without an account

OMEGA Part 14, on `omega`. Everything here comes from reading the code and the unit tests. What
needs the phone is listed under DEVICE PENDING at the end.

## 10.0 Which engine it wraps

The spec says to wrap `FlowNeuroEngine`. That engine ranks videos: it learns tags and topics from a
video feed and knows nothing about artists, albums or how much of a song was heard. Every music
surface in this repo (Quick Picks, Discover, the radio, the mixes) goes through `MusicBrainEngine`
instead. Wrapping `FlowNeuroEngine` for music would have meant teaching it artists and plays, which
is the parallel engine the spec forbids. So the station wraps `MusicBrainEngine`:

- the brain ranks the station's pool on its radio surface, and whatever it drops (blocked artists,
  songs the AI filter hides) never reaches the station
- its plays, last play, artist skip events and rests feed the score through one new read-only call,
  `trackSignals`, so the station keeps no second memory of the same listening
- what the station adds is where candidates come from (graph hops from the seed), its own signals
  (co-listen, same channel, artist, album, genre), the diversity window and a row that survives a
  relaunch

`FlowNeuroEngine` is untouched.

## The related-graph fetch, deduplicated by seed id

Before, three paths fetched a song's related list on their own:

- the full player's `LaunchedEffect(track.videoId)` called `fetchRelatedContent` every time the
  kept-composed player came back into the tree, on top of the view model's own track collector
- Home's Quick Picks read the graph store, then fetched and wrote back
- nothing was shared while a fetch was in flight

Now `MusicRelatedGraph` is the one path: the stored copy answers first, a miss starts one network
read per seed id that every caller shares, and the result is written back to the graph store. Home,
the player and the station all read through it. The player view model keeps the last listen id it
loaded, so a re-fire for the same song is a no-op, and the composable no longer fetches.

## 10.1 Seeds

The song menu has a new row, Start station, which opens a page with five seeds:

- **Song:** the song itself
- **Artist:** its credited artist
- **Album:** when the song has one
- **Genre:** only when the library knows a tag, from the file itself or, failing that, the tag most
  of the artist's local files carry
- **Your liked songs:** the artists you like most

The album menu has the same row with the album and liked seeds.

## 10.2 Candidate pool

Every source works without signing in.

| Source | Read from | Network |
| --- | --- | --- |
| Local library and index | MediaStore plus the tag cache | Never |
| Liked music | `LikedVideosRepository` | Never |
| Playback history | `PlaylistRepository.history` | Never |
| Related graph for a seed video | `MusicRelatedGraph`: graph store first, one shared fetch | Only on a miss |
| The seed's channel listing | Graph store first, then the public artist page | Only on a miss |
| Album tracks | Graph store first, then the public album page | Only on a miss |
| Search for the seed's artist name | YouTube Music public search | Only when the first step holds fewer than 10 songs |
| Genre search (Explore only) | YouTube Music public search | Online, streaming seeds only |

A local-only seed never touches the network.

## 10.3 Scoring

The skip threshold is **0.15** of the song. It is the music brain's own skip window
(`MusicBrainParams.milestones[0]`), so a station and the brain never disagree about what was a skip.

| Signal | Weight | How it counts |
| --- | --- | --- |
| Co-listen (related graph co-occurrence) | 3.0 | Distinct graph listings naming the song, saturating at 4 |
| Same channel | 1.0 | The seed's channel id |
| Same artist | 2.0 | The credited artist, folded |
| Same album | 1.5 | Album id, else album name |
| Same genre | 1.0 | Any shared tag |
| Recency | 0.75 | Halves every 30 days since the last play |
| Local play count | 0.5 | `ln(1 + plays) / ln(51)`, capped at 1 |
| Liked | 1.5 | Liked anywhere, or liked while a station played it |
| Music brain order | 1.5 | Top of the brain's radio ranking earns the full weight |
| Skip penalty | -2.0 each | Song skips plus artist skips, capped at -6 |

A song's own skips are the larger of the brain's rest and the station's count, so one skip is never
counted twice.

Hard exclusions, before scoring:

- songs banned from stations
- blocked and cooling artists (the brain's hidden list, matched on every key form)
- anything the brain itself dropped from its ranking

## 10.4 Diversity

- **Artist cap:** at most 2 songs by one artist in any 10 in a row. The window carries across
  batches and relaunches, because the row keeps the last 9 artists.
- **Exemption:** only a "This artist" station named after one artist (a song, artist or album seed)
  may play that artist back to back. A station that could only fill its first step counts as one. A
  genre or liked cluster spans several artists, so the cap still holds.
- **No repeats:** a song the station played (up to the last 500) is never picked again. A song is
  its title plus credited artist, so the official video, the visualizer and the audio upload count
  as one song.
- **Exhausted pool:** when no unplayed song fits the window, a played song may come back once it
  has left the last 10, never sooner. Unplayed songs still go first whenever the window lets them,
  and the artist cap still holds.

## 10.5 Feedback in Room

The table `music_station_feedback` holds one row per song key.

- **Skip:** a song the running station played, left under 0.15, adds one skip.
- **Like:** a like or unlike while the station played it adds or takes away one like.
- **Ban:** "Not interested" on a song the station played bans it from every station, for good.
  Elsewhere the same tap keeps its month-long rest, which the score already reads as a skip.

Only songs the station emitted count, so a skip in an ordinary queue never touches station feedback.
The brain still gets its own signals exactly as before.

## 10.6 Persistence

Room goes from v34 to v35 with an auto migration. Two tables are added and no existing table
changes. Bandit approved this. The v35 schema is committed, and an instrumented test
(`migrate34To35AddsTheEmptyStationTables`) checks the migration, though CI does not run
instrumented tests.

`music_station` is one row (id 0):

- the seeds, the depth, the weights and the filled depth
- the ordered reserve (up to 300 songs)
- what it played (up to 500 song keys)
- the last 9 artists
- whether it is active, and timestamps

Each JSON column decodes on its own, so a column that no longer parses reads as empty without losing
the row.

**Refill:** a refill takes the next batch from the reserve. The pool is gathered again only when the
reserve runs short or nothing unplayed fits the window, and then only songs not yet played are added.
A station is never regenerated per refill.

**Relaunch:** the restored queue is claimed when the current song and at least half the queue are
songs the station played. The restored pool is kept (appended to, not replaced).

**Stopping:** any other new queue, including Start radio, stops the station. The row stays, marked
inactive.

## 10.7 Depth on the segmented pill

| Hop | Label | Reach | Ring shares |
| --- | --- | --- | --- |
| 0 | This artist | The seed artist's own songs: local files, likes, history, channel, album, artist search | 100% |
| 1 | Related (default) | The seed's related graph, plus top songs of the artists its fans also like | 35% / 65% |
| 2 | Wider | The related graphs of up to 4 first-ring songs | 20% / 35% / 45% |
| 3 | Explore | Genre neighbours from local tags and a genre search | 15% / 25% / 30% / 30% |

Rings are interleaved by these shares (a smooth weighted round robin). A ring that cannot be filled
gives its share to the rings that can, so the station never pads a ring with filler.

Batch sizes: the first batch is 10 songs, and refills are 25.

## 10.8 Honest failure

Before you start, the page lists:

- which steps need nothing extra
- one line for each step that needs something
- where the station will stop

That check reads the disk and the connection only and never fetches.

- **Graph unavailable** (online, but the related list is empty or failed): Related and Wider read
  "YouTube didn't list anything related". The station plays the seed artist's songs, plus Explore
  when a tag allows, and a toast names the step it stopped at.
- **Offline:** Related and Wider read "needs a connection", unless the graph store already holds the
  seed's related list or channel page, in which case the stored copy is used. Searches are skipped.
- **Local seed with no video id:** Related and Wider read "this file has no YouTube song to follow".
  Nothing touches the network, and Explore still works from tags.
- **No genre tag:** Explore reads "no genre tag to follow".
- **Too small:** when one full window cannot be built at two per artist, the station does not start
  and says how many songs fit against the 10 it needs.

## 10.9 Local seeds from tags alone

A local seed works from its tags alone:

- the artist (or album artist) tag fills the first step
- album plus artist adds the album
- the genre tag drives Explore

The minimum viable pool is **10 songs that fit one window**, counting at most two per artist. A
local seed that can only fill its first step is a This artist station, so its own artist is exempt.
In practice that means 10 more tagged files by the same artist (or on the same album), or a genre
tag shared with enough other artists for Explore.

## 10.10 Playback, queue and media session

Playback, the queue and the media session are unchanged. The first batch goes through the existing
`loadAndPlayTrack` path (as radio, from the current position when the song is already playing).
Later batches go into the radio pool the service already drains (`maybeExtendRadio`). While a
station owns the queue, the service feeds that pool from the station instead of YouTube radio.

One change was needed for local stations. Local file transitions never reached the radio code, so a
local queue never got radio. They now reach it only when a station may own the queue; every other
local queue behaves as before.

The pool's artist cap (2 per artist in the whole pool) would have dropped station songs, so the
station passes `NO_ARTIST_CAP` and spaces artists itself.

## Benchmark floors

`MusicBenchmarkTest` and `NeuroBenchmarkTest` ran in the unit test job before the station work
(run 86, `eee1731aa`), after it (run 87, `bafe4be49`) and after the stall fix (run 88, `50539e85f`).

| Metric | Before (86) | After (87) | After fix (88) | Floor |
| --- | --- | --- | --- | --- |
| Music benchmark | all lines | identical | identical | every check true |
| Neuro meanNdcg | 0.979 | 0.975 | 0.983 | at least 0.55 |
| Neuro meanIld | 0.971 | 0.973 | 0.972 | at least 0.20 |
| Neuro meanGroupCoverage | 1.000 | 1.000 | 1.000 | at least 0.85 |
| Neuro cumulativeGroupCoverage | 1.000 | 1.000 | 1.000 | at least 0.95 |
| Neuro weakGroupServiceRate | 1.000 | 1.000 | 1.000 | at least 0.80 |
| Neuro meanSeenRepeatRate | 0.057 | 0.079 | 0.057 | at most 0.10 |
| Neuro meanServedRepeatRate | 0.293 | 0.257 | 0.229 | at most 0.60 |

The neuro numbers move from run to run with no video code changed, because the benchmark shuffles
without a seed (its own test says so). Every floor holds in all three runs.

## A stall found and fixed in this session

Run 87 was green, but reading the refill path again showed a narrow pool could stall a station: once
the unplayed songs left were all by artists already at the cap, a refill picked nothing and nothing
was ever replayed, so the queue simply ran out. Three changes, all covered by tests:

- a station starts only when one full window fits at two per artist (`windowCapacity`), and the
  too-small message now counts those songs
- a station that could only fill its first step spaces artists like a This artist station, so a
  local song at the default depth still plays its artist
- an exhausted pool replays songs once they leave the last 10, in passes, so a refill always
  returns a full batch when the rules allow one

## Tests

- `StationSequencerTest`:
  - ring interleaving
  - the artist window across batches
  - no repeats
  - the exemption
  - window capacity
  - an exhausted pool that keeps playing within the rules
  - a full reserve served without a new gather
- `StationScoringTest`:
  - merging sightings
  - ring 0 for seed artists
  - every weight
  - co-listen saturation
  - recency half-life
  - skips counted once and capped
  - station likes
  - all three exclusions
  - rank order
- `StationPoolBuilderTest`:
  - a local seed from tags alone, with no network
  - offline
  - graph unavailable
  - rings 1 and 2 from the graph, with each node read once
  - an album seed that names no artist
  - the liked cluster
  - no genre
  - reach gaps
  - where a station stops
- `StationStoreTest`: the row round trip, and a corrupt column losing only itself.

## DEVICE PENDING

- A station started from a song, an artist, an album, a genre and liked songs, at each depth.
- The depth pill, the reach lines and the started-short toast.
- A relaunch mid-station: the queue is claimed again and the next batch continues without repeats.
- A local station on a phone with tagged files, including one with no network.
- "Not interested" on a station song keeps it out of a new station.
- Start radio, or any other queue, stops the station.
