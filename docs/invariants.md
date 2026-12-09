# Invariants

Read this first. Each line is a rule the local library depends on, the test that enforces it, and
what the user sees when it breaks. "None yet" names the session that owes the test. The reasoning
behind each rule is in `AGENTS.md` (Local library section) and `docs/decisions/`.

| Invariant | Enforced by | Symptom when broken |
| --- | --- | --- |
| A lazy-list key is entity identity, plus type and position where one identity can repeat | `LocalListKeysTest` (local library); `withStableKeys` in collections | `IllegalArgumentException` on duplicate keys; the screen crashes on scroll or search |
| A `LazyListScope` builder is only called from the list's content lambda, never from inside an item's content | Review only; Session 1 removed the last case | Rows render empty, extra rows pile up at the end, then a duplicate key crash |
| A row's position number is its list position, drawn in full | `CollectionNumbersTest`; the number column is measured for the largest number | Liked list numbering repeats (111 eleven times) |
| Duplicates are removed where the list is built, never with `distinctBy` in a composable | Review only; no fork list does it, upstream shelves still do | Rows vanish or reorder between recompositions |
| Local search never matches in composition: one flow per surface, settled, cancelled per keystroke, matched on Default over fields folded once per library | `LocalMusicSearchTest` (flow, ranking, caps, states); review for composables | Typing stutters or freezes on a big library; results lag several keys behind |
| Search results are ranked and capped in the data layer; a section always shows its full count behind See all | `LocalMusicSearchTest` | Rows reorder on each key; a common query draws thousands of rows at once |
| A local cover is decoded once per album key, at the drawn size, through Coil; nothing decodes or reads a file in composition or on the main thread | `LocalArtworkTest`, `LocalMusicLibraryTest` (shared keys); review for composables | Native heap climbs while scrolling; the same cover decoded once per track |
| Typing in the Library tab never rebuilds the screen state; the query only feeds the search flow | `LocalMediaStateTest` (query split) | Every key rebuilds every row; typing stutters |
| Album identity: (album artist, album), else (album, folder), else folder as Unknown album | `LocalIdentityTest`, `LocalMusicLibraryTest` | One album splits into many rows; album count far above reality (1079 for 6964 songs) |
| The folder is never displayed as an album or artist name | `LocalMusicLibraryTest` (missing tags, untagged folders) | Folder paths appear as album titles |
| A credit is an ordered list of names, joined only for display; a single tag is never split | `LocalIdentityTest` (credits), `LocalMusicLibraryTest` | Artist pages for "A B C" concatenations; featured artists missing from navigation |
| Normalization never reorders words or removes a comma | `LocalIdentityTest` (keys keep word order; the fuller spelling wins), `LocalMusicLibraryTest` | "Tyler, The Creator" shown as "Tyler the Creator" on some rows |
| Only an auto-generated artist channel loses its " - Topic" suffix, by classification | `LocalIdentityTest`, `LocalMusicLibraryTest` | Lyric or fan channels shown as the artist |
| Audio extensions are stripped only from filename-derived titles | `LocalIdentityTest`, `LocalMusicLibraryTest` | Titles ending in .mp3, or names with dots cut short |
| An artist shows one spelling everywhere; a pinned name changes display only and never a file | `LocalIdentityTest` (chooseLocalName), `LocalMusicLibraryTest` (pinned spelling) | One artist spelled two ways on different rows; a file renamed from a settings page |
| Every record is UNKNOWN, PARTIAL or COMPLETE, gated on title, artist and duration (null and empty are absent) | `TrackRecordTest` | "Unknown Title" rows; a channel name shown as the artist |
| A PARTIAL field renders a skeleton or em dash at final row height | Review only (`TextLineSkeleton`, device check) | Rows jump in height; placeholder text read as real data |
| No display-time string stripping | Code review (absolute rule) | Inconsistent names across surfaces |
| One observable per item id across row, mini player, full player, notification and sheet | `TrackRecordsTest` (one write, one emission) | Two surfaces show different artists for the same song |
| A surface's row set is fixed at first composition | Review only (Details sheet, device check) | The Details sheet grows from five rows to ten while open |
| Every PARTIAL record has a completion job; failed or empty fetches are never persisted as valid | `TrackRecordsTest` (pending set); completer by review | Records stay partial forever |
| Writes are monotonic by confidence | `TrackRecordTest`, `LikedRecordTest` | A good value is overwritten by a worse late arrival |
| Metadata resolves in one order: details record, embedded tag, filename (derived), fallback | `TrackDetailsTest`, `DownloadTagRepairPolicyTest`, `TagWriteFieldsTest` | Repair says 0 items while the library shows data for the same file |
| The download row only gains details: a known title, artist or length is never replaced | `DownloadDetailsKeeperTest` | A good title on the Downloads list reverts to the id or a Topic name |
| A file-name guess or a length mismatch is never written unasked | `TagWriteFieldsTest`, `TrackDetailsTest` | Wrong artist written into a file from a misleading name |
| File writes stay inside the download root, need an ownership marker or record, and are atomic | `DownloadTagRepairPolicyTest`, `DownloadRepairPlanTest` (ownership rule) | User's own rips rewritten; half-written files |
| A valid tag is never replaced by a worse value | `DownloadTagRepairPolicyTest`, `TagWriteFieldsTest` (a known tag is never ticked unasked) | Correct tags degraded by a repair run |
| Defaults work never writes a stored value or a MODE setting | `AppearanceDefaultsTest` (modes pinned, a stored value kept) | Home Display Mode reverts to the grid |
| Every Appearance and Player Appearance setting has a class (mode, presentation or player-only) | `AppearanceClassesTest` | A new look ships unclassified, and a later defaults pass moves a mode |
| A restrained default is read from `AppearanceDefaults`, so the store, the view models and first frames agree | `AppearanceDefaultsTest` (store); review for first frames | The settings screen shows one value while the app draws another, or the player flashes the old look |
| Reduced motion removes DECORATIVE motion only; the artwork morph follows Cover motion | None yet (Session 7) | Player state changes become invisible, or the morph ignores the user's choice |
| Every user-facing string lives in `values/strings.xml`, and none is left orphaned | Android lint `UnusedResources` (not run in CI) | Untranslatable text; dead strings |
| A settings search entry matches a row key on its page | None yet (Session 7) | Search finds a setting, opens the page and highlights nothing |
| Every cover reads one resolved shape (`trackCoverShape`, keyed on the video id) and clips a centre-cropped bitmap with no frame, fill or shadow | `TrackCoverShapeTest`; review for the clip | A white blob around letterboxed art; one song wearing two shapes |
| A grid wears one tile shape, from the cover shape setting | `TrackCoverShapeTest` (grid shape) | Radio tiles in mixed shapes |
| A one-line title rests with an ellipsis and only clips while a marquee pass runs | Review only (`MarqueeTitleText`) | Titles clipped mid-word |
| Local name sort ignores leading symbols, articles, case and accents | `LocalMusicEntriesTest` | Titles starting with # or "The" sorted out of place |
| A lookup's stand-in ("Unknown Title", "Unknown Artist", "Unknown Channel") is never kept as a value, and never counts as a known title | `PlaceholderTitleTest` | Liked rows stuck on "Unknown Title" with the right artwork, never asked again |
| A row with a details record never goes to the network: a like fills from its download row, then from this session's record, before any lookup | `LikedMusicTracksTest`, `DownloadRepairPlanTest` | Opening the liked list fires hundreds of requests; rate limits |
| Repair counts every tier before it writes, and a run never does more of a tier than its confirmation showed | `DownloadRepairPlanTest` (counts); review for the runner's caps | A repair rewrites or downloads more than the dialog said |
| A song's related graph is fetched once per seed id: the graph store answers first, and every caller shares the one network read in flight | Review (`MusicRelatedGraph`); `StationPoolBuilderTest` (each node read once) | The full player and Home fire the same related request again each time the player returns to the tree |
| A station never plays more than 2 songs by one artist in any 10 in a row, across batches and relaunches, unless it is a This artist station named after one artist | `StationSequencerTest` | One artist floods a Related station after a refill |
| A station never repeats a song while an unplayed one fits the window, and a repeat waits until it has left the last 10 | `StationSequencerTest` (exhausted pool) | The same song twice in a few minutes, or a station that stalls once its pool runs dry |
| Banned songs, blocked artists and anything the music brain drops never reach a station | `StationScoringTest` (exclusions) | A blocked artist plays inside a station |
| A station reads only sources that need no account, and a local-only seed never touches the network | `StationPoolBuilderTest` (local seed) | A station breaks signed out, or a local station waits on the network |
| A station refill takes the next batch from its saved reserve; the pool is gathered again only when that runs short | `StationSequencerTest` (full reserve) | Every refill re-fetches and reorders the station |
