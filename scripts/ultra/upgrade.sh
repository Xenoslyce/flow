#!/usr/bin/env bash
# The in-place upgrade check (docs/flow-ultra.md): a new build installs over an earlier one, as an update,
# and the earlier one's data is still there. On the one connected emulator, which must let adb run as root
# (a google_apis image does):
#
#   scripts/ultra/upgrade.sh OLD_APK NEW_APK [OUT_DIR]
#
# 1. Before anything is installed: both APKs have the same package name and the same signing certificate,
#    and the new versionCode is higher. Android refuses an update that fails any of these.
# 2. Installs OLD_APK and opens it, so it makes its own files, then closes it.
# 3. Adds made-up data through the app's own files (scripts/ultra/upgrade_data.py): a playlist holding one
#    video, that video in the watch history, and one setting (video loop) turned on.
# 4. Installs NEW_APK as an update (adb install -r), checks Android kept the first install time, opens it and
#    checks it starts without a crash or a database error, and is still running when the earlier one was.
# 5. Checks the made-up data is unchanged, no database or settings file was lost, and the database is at the
#    new build's schema version with Room's identity hash for it.
#
# Sign-ins can't be made up here (they live in the Android Keystore of the phone that made them), so this
# checks the files that hold everything else. The results land in OUT_DIR/upgrade.md (build/ultra-bench by
# default) and are printed, with what the system logged about the app when it wasn't running. The exit
# status is 0 when every check passed, 1 when one failed, and 2 when neither build stayed open on the
# emulator, so whether the new one runs wasn't settled.
set -euo pipefail
old_apk=$(realpath "$1")
new_apk=$(realpath "$2")
cd "$(git rev-parse --show-toplevel)"
out=${3:-build/ultra-bench}
mkdir -p "$out"
out=$(realpath "$out")
report="$out/upgrade.md"
work=$(mktemp -d)
here=scripts/ultra
schema_dir=app/schemas/io.github.aedev.flow.data.local.AppDatabase
schema="$schema_dir/$(ls "$schema_dir" | sort -n | tail -n 1)"

data() { python3 -I "$here/upgrade_data.py" "$@"; }
json() { python3 -I -c 'import json, sys; print(eval(sys.argv[2], {"v": json.load(open(sys.argv[1]))}))' "$@"; }

build_tools=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -n 1)
aapt2="$build_tools/aapt2"
apksigner="$build_tools/apksigner"

failures=()
fail() { failures+=("$1"); echo "FAILED: $1"; }

# --- 1. The two APKs ---------------------------------------------------------------------------------
package_of() { "$aapt2" dump packagename "$1"; }
code_of() { "$aapt2" dump badging "$1" | sed -n "s/^package: .*versionCode='\([0-9]*\)'.*/\1/p"; }
name_of() { "$aapt2" dump badging "$1" | sed -n "s/^package: .*versionName='\([^']*\)'.*/\1/p"; }
certs_of() { { "$apksigner" verify --print-certs "$1" || true; } | sed -n 's/.*certificate SHA-256 digest: //p' | sort; }

pkg=$(package_of "$new_apk")
old_pkg=$(package_of "$old_apk")
old_code=$(code_of "$old_apk")
new_code=$(code_of "$new_apk")
old_certs=$(certs_of "$old_apk")
new_certs=$(certs_of "$new_apk")
[ "$pkg" = "$old_pkg" ] || fail "the package names differ ($old_pkg, $pkg)"
[ -n "$new_certs" ] && [ "$old_certs" = "$new_certs" ] || fail "the APKs are signed with different certificates"
[ "$new_code" -gt "$old_code" ] || fail "the new versionCode ($new_code) is not higher than the old one ($old_code)"
same_key=$([ "$old_certs" = "$new_certs" ] && echo yes || echo no)

# --- 2. The earlier build, opened once ----------------------------------------------------------------
adb wait-for-device
adb root >/dev/null
sleep 3
adb wait-for-device
[ "$(adb shell id -u | tr -d '\r')" = 0 ] || { echo "adb can't run as root on this device" >&2; exit 1; }
sdk=$(adb shell getprop ro.build.version.sdk | tr -d '\r')

