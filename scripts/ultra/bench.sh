#!/usr/bin/env bash
# Flow Ultra's benchmarks in one command (docs/ultra/benchmarks.md).
#
#   scripts/ultra/bench.sh                  everything: jvm, apk, and device when adb sees one
#   scripts/ultra/bench.sh jvm apk          only some parts
#   BENCH_BASELINE=docs/ultra/baseline.json scripts/ultra/bench.sh   adds a before/after column
#
# device runs the :benchmark macrobenchmarks on the one connected phone or emulator.
# BENCH_CLASSES limits them (comma-separated class names), and BENCH_SUPPRESS passes
# androidx.benchmark.suppressErrors, which an emulator needs (EMULATOR).
# Results land in build/ultra-bench/ (results.json and report.md) and the report is printed.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

out=build/ultra-bench
rm -rf "$out"
mkdir -p "$out"
parts=("$@")
[ ${#parts[@]} -gt 0 ] || parts=(jvm apk device)
gradle=(./gradlew -Pflow.prBuild=true --stacktrace)

for part in "${parts[@]}"; do
  case "$part" in
    jvm)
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
      rm -rf benchmark/build/outputs/connected_android_test_additional_output
      args=(-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.enabledRules=Macrobenchmark)
      [ -z "${BENCH_CLASSES:-}" ] || args+=("-Pandroid.testInstrumentationRunnerArguments.class=$BENCH_CLASSES")
      [ -z "${BENCH_SUPPRESS:-}" ] || args+=("-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=$BENCH_SUPPRESS")
      "${gradle[@]}" --no-configuration-cache :benchmark:connectedBenchmarkReleaseAndroidTest "${args[@]}"
      ;;
    *)
      echo "Unknown part: $part (use jvm, apk or device)" >&2
      exit 2
      ;;
  esac
done

python3 scripts/ultra/bench_report.py --out "$out" ${BENCH_BASELINE:+--baseline "$BENCH_BASELINE"}
