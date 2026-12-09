# Session 9: liked music at scale, and the repair pass

OMEGA Part 13, on `omega`. Everything here comes from reading the code and the unit tests. The
20-file repair run and every on-phone count are listed under DEVICE PENDING at the end.

## 9.1 The liked path

- **Source.** `LikedVideosRepository`, a Preferences DataStore that keeps each like as one JSON
  string. `getLikedMusicFlow()` filters `getAllLikedVideos()` to `isMusic`.
- **Materialised, not paged.** The whole list is decoded on every change and handed to the screen
  as one `List`. The lazy list only composes what is on screen. Paging would need the likes moved
  into Room, which is a schema change, so it was not done (see Session 6's 6.8 note).
- **Item count.** Every music like, with no cap. The screen numbers rows by list position
  (`CollectionNumbers`, Session 1).
- **Per row.** `MusicCollectionViewModel.observeLiked` combines three stores, all local:
  1. the like itself (`LikedVideoInfo.toMusicTrack()`)
  2. the music favorites, which win when they carry a real title
  3. the song's download row, through `DownloadManager.downloadedTracks`, which fills only what
     the first two lack (`likedMusicTracks`, `MusicTrack.filledFrom`)

  What is still missing after that is completed for visible rows only, by Session 2's
  `TrackRecordCompleter` (20 ids per queue request, 2 watch-page fallbacks, 15 s timeout, backoff,
  then settle). Nothing resolves rows the viewer is not looking at.

## 9.2 Rows 621 onward and the repeating 111

Both were fixed by Sessions 1 and 2 and are not re-fixed here. The 111 was the fixed 32 dp number
column clipping four digits (Session 1, `CollectionNumbersTest`). The "Unknown Title" rows with
correct artwork were unresolved records drawn as if known (Session 2, record states). 9.3 found a
second, persisted cause of the same symptom, fixed below.

## 9.3 Where "Unknown Title" was stored as a real title

`VideoSummaryMapper` writes the stand-in `title ?: "Unknown Title"` when a watch page has no title.
Two writers then stored that stand-in on the like as if it were the song's name:

- `MusicCollectionViewModel.enrichMissingLikes`, a sweep FreeBuff added that walked **every** like
  without a channel id, in batches of 100 with 5 fallbacks each, every time the liked list opened.
  It is removed (9.5).
- `PlaylistDetailViewModel.completeLikeDetails`, the video liked list's bounded completion (up to
  its stub limit, once per id per screen). Left in place, now harmless.

`isKnownTitle` then treated the stored stand-in as known, so the row never asked again.

The fix is in the values, not the writers:

- `PLACEHOLDER_TITLE`, `PLACEHOLDER_ARTIST` and `PLACEHOLDER_CHANNEL` are named once, and
  `VideoSummaryMapper` uses them (same text as before).
- `isKnownTitle` rejects blank, the song's own id and the title stand-in. `isKnownArtist` rejects the
  artist and channel stand-ins and "- Topic" names.
- Both `withDetailsOf` overloads copy only known values, so a failed lookup leaves the like exactly
  as it was (`PlaceholderTitleTest`). `keepingDetailsOf` ignores stand-ins, so a sync or restore
  cannot bring one back. `TrackRecord.of` drops stand-in artists.

Rows already stored with the stand-in now read as untitled, so the completer resolves them when
seen, and the repair page counts them as **Liked songs without a title**. The phone's count is
DEVICE PENDING.

## 9.4 No network for a row that has a details record

- On the liked list, a downloaded song takes its title, artist and length from its download row
  before anything else runs (`LikedMusicTracksTest`).
- The repair check is local only. It no longer calls the metadata enricher while inspecting rows
  (`inspect(row, lookUp = false)`), so checking costs no requests however often it is run.
- In the repair plan, an untitled like is first filled from its download row, then from a record
  this session already holds (`TrackRecords`), at no cost (`likesFilledFromRows`).

## 9.5 Batch resolution only for rows with no record

`idsToLookUp` takes only likes the rows and records could not fill, plus download rows with no real
title. A row with a valid title is never asked again, whatever else it lacks, and
`recovered_` listings are never asked (`DownloadRepairPlanTest`).

- **Concurrency.** One call at a time. Each call is one queue request for up to 20 ids plus at
  most 2 watch pages in parallel (`TrackDetailsLookup`, shared with the completer), so at most 3
  requests in flight.
- **Timeout.** 15 s per request.
- **Backoff.** A call that learns nothing waits 30 s, then 120 s. A third empty call in a row ends
  the tier, and the ids left count as unanswered.
- **Cancellation.** Checked before each call and between files. Cancelling keeps what was written.
- **Cost shown first.** `TrackDetailsLookup.requestsFor(n)` is the worst case, shown on the page
  and in the confirmation before anything runs.

## 9.6 and 9.7 Tiers, one action, one confirmation

The check (`DownloadRepairPlanner.plan`) counts four tiers, cheapest first:

