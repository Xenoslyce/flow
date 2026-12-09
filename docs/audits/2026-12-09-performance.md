# Session 6: performance on a big library

OMEGA Part 10, on `omega`. Everything here comes from reading the code and the unit tests. The
numbers that prove it need the phone and the 6964 song library, and are listed under DEVICE
PENDING at the end.

## 6.1 Every artwork decode site, before this session

| Site | What it reads | Where it runs | Size and config |
| --- | --- | --- | --- |
| `MediaStoreThumbnailFetcher` (Coil, every local song row) | Picked cover, then the embedded picture (MediaMetadataRetriever), then `LocalCovers`, then `loadThumbnail` | `PerformanceDispatcher.mediaRetriever` (IO, 2 at a time) | Fixed 512 px for a 48 dp row and the player alike, software ARGB_8888 from `BitmapFactory`, so the pixels sit on the native heap |
| `MediaStoreArtworkBitmapLoader` | The same chain for the player notification and media session | Its own single thread executor | Media3's requested size |
| `MediaRetrieverDecoderFactory` | Video frames for video rows | Coil's decoder dispatcher | Coil's requested size |
| `LocalCovers.shrunk`, `CoverArtClient` | Re-encode a found or downloaded cover before saving it | IO | Once per save |
| `LocalEmbeddedTags`, `DownloadTagReader`, `DownloadRecoveryScanner`, `DownloadTagWrite` | MediaMetadataRetriever for tags, not pixels | IO or WorkManager | No bitmaps |

No composable, row or `remember` block calls MediaMetadataRetriever, `BitmapFactory` or reads a
file. The cost was the key: Coil keyed each cover by the song's URI, so a 12 track album decoded
the same picture 12 times, each at 512 px into a software bitmap. That is ground truth 1.7 (native
heap at 146 MB against a 147 MB Java heap).

## 6.2 and 6.3 One decode per album, at the drawn size

- **Model.** `LocalArtwork(key, uris)`. Songs on a tagged album share one, keyed `album:` plus the
  album key, built once per library in `LocalMusicLibrary.fromSongs`. A song MediaStore filed under
  its folder's name (untagged) keeps its own, keyed `song:` plus its id, so #807 does not come back.
  Album, artist and song rows and the Library tab's rows all draw `artwork`.
- **Keyer and fetcher.** `LocalArtworkKeyer` makes the memory cache key `local-art:` plus that key.
  `LocalArtworkFetcher` runs on the retriever dispatcher, looks in up to 4 of the album's songs in
  album order, and takes the first cover whose short side reaches the drawn size (read from its
  header only), else the biggest. A cover picked in Flow still beats the file's own picture. On a
  tagged album the rows show the album's cover, so a cover picked for one track alone shows in the
  player but not on its row (known, left as is).
- **Decode.** The fetcher hands Coil the encoded bytes, so Coil's decoder samples at the drawn
  size and makes a hardware bitmap where the request allows it, which keeps the pixels off the
  native heap. Palette requests already turn hardware off.
- **Config.** Memory cache is 10% of the heap (unchanged). Dimension cap is the screen's shorter
  side, the largest a cover is drawn (the player). Low-RAM phones decode at RGB 565 (unchanged
  loader setting). A bitmap in the cache at least the size asked for satisfies a smaller request,
  so the list and the player can share one.
- **Misses.** An album with no cover is remembered for the process (512 entries), so scrolling past
  it never opens files again. Picking or removing a cover clears that memo and every `local-art:`
  entry.
- **Song URIs.** Anything still loading a bare song URI (the player, the queue) is now sized to the
  drawn size capped at the screen, not a fixed 512 px.

## 6.4 Main thread

Nothing decodes or reads a file in composition. Two main-thread costs were found and moved:

- **Library tab typing.** Each keystroke rebuilt the whole screen state on Default and built the
  music rows twice. The music query is now split out of the built selection, so typing only feeds
  the off-thread search flow from Session 5. The screen joins the query back in with one copy.
  The unfiltered row count is counted, not built.
- **Tapping a song.** Every tap mapped the whole list to player tracks on the main thread,
  re-parsing every title (6964 on the Songs view). Each song now makes its track once, from the
  title it already parsed, so a tap only collects them.

## 6.5 Stable models

`@Immutable` on `LocalSong`, `LocalArtist`, `LocalAlbum`, `LocalGenre`, `LocalFolder`,
`LocalArtwork`, `LocalMusicEntry`, `LocalMusicSearchResults` and `LocalSearchState`. Their
`equals` is the data class one, which checks identity first, and the library hands out the same
instances until it is rebuilt, so a skip check never walks a list. Derived fields (title, keys,
artwork, track) are lazy and computed once per instance.

## 6.6 Lambdas and parameters

The app builds with Kotlin 2.4 and strong skipping on, so row lambdas are remembered by the
compiler and unstable parameters (the `List` arguments) compare by identity. The lists come from
state and keep their identity between frames, so rows skip. No `stateIn` in these screens uses
`Eagerly`; they share with `WhileSubscribed`. Nothing here needed `derivedStateOf`: the values read
in the screens are already the settled outputs of flows.

## 6.7 Item sizes

Lazy lists have no fixed item size to declare. Every local row draws a fixed size thumbnail and a
one line title, so row heights do not change once measured, and every list passes a `contentType`
so rows of one kind reuse each other's nodes.

## 6.8 Paging through Room: a decision for Bandit

The library is not in Room. It is MediaStore plus a JSON tag cache, held in memory as light models
(no bitmaps), and the lists only compose the rows on screen. Paging it through Room would mean a
new table mirroring about 7k rows, a migration and a sync job, which is a schema change and needs
Bandit's yes. With art keyed per album and nothing materialised with pixels, I'd measure first
(below) and only page if the heap still climbs.

## 6.9 DEVICE PENDING

| Change | Measure on the phone |
| --- | --- |
| Album keyed art, drawn size decode | Native heap after scrolling Songs top to bottom (before: 146 MB) |
| Same | Scroll frame times on Songs and Albums (Profile GPU rendering or `dumpsys gfxinfo`) |
| Miss memo | Scroll past albums without art: no repeated file reads in the retriever |
| Query split out of the state | Typing latency in the Library tab's Music search |
| Track made once | Time from tapping a song on Songs to playback starting |
| Hardware bitmaps | Covers still show in the player and the palette still colours it |
