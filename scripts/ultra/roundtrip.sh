#!/usr/bin/env bash
# A sealed full backup made on one install and restored on a clean one (docs/ultra/encrypted-backups.md),
# on the one connected phone or emulator. Runs SealedBackupRoundTripTest twice: phase=export seeds made-up
# sign-ins and a setting and seals a backup, the app is uninstalled (its data and its Keystore keys go with
# it), then phase=restore checks the new install starts empty and gets everything back. For an emulator:
# it installs and uninstalls the debug app.
#
#   scripts/ultra/roundtrip.sh
#
# The results land in build/ultra-bench/roundtrip.md and are printed.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

out=build/ultra-bench
mkdir -p "$out"
report="$out/roundtrip.md"
gradle=(./gradlew --stacktrace)
test_class=io.github.aedev.flow.data.backup.SealedBackupRoundTripTest
app_id=io.github.aedev.flow.debug

phase() {
  "${gradle[@]}" :app:connectedGithubDebugAndroidTest \
    "-Pandroid.testInstrumentationRunnerArguments.class=$test_class" \
    "-Pandroid.testInstrumentationRunnerArguments.phase=$1"
}

clean_install() {
  # The test task uninstalls after it runs; this makes sure nothing of the first install is left.
  adb uninstall "$app_id" >/dev/null 2>&1 || true
  adb uninstall "$app_id.test" >/dev/null 2>&1 || true
  if adb shell pm list packages | tr -d '\r' | grep -qx "package:$app_id"; then
    echo "The first install is still there" >&2
    return 1
  fi
}

# What failed, from the test results and the device log, so a red run says why without the report.
why() {
  {
    echo
    echo '```'
    python3 - <<'PYTHON' || true
import glob
import xml.etree.ElementTree as ET

for path in glob.glob("app/build/outputs/androidTest-results/connected/**/*.xml", recursive=True):
    for case in ET.parse(path).getroot().iter("testcase"):
        for failure in case.findall("failure") + case.findall("error"):
            print(f"{case.get('classname')}.{case.get('name')}")
            lines = (failure.text or failure.get("message") or "").strip().splitlines()
            print("\n".join(lines[:40]))
PYTHON
    echo '--- device log'
    adb logcat -d 2>/dev/null | grep -E 'SealedRoundTrip|SealedBackups|BackupCoordinator|AndroidRuntime|TestRunner' | tail -n 60 || true
    echo '```'
  } >> "$report"
}

{
  echo "## Sealed backup round trip"
  echo
} > "$report"

status=0
if phase export; then
  echo "- Made a sealed full backup with made-up sign-ins on the first install." >> "$report"
  if clean_install && phase restore; then
    echo "- Uninstalled, installed clean, refused a wrong passphrase without changing anything, and restored every sign-in and the setting with the right one." >> "$report"
  else
    echo "- **The clean install's restore failed.** See the test report under app/build/reports/androidTests." >> "$report"
    why
    status=1
  fi
else
  echo "- **Making the sealed backup failed.** See the test report under app/build/reports/androidTests." >> "$report"
  why
  status=1
fi
adb shell rm -f /data/local/tmp/flow-sealed-roundtrip.flowenc >/dev/null 2>&1 || true
cat "$report"
exit "$status"