app_dir="/data/data/$pkg"
db_dir="$app_dir/databases"
db="$db_dir/flow_database"
prefs="$app_dir/files/datastore/player_preferences.preferences_pb"

on_device() { adb shell "$1" | tr -d '\r'; }
exists() { [ "$(on_device "[ -e '$1' ] && echo yes || echo no")" = yes ]; }
package_field() { on_device "dumpsys package $pkg" | sed -n "s/^ *$1=//p" | head -n 1; }
# Opens the app from its launcher entry and looks for its process every 5 seconds for [1] seconds. Prints
# how many of those looks found it, out of how many; the log since it was last cleared goes to [2].
open_app() {
  local seconds=$1 log=$2 seen=0 looks=0
  adb shell wm dismiss-keyguard >/dev/null 2>&1 || true
  adb shell monkey -p "$pkg" -c android.intent.category.LAUNCHER 1 > "$log.monkey" 2>&1 || true
  while [ "$looks" -lt $((seconds / 5)) ]; do
    sleep 5
    looks=$((looks + 1))
    [ -z "$(on_device "pidof $pkg" || true)" ] || seen=$((seen + 1))
  done
  adb logcat -d -b main -b system -b crash -b events > "$log" 2>/dev/null || true
  echo "$seen/$looks"
}
# What the system said about the app while it was open: its own lines, crashes, and the activity manager's.
app_story() {
  grep -E "$pkg|AndroidRuntime|Fatal signal|lowmemorykiller|lmkd|am_proc_died|am_crash|am_anr|am_kill|Force finishing|Process .* has died" "$1" |
    tail -n 80 || true
}
# The app's files with the ones Android, SQLite or the WebView remake on their own left out.
file_list() {
  on_device "cd '$app_dir' && find . -type f" |
    { grep -v -e '^\./cache/' -e '^\./code_cache/' -e '^\./app_webview/' -e '-wal$' -e '-shm$' -e '-journal$' || true; } | sort
}
pull() { # pull DEVICE_PATH LOCAL_PATH, quietly, only when the file is there
  if exists "$1"; then adb pull "$1" "$2" >/dev/null; fi
}
# Writes LOCAL over DEVICE_PATH. Writing into the file the app made keeps its owner and SELinux label; a file
# the app never made gets the app folder's owner and label.
put() {
  local local_file=$1 path=$2 parent made
  parent=$(dirname "$path")
  made=$(exists "$path" && echo yes || echo no)
  adb push "$local_file" /data/local/tmp/upgrade-put >/dev/null
  on_device "mkdir -p '$parent' && cat /data/local/tmp/upgrade-put > '$path' && rm /data/local/tmp/upgrade-put"
  if [ "$made" = no ]; then
    local owner label
    owner=$(on_device "stat -c %u:%g '$app_dir'")
    label=$(on_device "ls -Zd '$app_dir'" | awk '{print $1}')
    on_device "d='$parent'; while [ \"\$d\" != '$app_dir' ]; do chown $owner \"\$d\"; chcon $label \"\$d\"; d=\$(dirname \"\$d\"); done"
    on_device "chown $owner '$path' && chmod 600 '$path' && chcon $label '$path'"
  fi
}

adb uninstall "$pkg" >/dev/null 2>&1 || true
adb logcat -b all -c
install_old=$(adb install "$old_apk" 2>&1 | tr -d '\r' | tail -n 1)
[ "$install_old" = Success ] || { echo "The earlier build did not install: $install_old" >&2; exit 1; }
first_install=$(package_field firstInstallTime)
old_alive=$(open_app 20 "$work/logcat-old.txt")
adb shell am force-stop "$pkg"
sleep 2

# --- 3. Made-up data, written into the earlier build's own files ---------------------------------------
mkdir -p "$work/before" "$work/after"
db_made_by=app
pull "$db" "$work/before/flow_database"
pull "$db-wal" "$work/before/flow_database-wal"
if [ ! -f "$work/before/flow_database" ]; then
  # The first run didn't open the database, so it is made the way Room makes it at the schema both builds share.
  db_made_by=check
  data create "$work/before/flow_database" "$schema" >/dev/null
