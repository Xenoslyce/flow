#!/usr/bin/env bash
# Boots one Android emulator on a GitHub runner and waits for it, the same way the bench job's
# "Start an emulator" step does (an API 34 google_apis image, which lets adb run as root).
#
#   .github/scripts/start-emulator.sh [AVD_NAME]
#
# Leaves the emulator running, writes its log to $RUNNER_TEMP/emulator.log and puts adb on the PATH
# of the steps after it.
set -euo pipefail

name=${1:-ci}
image="system-images;android-34;google_apis;x86_64"
tools="$ANDROID_HOME/cmdline-tools/latest/bin"
adb="$ANDROID_HOME/platform-tools/adb"

echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm4all.rules
sudo udevadm control --reload-rules
sudo udevadm trigger --name-match=kvm

# avdmanager and the emulator look for AVDs in different homes unless one is named.
export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p "$ANDROID_AVD_HOME"
echo "ANDROID_AVD_HOME=$ANDROID_AVD_HOME" >> "$GITHUB_ENV"
yes | "$tools/sdkmanager" --licenses >/dev/null || true
"$tools/sdkmanager" --install emulator platform-tools "$image" >/dev/null
echo no | "$tools/avdmanager" create avd --force -n "$name" -k "$image" -d pixel_6
nohup "$ANDROID_HOME/emulator/emulator" -avd "$name" -no-window -no-audio -no-boot-anim -no-snapshot \
  -gpu swiftshader_indirect -memory 4096 -cores 4 > "$RUNNER_TEMP/emulator.log" 2>&1 &
emulator_pid=$!

booted=
for _ in $(seq 1 120); do
  kill -0 "$emulator_pid" 2>/dev/null || break
  [ "$(timeout 10 "$adb" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && booted=1 && break
  sleep 5
done
if [ -z "$booted" ]; then
  echo "::error::The emulator did not boot"
  tail -n 40 "$RUNNER_TEMP/emulator.log" || true
  exit 1
fi
echo "Emulator up, Android SDK $("$adb" shell getprop ro.build.version.sdk | tr -d '\r')"
echo "$ANDROID_HOME/platform-tools" >> "$GITHUB_PATH"