| Tier | What it does | Cost |
| --- | --- | --- |
| Free | Records owned files that have no record (the Downloads page's own recovery scan), and fills untitled likes from their row or record | No requests |
| Look up | Asks YouTube Music about ids with no title anywhere | At most `requestsFor(n)` requests, shown |
| Write tags | Writes missing tags to finished downloads, through the atomic path (9.12) | Local writes, capped at 200 files |
| Download again | Fetches a finished download whose file is gone, or has no tags and will not open | Opt-in only. Shows the count, the bytes and the time at 1 MB/s. Replaces the file's bytes only |

One button, **Review and repair**, opens one confirmation with a line per tier and its count. The
Download again line is a checkbox, unticked by default, and only shown when something is broken. A
run never does more of a tier than the confirmation showed (`RepairChoice` carries the counts to
the worker). The Write tags tier may also tag downloads the lookup just named, still within the
200-file cap. Nothing refetches in the background; the hidden liked sweep is gone.

The free tier runs the Downloads page's recovery scan. Besides recording Flow's files, that scan
lists files with no video id as `recovered_` rows, exactly as opening Downloads already does.
Those rows are listings only: the repair never counts, tags or looks them up.

## 9.8 Why bBmsRbjO22s was found by the library and not by the repair scan

FreeBuff's scan counted only Room download rows. That file had no row under its video id in that
install (a `recovered_<hash>` row would also have been excluded by the prefix filter, which comes
to the same thing). The library, the folder browser and the details sheet read the file itself.
**Cause: no download record for this path.** It was counted nowhere because nothing listed the
marked files in the download folders. The check now does (9.9).

## 9.9 One inventory, with the gaps visible

The check walks the download folders (two levels deep), adds what the media index lists under them
on Android 10 and up, and reads each file's tags once. The page shows the counts side by side,
under **What Flow found**:

- Download records
- Files with Flow's mark
- Files a record names
- Flow's files with no record (what the free tier records)
- Records whose file is gone
- Other files in the folders, left alone
- Liked songs without a title

They overlap on purpose. A gap between records and marked files is the 9.8 case, now visible.

## 9.10 Icons

The inert count rows and the Check action shared one icon, so the counts looked tappable. Count
rows now have no icon (`info` rows in the settings DSL), and every action is a real button: Check,
Review and repair, Cancel, Check again.

## 9.11 The ownership rule, in the confirmation

A file may be written when Flow has a download record for it, **or** it was found inside a
download folder and carries Flow's mark, **or** it is audio whose comment links to a video id
(older downloads made before Flow marked its files). Anything else in those folders is left alone
(`FoundRepairFile.isOwned`, `DownloadRepairPlanTest`). The confirmation states this in plain words.

Interpretation of OMEGA 2.11: the folder walk only looks inside the download roots, but a record
counts as Flow's own word even when its path is outside them, as with a picked download folder.
That matches what the existing per-song repair already did.

## 9.12 Atomic writes

Unchanged from Session 3 and kept: a tagged copy in the same folder, read back and played through,
then one rename over the original. A container Flow cannot tag gets a sidecar instead. A process
killed before the rename leaves the original untouched and a stray copy, which the next write of
that file replaces. The dry run (debug only) does everything but the rename and deletes the copy.

## 9.13 Six states

`RepairPhase`: idle (with a check error state), scanning, nothing to repair, found, running, and
finished. Finished has cancelled, stopped and dry-run variants, a per-tier result, and a file list
with failures first, up to 40 files.

## 9.14 Entry points

- Per song: the existing "Write tags to file" sheet.
- Settings, Local media: the existing repair row.
- The local library's empty music list: a **Check downloads** action.
- The library's music tab: a dismissible banner when the index finds Flow downloads with no artist
  of their own (matched by file name and size, the way the lists join downloads). Dismissing stores
  the count it showed and hides the banner until more turn up (`untaggedDownloadCount`,
  `LocalMusicEntriesTest`).

## 9.15 Invalidation and the worker

- **Per id.** Each write tells the media index about that one file. Its modified time changes, the
  library's change listener reloads the MediaStore listing, and `LocalEmbeddedTags` re-reads only
  the files whose stamp changed (it also reads sidecars). There is no full rescan.
- **Bounded.** One unique WorkManager job, replaced by the newest choice. Caps come from the
  confirmation; tagging stops at 200 files.
- **Foreground and cancellable.** A data-sync foreground notification on the downloads channel
  shows the tier and progress, with a Cancel action. The page's Cancel does the same.
- **Wake lock.** The app takes none. WorkManager holds its own while the job runs, as for any job.
- **Process death.** WorkManager reruns the job with the same caps. It plans again first, so work
  already done is not counted again.
- **Dry run.** A debug-only option in the confirmation. Release builds ignore the flag.

## 9.16 DEVICE PENDING

- The 20-file repair test (Part 15): 20 known files, check, confirm, then verify each file's tags,
  the library rows and the scrobble names.
- The phone's counts: liked songs without a title, records, marked files, and the gap between them.
- bBmsRbjO22s shows as one of Flow's files with no record, and is recorded by the free tier.
- The banner appears on the music tab with untagged downloads, and stays hidden after Dismiss.
- The notification's Cancel stops a run between files.

## Tests added

`PlaceholderTitleTest`, `DownloadRepairPlanTest` (fills, lookups, ownership, estimates, request
counts, file list), and new cases in `LikedMusicTracksTest` and `LocalMusicEntriesTest`.
