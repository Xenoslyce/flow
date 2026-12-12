# In-place upgrade check

Bandit's brief: "Keep the current application ID and signing key so Flow Ultra installs over my
existing Flow+ with all data intact. Verify an in-place upgrade before handing it to me."

This is that check. It installs the build already on Bandit's phone on an emulator, gives it data,
installs the Flow Ultra build over it the way an update from a downloaded APK installs, and checks
nothing was lost.

## Result: passed, Dec 12 (fork CI run 180)

Build 179 (Flow Ultra at `243855e95`, versionCode 179) over build 176 (omega at `f784e585f`, the one
on Bandit's phone), on an API 34 emulator:

| Check | Result |
|---|---|
| Same package (`io.github.aedev.flow.nightly.pr`) | yes |
| Same signing certificate | yes |
| versionCode goes up (176 to 179) | yes |
| Android installed it as an update, first install time kept | yes |
| App running after it opened (looked for every 5 seconds) | 176: 4 of 4 looks, 179: 5 of 5 |
| Crashes or database errors in the log | none |
| Database after the update | version 35, Room identity hash matches 179's schema |
| Made-up playlist, video, playlist entry and watch history row | all kept, unchanged |
| Tables with fewer rows than before | none |
| A setting turned on before the update (video loop) | still on |
| The app's 19 files (databases, settings, the rest) | all 19 still there |

The first try, run 179, found the same: every row, setting and file kept. It also found the app
not running 25 seconds after it opened, with no crash in the log. That version of the check opened
the app the moment the install finished and looked only once, and it didn't keep the system's log
of why. Run 180 checked the same two APKs again, waiting 5 seconds after the install for the
system's own after-update broadcast, and looking every 5 seconds; the app was up at every look. So
run 179's miss is most likely the check opening the app while Android was still finishing the
update, though without that run's log it can't be proven.

What it doesn't cover:

- **Sign-ins.** They are sealed with the Android Keystore of the phone that made them, so the check
  can't make any up. An update doesn't touch the Keystore or the app's files, which is what keeps
  them on a real phone.
- **Bandit's phone itself.** The emulator runs Android 14 (API 34); Bandit's phone runs Android 17.
  What decides whether an update keeps data (same package, same key, higher versionCode, no
  destructive database migration) is the same on both.
- **Data from older builds than 176.** Every fork build since the Room 35 change has the same
  database schema, so an older build's data takes the same path as long as it is on version 35.

## Running it

On fork CI, with the APK of the build on the phone in an earlier run (artifacts are kept 5 days):

```
gh api -X POST repos/Xenoslyce/flow/actions/workflows/fork-sync.yml/dispatches -f ref=ultra \
  -f 'inputs[branch]=ultra' -F 'inputs[upstream]=false' -F 'inputs[apk]=true' \
  -f 'inputs[upgrade_from_run]=<run id of the build on the phone>'
```

`apk=true` builds this commit's APK and checks it. To check an APK another run already built,
without building one, pass `apk=false` and `inputs[upgrade_to_run]=<that run's id>`.

On a computer with one emulator running a google_apis image (adb has to run as root):

```
scripts/ultra/upgrade.sh OLD.apk NEW.apk
```

The report lands in `build/ultra-bench/upgrade.md` (`build/ultra-upgrade/` on CI, also in the job
summary). Exit status 0 is passed, 1 is a failed check, 2 is "neither build stayed open on this
emulator", which settles nothing about the update.

## How it works

`scripts/ultra/upgrade.sh`:

1. Reads both APKs with `aapt2` and `apksigner`: package name, versionCode, signing certificates.
2. Installs the earlier APK and opens it for 20 seconds, so it makes its own database and settings
   files, then stops it.
3. Pulls the database, adds made-up rows to it with `scripts/ultra/upgrade_data.py` (a playlist
   holding one video, that video's row, and a watch history entry), and pushes it back into the
   app's own file, which keeps the file's owner and SELinux label. Does the same for the player
   settings file, turning on video loop.
4. Installs the new APK with `adb install -r`, as an update, and opens it for 25 seconds.
5. Pulls the files again and compares: the made-up rows, the row counts of every table, the
   database version and Room's identity hash against the new build's schema, the setting, and the
   list of the app's files.

The emulator start is `.github/scripts/start-emulator.sh`, the same as the bench job's.