fi
data seed "$work/before/flow_database" "$(($(date +%s) * 1000))" > "$work/seeded.json"
rm -f "$work/before/flow_database-wal" "$work/before/flow_database-shm"
on_device "rm -f '$db-wal' '$db-shm' '$db-journal'"
put "$work/before/flow_database" "$db"

prefs_made_by=app
pull "$prefs" "$work/before/player_preferences.preferences_pb"
[ -f "$work/before/player_preferences.preferences_pb" ] || prefs_made_by=check
data pref-seed "$work/before/player_preferences.preferences_pb" video_loop_enabled >/dev/null
put "$work/before/player_preferences.preferences_pb" "$prefs"

data counts "$work/before/flow_database" > "$work/counts-before.json"
file_list > "$work/files-before.txt"

# --- 4. The new build, as an update ------------------------------------------------------------------
adb logcat -b all -c
install_new=$(adb install -r "$new_apk" 2>&1 | tr -d '\r' | tail -n 1)
[ "$install_new" = Success ] || fail "the new build did not install over the earlier one: $install_new"
first_install_after=$(package_field firstInstallTime)
installed_code=$(package_field versionCode | awk '{print $1}')
[ "$first_install_after" = "$first_install" ] || fail "Android treated it as a new install (first install time changed)"
[ "$installed_code" = "$new_code" ] || fail "the installed versionCode is $installed_code, not $new_code"

sleep 5 # the system's own after-update broadcast to the app goes first
new_alive=$(open_app 25 "$work/logcat.txt")
running=$(on_device "pidof $pkg" || true)
# Judged against the earlier build on the same emulator: an app this emulator stops either way isn't the update's doing.
inconclusive=
if [ -z "$running" ] && [ "${old_alive%%/*}" -gt 0 ]; then
  fail "the new build was not running 25 seconds after it opened, and the earlier one was"
elif [ -z "$running" ]; then
  inconclusive="Neither build stayed open on this emulator, so whether the new one runs after the update isn't checked."
fi
: > "$work/app-log.txt"
[ -z "$running" ] || adb logcat -d --pid="$running" > "$work/app-log.txt" 2>/dev/null || true
# A crash names its process on the line after FATAL EXCEPTION; other processes on the emulator don't count.
crashes=$({ grep -A 2 'FATAL EXCEPTION' "$work/logcat.txt" || true; } | grep -c "Process: $pkg" || true)
room_errors=$(grep -c -E "Migration didn't properly handle|A migration from [0-9]+ to [0-9]+ was required|Room cannot verify the data integrity|SQLiteException" "$work/app-log.txt" || true)
[ "$crashes" = 0 ] || fail "the new build crashed ($crashes fatal exceptions in the log)"
[ "$room_errors" = 0 ] || fail "the log has $room_errors database errors"
adb shell am force-stop "$pkg"
sleep 2

# --- 5. What is left ----------------------------------------------------------------------------------
pull "$db" "$work/after/flow_database"
pull "$db-wal" "$work/after/flow_database-wal"
pull "$prefs" "$work/after/player_preferences.preferences_pb"
if [ -f "$work/after/flow_database" ]; then
  data check "$work/after/flow_database" "$work/seeded.json" "$work/counts-before.json" "$schema" > "$work/check.json" || true
else
  echo '{"ok": false, "problems": ["the database file is gone"], "kept": {}, "fewerRows": {}}' > "$work/check.json"
fi
data pref-get "$work/after/player_preferences.preferences_pb" video_loop_enabled > "$work/pref.json"
file_list > "$work/files-after.txt"
lost_files=$(comm -23 "$work/files-before.txt" "$work/files-after.txt")
# Databases and settings going missing is data lost; anything else gone is listed in the report.
lost_data=$(echo "$lost_files" | grep -E '^\./(databases|shared_prefs|files/datastore)/' || true)

