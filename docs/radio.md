# Radio

What plays when the queue runs out. One owner, `player/radio/MusicRadioSession`, runs endless
radio and stations; this page says how a batch is built and where each idea came from.

## The lanes

Each source keeps its own idea of "what comes next". Flow asks every source that is turned on
and mixes the answers.

| Lane | What it asks | Code |
|---|---|---|
| YouTube Music | Its own radio for the song or playlist (the `RDAMVM`/`RDAMPL` mix and its tune chips), or a Flow station when one owns the queue | `YouTubeRadioFeed`, `StationEngine` |
| YouTube | The up next list beside the song's video, songs only (`MusicHeuristics.looksLikeMusicVideo`); a label's "Artist - Song" upload is credited to the artist it names | `RadioLanes.youTubeVideos` |
| Your files | Same album, then same artist, then the genres those files are tagged with; album and artist take turns, then two of those to one genre song | `FileRadio` |
| SoundCloud | Its related tracks for the same song on SoundCloud | `SoundCloudClient.related` |
| Bandcamp | The releases the song's page recommends, each one's featured playable track | `BandcampClient.recommended` |

When SoundCloud or Bandcamp has no copy of the song, a search for its artist stands in, and the
reason line says so ("artist"). A lane that fails or runs past 12 s gives nothing for that
batch; the others carry the radio.

Songs from files, SoundCloud and Bandcamp seed the radio like any other song. The endless
radio switch still turns all of it off.

## The dials

Settings › Player & playback › Music › Radio mix. One dial per lane, 0 to 10, saved as the
default (`music_radio_shares`, one line such as `youtube_music=6,youtube_video=1,...`, so a lane
added later keeps every saved dial).

| Lane | Default |
|---|---|
| YouTube Music | 6 |
| YouTube | 1 |
| Your files | 2 |
| SoundCloud | 1 |
| Bandcamp | 1 |

Dials are weights: 6 and 2 mean three songs from the first for each one from the second. A
dial at 0 turns that lane off. With every dial at 0 YouTube Music plays alone, and a station
always keeps YouTube Music at 1 or more because the station is that lane.

## How a batch is built

1. A new queue seeds a new radio: the backlog and any lane fetches still running for the old
   one are dropped (a generation counter, so a late answer cannot land in the new radio).
2. Each lane that is on and holds less than its share of the batch (30 songs to start, 25 per
   refill) is asked for its share plus 4 spare. The lanes ask in parallel.
3. YouTube Music's page is awaited; the other lanes get 1.5 s past it. A slower lane still
   fills its backlog when it lands, for the next batch, so a slow site never holds radio up.
4. Each lane's picks go through the music brain's radio ranking
   (`MusicBrainEngine.rankTracks`, surface `radio`): blocked artists, songs the AI filter hides
   and rested songs leave, and the rest come in Flow's taste order.
5. `RadioBlend.mix` takes turns between the lanes by their dials (smooth weighted round robin,
   so a 6 to 1 split spreads the one through the six instead of bunching it). A song comes once,
   matched by `SongIdentity` (title and artist, including the "Artist - Song" reading), never by
   upload. Songs the radio already served are skipped.
6. When two lanes found the same song, the best copy plays: your file, then YouTube Music, then
   the YouTube upload, then Bandcamp, then SoundCloud. The reason line keeps the lane that
   picked it and adds the copy that plays ("SoundCloud: related to Ghost Town • playing your
   file").
7. `MusicBrainEngine.sequenceRadioBatch` spreads the batch so no artist bunches up after the
   song before it (stations keep their own window instead), and it joins the up-next pool the
   queue takes from as it runs short.

Unused picks stay in each lane's backlog, so a lane is asked again only when its share runs
short.

## Why is this playing

Every radio row in the queue carries one line naming the lane and the signal that picked it and
what it started from: "YouTube Music: radio for See You Again", "Your files: same album", "Your
station from Ghost Town". When a pick sounds wrong, the line says which dial to turn.

Reasons live in memory with the pool: a song that leaves both the queue and the pool loses its
reason, and reasons do not survive an app restart.

## Where each idea came from

| Idea | Source | What Flow took |
|---|---|---|
| A mix the listener can tune | Deezer Flow: "a mix of your favourite tracks and fresh discoveries", where listeners can adjust "the level of new discoveries you hear" ([deezer.com](https://www.deezer.com/explore/features/flow)) | The radio dials: the listener sets how much each source brings |
| Learning from skips and bans | Deezer Flow learns from "what you don't (when you skip or ban a song)" (same page) | Already in the music brain: skips rest a song for 7 or 14 days and cool an artist after three deliberate skips in a month; the radio ranks every lane through it |
| A thumb-down retires the song | Pandora's community help, "How do thumb ratings work": "Thumbs are station specific" | "Not interested" rests the song. The 30-day length is Flow's own choice; Pandora publishes no duration. Flow's rest applies everywhere, not per station |
| Discovery that is really new | TIDAL Daily Discovery: "updated daily with 10 new tracks", "we filter out familiar tracks" ([support.tidal.com](https://support.tidal.com/hc/en-us/articles/23351150845329-Daily-Discovery)) | Already in the brain's discovery shelves: familiar artists capped at a fifth, a song played twice in 12 days or an artist three times in six weeks is not a discovery |
| Say why a song was picked | Spotify's BaRT, "Explore, Exploit, and Explain: Personalizing Explainable Recommendations with Bandits" (McInerney et al., RecSys 2018; [US11301513](https://patents.google.com/patent/US11301513)) | The reason line on every radio row, and the split between YouTube Music's familiar radio and the other lanes' wider picks |
| Mixes from the listener's own co-listening | Spotify Daily Mix | Already in `MusicBrainMixes` (ported from the desktop app): clusters of artists heard together, no genre taxonomy |
| Each source's own radio | YouTube Music radio and tune chips, YouTube up next, SoundCloud related tracks, Bandcamp "you may also like" | Each one is a lane, asked as that source would ask it |
| Widening after a run of skips | Flow's code credits SoundCloud; no public SoundCloud write-up was found, so treat it as Flow's own | Already in the brain: each skip in a streak (up to 3) raises radio's novelty target by 0.06 |
| Taking turns by weight without bunching | nginx's smooth weighted round robin | `RadioBlend.mix` |
| One song, many uploads | Flow's own `SongIdentity` | One identity per song across YouTube, SoundCloud, Bandcamp and files, so radio never plays a song twice and plays its best copy |

## Speed

Measured with a JVM bench on the code before and after the radio was unified (commit 0634e2e86 has the setup: a 300-song queue, a 100-song pool, 50 new songs, a 300-song station reserve):

| Step | Before | After | Floor |
|---|---|---|---|
| Radio next batch | 1.35–1.56 ms | 23–28 µs | |
| Grow the pool | 1.63–1.74 ms | 0.26–0.35 ms | about 3 µs per song key |
| Station take batch | 1.08–1.16 ms | 38–64 µs | |
| Song key | 3.1 µs | 0.01 µs | |
| Station refill | 2 decodes, 1 encode | 1 encode | one encode is the floor: the row must be written |

The network dominates everything else: a lane's fetch is hundreds of milliseconds, which is why
lanes run in parallel and a slow one never blocks a batch.

## Known limits

- The SoundCloud and Bandcamp clients were written without a device to test against; Bandcamp's
  recommendation markup is a best guess. A lane that breaks gives nothing and the others carry
  the radio.
- Reasons are not stored, so they are gone after a restart.
- A song from your files with no YouTube copy has no YouTube up next until the first refill.
