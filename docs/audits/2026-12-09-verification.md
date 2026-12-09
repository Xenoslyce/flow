# Parts 16 to 18: tests, verification and staging

OMEGA Parts 16, 17 and 18, on `omega`. Nothing here was measured on a phone. Every claim below rests
on the code, a unit test or a CI run, named in its row. Anything that needs the phone says DEVICE
PENDING and lists what to look at. The session audits beside this file hold the detail.

## Part 16: the required pure tests

| Case | Test |
| --- | --- |
| Album identity: album artist present, absent with album, no album, one name in two folders | `LocalIdentityTest` (the first four album tests), `LocalMusicLibraryTest` |
| A compilation with per-track artists | `LocalMusicLibraryTest`: a compilation groups under its album artist and keeps each track artist |
| Artist identity: two spellings, a comma name, an "and" name, a Topic channel, a fan channel | `LocalIdentityTest` |
| Resolution order, a weaker value never overwriting a surer one, out of order arrival | `TrackRecordTest`, `TrackDetailsTest` |
| Record states with null and empty both absent | `TrackRecordTest`: null and empty both count as absent |
| "Yazida - Topic" never in the artist slot at any state | `TrackRecordTest`: the observed song never shows the Topic channel |
| A channel value cannot overwrite an authoritative one | `TrackRecordTest` |
| Keys: no display text, stable across renames, unique on shared identity | `LocalListKeysTest` |
| Position index equals list position | `CollectionNumbersTest` |
| Sorting: punctuation, articles, diacritics, non-Latin | `LocalIdentityTest`; the non-Latin case was added in this pass |
| Extensions stripped only on file-name titles | `LocalIdentityTest` |
| Setting classifier: no setting without a class, no MODE default moved | `AppearanceClassesTest`, `AppearanceDefaultsTest` |
| Motion classes: the morph does not read the global motion scheme | `ArtworkMorphSpecTest`, added in this pass |

## Part 17: verification

PASS means the code or a test shows it. Where a PASS also has a phone check, both are listed.

### Search

- **No crash on one character, an artist across albums, thousands of matches.** PASS in code: one
  path, ranked and capped off the main thread, with distinct keys (`LocalMusicSearchTest`,
  `LocalListKeysTest`). The duplicate key crash FreeBuff shipped is gone (Session 1).
- **Timings against baseline.** DEVICE PENDING. No timing was taken. The five cases are listed in
  `2026-12-09-search.md`.

### Albums and artists

- **The six #RICHAXXHAITIAN rows collapse to one.** PASS in code: a guest credit no longer starts an
  album, the album key is the album artist and album (`LocalIdentityTest`). DEVICE PENDING: the
  counts. Before: 1079 albums for 6964 songs. After: not read. A count that rose has to be reported.
- **Two albums sharing a name stay apart, folder case included.** PASS (`LocalIdentityTest`).
- **Compilation: one album, per-track artists, existing separator.** PASS (`LocalMusicLibraryTest`).
- **"Tyler, The Creator" keeps its comma and one spelling.** PASS in code (`LocalIdentityTest`: a
  comma name keeps its word order; the spelling with punctuation wins). DEVICE PENDING on the phone.

### Keys

- **Every list in the Session 1 table has a stable key and index source.** PASS, table in
  `2026-12-09-keys.md`. DEVICE PENDING: fling the Artists, Albums and Genres pages end to end.

### Liked music

- **No repeated numbers.** PASS: the "111" was a 32dp number column cutting four digits, fixed with
  a measured width (`CollectionNumbersTest`).
- **No "Unknown Title" beside artwork, no " - Topic" anywhere.** PASS in code: a bone while lookups
  run, "Unknown Title" only once they settle, never stored as a title (`PlaceholderTitleTest`,
  `TrackRecordTest`). DEVICE PENDING on the phone.
- **The with-record and unknown split.** DEVICE PENDING. The counts come from the phone.
- **No network during a repair of files that all have records.** PASS: the check is local only and
  a filled row costs no request (`DownloadRepairPlanTest` counts requests).

### Repair

- **bBmsRbjO22s before and after, on every surface, with no raw id.** DEVICE PENDING.
- **A third-party player on that file.** DEVICE PENDING. No conclusion about the writer is drawn.
- **20 known untagged files: the four counts, all tagged, cancel leaves no half file, no valid tag
  degraded, this file found.** DEVICE PENDING. In code: atomic write by rename, a tag the file has is
  kept unless ticked (`DownloadTagRepairPolicyTest`, `TagWriteFieldsTest`). A zero count on the
  phone is a FAIL.

### Radio and stations

- **Radio picker: one shape in both Flow Next states, selection explained, search in place, types
  separated.** PASS in code (`RadioBuilderPageTest`, `TrackCoverShapeTest`). The pill shows Artists
  and Songs only, because the payload carries nothing else. DEVICE PENDING on the phone.
- **A station from an artist seed fills a batch at each hop, offline, with the graph unavailable and
  from a local-only seed.** PASS on fixtures (`StationPoolBuilderTest`, `StationSequencerTest`,
  `StationScoringTest`). Pool size per hop on real data: DEVICE PENDING.

### Shape and design

- **Art fills the cover, no background, same with Flow Next on and off, on every 7.6 surface.** PASS
  in code: one resolver and one clip, the frame that drew the white patch deleted. DEVICE PENDING.
- **Four states per surface.** Reported in `2026-12-09-design.md` 7.15, with the gaps and the
  shared component that would fill each. Gaps remain on the songs list, artist detail and covers.