[ "$(json "$work/check.json" 'v["ok"]')" = True ] || fail "the database check: $(json "$work/check.json" '"; ".join(v["problems"])')"
[ "$(json "$work/pref.json" 'v.get("value")')" = True ] || fail "the video loop setting did not survive"
[ -z "$lost_data" ] || fail "database or settings files gone after the update: $(echo "$lost_data" | tr '\n' ' ')"

if [ ${#failures[@]} -gt 0 ] || [ -z "$running" ]; then
  echo "== What the system said while the earlier build was open"
  cat "$work/logcat-old.txt.monkey" 2>/dev/null || true
  app_story "$work/logcat-old.txt"
  echo "== What the system said while the new build was open"
  cat "$work/logcat.txt.monkey" 2>/dev/null || true
  app_story "$work/logcat.txt"
  echo "== end"
fi

# --- Report ------------------------------------------------------------------------------------------
yes_no() { [ "$1" = 0 ] && echo yes || echo no; }
{
  echo "# In-place upgrade check"
  echo
  if [ ${#failures[@]} -eq 0 ] && [ -n "$inconclusive" ]; then
    echo "Not settled: the new build installed over the earlier one as an update and the data was kept. $inconclusive"
  elif [ ${#failures[@]} -eq 0 ]; then
    echo "Passed: the new build installed over the earlier one as an update and everything checked was still there."
  else
    echo "Failed:"
    for f in "${failures[@]}"; do echo "- $f"; done
  fi
  echo
  echo "| | Earlier build | New build |"
  echo "|---|---|---|"
  echo "| APK | $(basename "$old_apk") | $(basename "$new_apk") |"
  echo "| Package | $old_pkg | $pkg |"
  echo "| Version | $(name_of "$old_apk") ($old_code) | $(name_of "$new_apk") ($new_code) |"
  echo "| Same signing certificate | | $same_key |"
  echo
  echo "On an emulator with Android SDK $sdk."
  echo
  echo "- Installed as an update, first install time kept: $([ "$first_install_after" = "$first_install" ] && echo yes || echo no)"
  echo "- App process found, looking every 5 seconds after opening: earlier build $old_alive, new build $new_alive; crashes in the new build's log: $crashes; database errors in it: $room_errors"
  echo "- Database made by: $([ "$db_made_by" = app ] && echo "the earlier build itself" || echo "this check, at the shared schema, because the earlier build had not opened it yet")"
  echo "- Database after the update: version $(json "$work/check.json" 'v.get("version")'), identity hash $(json "$work/check.json" '"matches the new build" if v.get("expected") and v.get("identityHash") == v["expected"]["identityHash"] else v.get("identityHash")')"
  echo "- Made-up rows kept unchanged: $(json "$work/check.json" '", ".join(t + (" yes" if k else " no") for t, k in sorted(v.get("kept", {}).items()))')"
  echo "- Tables with fewer rows than before: $(json "$work/check.json" '", ".join("%s %d to %d" % (t, a, b) for t, (a, b) in sorted(v.get("fewerRows", {}).items())) or "none"')"
  echo "- Video loop setting still on: $(json "$work/pref.json" '"yes" if v.get("value") else "no"') (settings file made by $([ "$prefs_made_by" = app ] && echo "the earlier build" || echo "this check"))"
  echo "- App files before and after: $(wc -l < "$work/files-before.txt") and $(wc -l < "$work/files-after.txt"), gone: $([ -z "$lost_files" ] && echo none || echo "$lost_files" | tr '\n' ' ')"
  echo
  echo "Sign-ins aren't covered: they are sealed with the Android Keystore of the phone that made them, so they can't be made up here, and an update keeps the Keystore as it is."
} > "$report"
cp "$work/check.json" "$work/logcat.txt" "$work/logcat-old.txt" "$work/app-log.txt" "$out/" 2>/dev/null || true
cat "$report"
rm -rf "$work"
[ ${#failures[@]} -eq 0 ] || exit 1
[ -z "$inconclusive" ] || exit 2
