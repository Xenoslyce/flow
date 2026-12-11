#!/usr/bin/env bash
# Flow Ultra's benchmarks in one command (docs/ultra/benchmarks.md).
#
#   scripts/ultra/bench.sh                  everything: jvm, apk, and device when adb sees one
#   scripts/ultra/bench.sh jvm apk          only some parts
#   BENCH_BASELINE=docs/ultra/baseline.json scripts/ultra/bench.sh   adds a before/after column
#   BENCH_BASELINE_REF=ultra-baseline scripts/ultra/bench.sh jvm    also runs the JVM benchmarks of
#                                           that commit first, on the same machine, as the before column
#   BENCH_BASELINE_REF=ultra-baseline scripts/ultra/bench.sh device the same for the macrobenchmarks,
#                                           on the same phone or emulator
#
# device runs the :benchmark macrobenchmarks on the one connected phone or emulator.
# BENCH_CLASSES limits them (comma-separated class names), and BENCH_SUPPRESS passes
# androidx.benchmark.suppressErrors, which an emulator needs (EMULATOR).
# BENCH_FAKE_MUSIC=N first fills the device's Music folder with N silent tagged songs
# (scripts/ultra/fake_music.py) for the playback and library benchmarks: for an emulator only.
# BENCH_PROFILE=1 generates a fresh baseline profile on the emulator before this build is measured.
# BENCH_TRACE_PYTHON names a python with the perfetto package, for the startup trace breakdown
# (build/ultra-bench/startup-traces.md); BENCH_TRACE_MATCH picks its traces (a file name regex).
# Results land in build/ultra-bench/ (results.json and report.md) and the report is printed.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