- **Token audit: no primitive at a call site, no literal `.dp`, `.sp` or `Color(0x` outside a token
  file.** FAIL. About 2,770 `.dp` literals in `ui/screens` and `ui/components` (396 off the 4dp
  grid), 17 `.sp` and one `Color(0x`. Almost all are in upstream files. A sweep was out of scope.
- **Two accents, no third.** PASS: content takes the theme's primary, player controls the control
  scheme's. The split is upstream's design, left as is.
- **Title ellipsis, label restored, no overlay on Music, punctuation-insensitive sort.** PASS in
  code. DEVICE PENDING: the FLOW+ header and the ellipsis on screen.

### Defaults

- **A fresh install matches 8.3; odd settings stay; no MODE key moved.** PASS
  (`AppearanceDefaultsTest`, `AppearanceClassesTest`).
- **The morph animates identically and looks unchanged.** PASS for the spec (`ArtworkMorphSpecTest`).
  The look is DEVICE PENDING.

### Records on screen

- **Cold open of the reported song: artist at first paint, seconds to "Yazida", no "Yazida - Topic"
  on any surface, screenshot after hydration.** DEVICE PENDING.
- **Details sheet rows identical at first composition and after hydration.** PASS in code: the row
  set depends only on the subject; a loading value draws a bone in its row. DEVICE PENDING: height.
- **Mini player, full player, notification and list row show one value in one frame.** PASS in
  code: all four read `TrackRecords` and one write publishes one map. DEVICE PENDING on screen.

### Performance

- **Frame timings and peak heap per list.** DEVICE PENDING. The baseline (native heap 146 MB after a
  full Songs scroll) is in `2026-12-09-performance.md`.

### What was measured and what was not

Measured, in CI: the unit tests, Spotless, the APK build, the music benchmark (identical before and
after the station work) and the neuro benchmark floors (held). Not measured: anything on a phone, so
no timing, heap, frame or count claim is made anywhere in these audits.

## Part 18: staging and checks

The spec asked for one uncommitted stage in thirteen steps. Bandit asked for a commit per session on
`omega`, so each step landed as its own commits in the same order, with the queue report as step 12.

| Check | Result |
| --- | --- |
| ktlint (`spotlessCheck` in CI) | PASS |
| `:app:testGithubDebugUnitTest` | PASS, which also compiles the github debug sources |
| `:app:compileFossDebugKotlin` | not run. Fork CI builds the github flavour only. No foss source changed on this branch |
| `assembleGithubDebug` | CI builds `assembleGithubNightly` instead, the build Bandit installs. PASS |
| `graphify update` | not run. There is no `graphify-out` in this repo and no graphify tool here |
| `.github/nightly-notes/2026-12-09-omega.md` and `nightly_notes.py --check` | PASS. FreeBuff's four notes are folded into it |

## Session 0 findings closed in this pass

- **F-0.5** FreeBuff's four nightly notes are folded into one, and claims that were no longer true
  are gone.
- **F-0.6** The repair row and the Artist names row take their search entries' keys and strings.
- **F-0.7** `MusicBrainRanker`, `LocalMediaScreen`, `TagRepairScreen`, `FlowApp` and
  `PlaylistDetailViewModel` are back under their ceilings. Still over, and over before this branch:
  `MusicBrainEngine` (693 to 862), `Media3MusicService` (2204 to 2594), `EnhancedMusicPlayerManager`
  (1612 to 1733) and `MusicPlayerViewModel` (687 to 783). Splitting those hubs is its own change.
- The orphan strings from Session 0 are deleted, with one unused header from Session 4.

## Part 20: follow-ups, reported and not built

- **Local songs in History and the recap.** A local play keeps its resume point in history (marked
  `isLocal`), but the music brain skips local ids, so local plays never reach the recap, Quick Picks
  or the mixes. Letting them in needs a stable local key for the brain (the album and artist
  identity from Session 4 would do) and a decision on whether the recap should mix files with
  streams. Bandit's call.
- **DSP and equalizer parity between local and online audio.** Not audited on this branch.
- **Content accent against player accent.** 7.9 found two accents and no third. The split is
  upstream's: the player tints from the artwork on purpose.
- **The details record as the one canonical store for online and local songs.** Today the download
  row is canonical for downloads and `TrackRecords` holds online songs in memory. One store for both
  means a new Room table (a schema change) and moving the fields likes copy today. Worth it only if
  the in-memory store keeps losing answers between launches, which the phone would show.
- **Now playing holding only an id.** The notification and media session build their metadata when
  the item is made, synchronously, so an id alone would show a blank first frame there.
  `SessionTrackRecord` already refreshes them from the record, so keeping values and feeding them
  from the record costs nothing more.
- **Writing partial records to disk.** Partials stay in memory now, and the download row only takes
  answers that are sure. That is the right default: a partial on disk is how "Unknown Title" got
  saved as a title before.
- **A channel class field on the record.** The classifier is a suffix check and costs nothing per
  resolve. Storing it would need a schema change for no gain.
- **A manual artist edit on one song.** The Artist names page pins a spelling for an artist. A
  per-song edit would write the download row's artist and offer Write tags to file for the file
  itself. It would be a new screen, so it was left out.
- **Missing states per surface.** The table in `2026-12-09-design.md` 7.15 names each gap and the
  shared component (`FlowEmptyState`, `FlowErrorState`, `FlowLoadingIndicator`) that fills it.
