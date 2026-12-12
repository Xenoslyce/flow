# Room version 36, prepared and held

This branch (`room36-draft`) holds the database version the fork will need when upstream's next
release is merged. It is not merged into `ultra`, `omega` or `bandit`, and it waits for two things:
upstream's next release, to see which version 36 upstream ships, and Bandit's yes.

## Why there has to be a version 36

Two builds both call their database version 35, with different tables:

| | `playlists.customCover` | `music_station`, `music_station_feedback` |
|---|---|---|
| This fork's 35 | no | yes |
| Upstream's 35 (main at `1ee128fc8`) | yes | no |

Every other table is the same in both exported `35.json` files. Room reads the version number and
nothing else, so a merged build can't stay at 35: a phone with either 35 would open with a table
missing and Room would refuse it. Version 36 has both halves.

## What the branch changes

- `PlaylistEntity` gains upstream's `customCover` column, with upstream's own comment.
- `AppDatabase` goes to version 36.
- `Migration35To36` adds whichever half the file lacks: the cover column when `playlists` has
  none, and the two station tables and their index with `IF NOT EXISTS`. It keeps every row. It is
  added to `MIGRATIONS`, so a version 34 file takes the existing 34 to 35 step first.
- `Migration35To36Test` builds this fork's 35, upstream's 35 and this fork's 34 from their exported
  schemas, opens each with the app's own database, and checks the rows. Room checks every table
  against version 36 as it opens, so a wrong column fails the test.

Upstream's code that uses the cover (choosing one, keeping it on a replace, leaving a file on this
device out of a backup) comes with the merge itself; this branch adds only the column, so its
builds behave as before.

## Before it lands

1. Read upstream's release. If it ships its own version 36 or later, this becomes one past theirs,
   and the upgrade grows whatever they added.
2. `36.json` is committed, taken from fork CI run 177's "Print new Room schemas" step, where the
   unit tests, `Migration35To36Test` among them, passed. Against 35 it differs only by the version,
   the identity hash and the `customCover` column, and its `playlists` table matches upstream's 35
   exactly. If step 1 changes the version, take the new file from that branch's run instead.
3. Bandit confirms.

A build at 36 can't be replaced by one at 35: Room won't open a newer file, and the app doesn't
wipe it. So once this lands, any build installed over it has to be 36 or later. JSON backups are
not affected; Gson ignores a field it doesn't know, both ways.
