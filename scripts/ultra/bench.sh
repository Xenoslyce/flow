#!/usr/bin/env bash
# Flow Ultra's benchmarks in one command (docs/ultra/benchmarks.md).
#
#   scripts/ultra/bench.sh                  everything: jvm, apk, and device when adb sees one
#   scripts/ultra/bench.sh jvm apk          only some parts
#   BENCH_BASELINE=docs/ultra/baseline.json scripts/ultra/bench.sh   adds a before/after column
#   BENCH_BASELINE_REF=ultra-baseline scripts/ultra/bench.sh jvm    also runs the JVM benchmarks of
#                                           that commit first, on the same machine, as the before column
#
# device runs the :benchmark macrobenchmarks on the one connected phone or emulator.
# BENCH_CLASSES limits them (comma-separated class names), and BENCH_SUPPRESS passes
# androidx.benchmark.suppressErrors, which an emulator needs (EMULATOR).
# BENCH_FAKE_MUSIC=N first fills the device's Music folder with N silent tagged songs
# (scripts/ultra/fake_music.py) for the playback and library benchmarks: for an emulator only.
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

# The JVM benchmarks of another commit, built in a worktree beside this one, so before and after
# are timed on the same machine minutes apart: CI runners differ by tens of percent between runs.
baseline_jvm() {
  local ref=$1 src=build/ultra-baseline-src
  git rev-parse --verify -q "$ref^{commit}" >/dev/null || ref="origin/$ref"
  git worktree remove --force "$src" 2>/dev/null || rm -rf "$src"
  git worktree prune
  git worktree add --detach "$src" "$ref"
  (cd "$src" && rm -rf app/build/reports/*-benchmark && "${gradle[@]}" :app:testGithubDebugUnitTest --tests '*BenchmarkTest')
  python3 "$src/scripts/ultra/bench_report.py" --out "$out/baseline-jvm" >/dev/null
  echo "Measured the JVM benchmarks of $ref ($(git rev-parse --short "$ref")) as the before column."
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
      [ -z "${BENCH_CLASSES:-}" ] || args+=("-Pandroid.testInstrumentationRunnerArguments.class=$BENCH_CLASSES")
      [ -z "${BENCH_SUPPRESS:-}" ] || args+=("-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=$BENCH_SUPPRESS")
      adb logcat -c 2>/dev/null || true
      status=0
      "${gradle[@]}" --no-configuration-cache :benchmark:connectedBenchmarkReleaseAndroidTest "${args[@]}" || status=$?
      playback_log
      [ "$status" -eq 0 ] || exit "$status"
      ;;
    *)
      echo "Unknown part: $part (use jvm, apk or device)" >&2
      exit 2
      ;;
  esac
done

baseline=${BENCH_BASELINE:-}
if [ -f "$out/baseline-jvm/results.json" ]; then
  # Same-machine JVM numbers replace a committed file's, which came from another runner.
  python3 - "$out/baseline-jvm/results.json" "$baseline" "$out/baseline.json" <<'PY'
import json, os, sys
same, committed, merged = sys.argv[1:]
values = json.load(open(committed)) if committed and os.path.exists(committed) else {}
values.update(json.load(open(same)))
json.dump(values, open(merged, "w"), indent=1, sort_keys=True)
PY
  baseline="$out/baseline.json"
fi
python3 scripts/ultra/bench_report.py --out "$out" ${baseline:+--baseline "$baseline"}