out=build/ultra-bench
rm -rf "$out"
mkdir -p "$out"
parts=("$@")
[ ${#parts[@]} -gt 0 ] || parts=(jvm apk device)
gradle=(./gradlew -Pflow.prBuild=true --stacktrace)

songs_on_device() {
  adb shell content query --uri content://media/external/audio/media --projection _id | grep -c '^Row:' || true
}

# Another commit, checked out in a worktree beside this one, so before and after are measured on
# the same machine minutes apart: CI runners differ by tens of percent between runs.
baseline_src=build/ultra-baseline-src
baseline_tree() {
  local ref=$1
  git rev-parse --verify -q "$ref^{commit}" >/dev/null || ref="origin/$ref"
  if [ "$(git -C "$baseline_src" rev-parse HEAD 2>/dev/null)" != "$(git rev-parse "$ref^{commit}")" ]; then
    git worktree remove --force "$baseline_src" 2>/dev/null || rm -rf "$baseline_src"
    git worktree prune
    git worktree add --detach "$baseline_src" "$ref"
  fi
  baseline_name="$ref ($(git rev-parse --short "$ref^{commit}"))"
}

baseline_jvm() {
  baseline_tree "$1"
  (cd "$baseline_src" && rm -rf app/build/reports/*-benchmark && "${gradle[@]}" :app:testGithubDebugUnitTest --tests '*BenchmarkTest')
  # This tree's reader, so a baseline from before a reader change is read the same way.
  python3 scripts/ultra/bench_report.py --root "$baseline_src" --out "$out/baseline-jvm" >/dev/null
  echo "Measured the JVM benchmarks of $baseline_name as the before column."
}

on_emulator() {
  [ "$(adb shell getprop ro.kernel.qemu 2>/dev/null | tr -d '\r')" = 1 ] || [ "$(adb shell getprop ro.boot.qemu 2>/dev/null | tr -d '\r')" = 1 ]
}

# Removes every Flow build and its data, so the next run starts from a fresh install as the other
# did. Emulator only: on a phone this would wipe the listener's own app.
fresh_flow() {
  on_emulator || return 0
  local package
  for package in $(adb shell pm list packages io.github.aedev.flow | tr -d '\r' | sed 's/^package://'); do
    adb uninstall "$package" >/dev/null 2>&1 || true
  done
}

# The macrobenchmarks of another commit on the same emulator, first, with the classes it has of
# BENCH_CLASSES. Both builds share an app id, so each run starts from a fresh install. A failed
# baseline only loses the before column for the device measures. Not on a phone, where removing
# the app between runs would wipe the listener's own.
baseline_device() {
  if ! on_emulator; then
    echo "The same-device before column needs an emulator, so the device measures use BENCH_BASELINE alone."
    return 0
  fi
  baseline_tree "$1"
  local args=("${@:2}") classes=() class
  if [ -n "${BENCH_CLASSES:-}" ]; then
    IFS=, read -ra wanted <<< "$BENCH_CLASSES"
    for class in "${wanted[@]}"; do
      [ -n "$(find "$baseline_src/benchmark/src" -name "${class##*.}.kt" -print -quit)" ] && classes+=("$class")
    done
    [ ${#classes[@]} -gt 0 ] || { echo "::warning::$baseline_name has none of the benchmark classes."; return 0; }
    args+=("-Pandroid.testInstrumentationRunnerArguments.class=$(IFS=,; echo "${classes[*]}")")
  fi
  rm -rf "$baseline_src/benchmark/build/outputs/connected_android_test_additional_output"
  fresh_flow
  if (cd "$baseline_src" && "${gradle[@]}" --no-configuration-cache :benchmark:connectedBenchmarkReleaseAndroidTest "${args[@]}"); then
    python3 scripts/ultra/bench_report.py --root "$baseline_src" --out "$out/baseline-device" >/dev/null
    echo "Measured the macrobenchmarks of $baseline_name on this device as the before column."
  else
    echo "::warning::The macrobenchmarks of $baseline_name failed, so the device measures have no same-device before column."
  fi
  fresh_flow
}

# A baseline profile generated on this emulator for this build (BaselineProfileGenerator), in place
# of the committed one, before this build is measured. With BENCH_BASELINE_REF set to the same
# commit, before and after then differ only by the profile. The new profile is kept in $out and
# never committed. Emulator only, like the same-device baseline.
fresh_profile() {
  if ! on_emulator; then
    echo "A fresh profile is generated on an emulator only, so this build keeps the committed one."
    return 0
  fi
  local dir=app/src/main/generated/baselineProfiles task=:app:generateBaselineProfile tasks
  # One variant is enough: every shipped variant reads the one merged into main.
  tasks=$("${gradle[@]}" -q :app:tasks --all 2>/dev/null || true)
  grep -q '^generateGithubReleaseBaselineProfile' <<< "$tasks" && task=:app:generateGithubReleaseBaselineProfile
  local args=()
  [ -z "${BENCH_SUPPRESS:-}" ] || args+=("-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=$BENCH_SUPPRESS")
  fresh_flow
  if "${gradle[@]}" --no-configuration-cache "$task" "${args[@]}"; then
    mkdir -p "$out/profile"
    cp "$dir"/*.txt "$out/profile/"
    echo "Generated a fresh baseline profile on this emulator ($task): $(wc -l < "$dir/baseline-prof.txt") lines, $(wc -l < "$dir/startup-prof.txt") startup lines."
    git diff --stat -- "$dir" | tail -n 3
  else
    echo "::warning::Generating a fresh baseline profile failed, so this build is measured with the committed one."
    git checkout -- "$dir"
  fi
  fresh_flow
}

# What the device said while the benchmarks ran, kept for when a measure comes back empty: whether
# an opened song file reached the app, the player and the library read, and anything that crashed.
playback_log() {
  adb logcat -d -v time 2>/dev/null |
    grep -E "START u0 .*(audio|media)|EnhancedMusicPlayer|IncomingIntents|OpenedAudio|LocalMedia|AndroidRuntime|FATAL|ANR in" |
    tail -n 200 > "$out/device-log.txt" || true
  echo "Device log for the benchmarks ($(wc -l < "$out/device-log.txt") lines): $out/device-log.txt"
  tail -n 80 "$out/device-log.txt" || true
}

# Where a cold start's time goes, read from the startup traces of this build and of the same-device
# baseline (scripts/ultra/trace_slices.py). Reading only: without the perfetto package
# (BENCH_TRACE_PYTHON names a python that has it) or without traces, it says so and moves on.
startup_traces() {
  local py=${BENCH_TRACE_PYTHON:-python3} traces=benchmark/build/outputs/connected_android_test_additional_output
  local folders=("this build=$traces") match=()
  [ -z "${BENCH_BASELINE_REF:-}" ] || [ -z "${baseline_name:-}" ] || [ ! -d "$baseline_src/$traces" ] ||
    folders+=("$baseline_name=$baseline_src/$traces")
  [ -z "${BENCH_TRACE_MATCH:-}" ] || match=(--match "$BENCH_TRACE_MATCH")
  "$py" scripts/ultra/trace_slices.py "${folders[@]}" "${match[@]}" | tee "$out/startup-traces.md" ||
    echo "::warning::The startup traces could not be read."
}

# Pushes the made-up library and waits until the media store lists every song.
fill_fake_music() {
  local count=$1 dir=/sdcard/Music/UltraBench
  rm -rf "$out/fake-music"
  python3 scripts/ultra/fake_music.py "$out/fake-music" "$count"
  # Shared storage is not writable until the media provider is up, which can be a minute after
  # boot completes: wait until a file can be made there, then push, retrying a slow first copy.
  local ready=
  for _ in $(seq 1 90); do
    adb shell "mkdir -p /sdcard/Music && touch /sdcard/Music/.ultra-probe && rm /sdcard/Music/.ultra-probe" >/dev/null 2>&1 && ready=1 && break
    sleep 2
  done
  local pushed=
  for attempt in 1 2 3; do
    adb shell rm -rf "$dir" >/dev/null 2>&1
    [ -n "$ready" ] && adb push "$out/fake-music" "$dir" >/dev/null && pushed=1 && break
    echo "Pushing the fake library failed (try $attempt); waiting before the next try."
    sleep 10
    ready=1
  done
  if [ -z "$pushed" ]; then
    echo "::warning::Shared storage stayed read-only, so tap to audio is measured without a library."
    return 0
  fi
  adb shell content call --uri content://media/ --method scan_volume --arg external_primary >/dev/null || true
  local found=0
  for _ in $(seq 1 60); do
    found=$(songs_on_device)
    [ "$found" -ge "$count" ] && break
    sleep 2
  done
  echo "The media store lists $found songs after pushing $count."
}

for part in "${parts[@]}"; do
  case "$part" in
    jvm)
      [ -z "${BENCH_BASELINE_REF:-}" ] || baseline_jvm "$BENCH_BASELINE_REF"
      rm -rf app/build/reports/*-benchmark
      "${gradle[@]}" :app:testGithubDebugUnitTest --tests '*BenchmarkTest'
      ;;
    apk)
      "${gradle[@]}" :app:assembleGithubNightly
      ;;
    device)
      if ! adb get-state >/dev/null 2>&1; then
        echo "No phone or emulator is connected, so the macrobenchmarks were skipped." | tee "$out/device-skipped.txt"
        continue
      fi
      [ -z "${BENCH_FAKE_MUSIC:-}" ] || fill_fake_music "$BENCH_FAKE_MUSIC"
      rm -rf benchmark/build/outputs/connected_android_test_additional_output
      args=(-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.enabledRules=Macrobenchmark)
      [ -z "${BENCH_SUPPRESS:-}" ] || args+=("-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=$BENCH_SUPPRESS")
      [ -z "${BENCH_BASELINE_REF:-}" ] || baseline_device "$BENCH_BASELINE_REF" "${args[@]}"
      [ -z "${BENCH_PROFILE:-}" ] || fresh_profile
      [ -z "${BENCH_CLASSES:-}" ] || args+=("-Pandroid.testInstrumentationRunnerArguments.class=$BENCH_CLASSES")
      adb logcat -c 2>/dev/null || true
      status=0
      "${gradle[@]}" --no-configuration-cache :benchmark:connectedBenchmarkReleaseAndroidTest "${args[@]}" || status=$?
      playback_log
      startup_traces
      [ "$status" -eq 0 ] || exit "$status"
      ;;
    *)
      echo "Unknown part: $part (use jvm, apk or device)" >&2
      exit 2
      ;;
  esac
done

baseline=${BENCH_BASELINE:-}
if [ -f "$out/baseline-jvm/results.json" ] || [ -f "$out/baseline-device/results.json" ]; then
  # Same-machine numbers replace a committed file's, which came from another runner.
  python3 - "$baseline" "$out/baseline.json" "$out/baseline-jvm/results.json" "$out/baseline-device/results.json" <<'PY'
import json, os, sys
committed, merged, *same = sys.argv[1:]
values = json.load(open(committed)) if committed and os.path.exists(committed) else {}
for path in same:
    if os.path.exists(path):
        values.update(json.load(open(path)))
json.dump(values, open(merged, "w"), indent=1, sort_keys=True)
PY
  baseline="$out/baseline.json"
fi
python3 scripts/ultra/bench_report.py --out "$out" ${baseline:+--baseline "$baseline"}
