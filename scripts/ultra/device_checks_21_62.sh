#!/usr/bin/env bash
# Read-only log capture helper for the ULTRA-021/ULTRA-062 owner device checks.
# Usage: scripts/ultra/device_checks_21_62.sh [output-dir]
set -euo pipefail

OUT="${1:-/tmp/flow-device-checks-$(date +%Y%m%d-%H%M%S)}"
mkdir -p "$OUT"

echo "== Connected devices =="
adb devices -l
if ! adb get-state >/dev/null 2>&1; then
    echo "No single authorized device found. Enable USB debugging and accept the prompt, then rerun." >&2
    exit 1
fi

{
    echo "date: $(date)"
    echo "model: $(adb shell getprop ro.product.manufacturer) $(adb shell getprop ro.product.model)"
    echo "build: $(adb shell getprop ro.build.display.id)"
    adb shell pm list packages | grep -E "io.github.aedev.flow" || true
} | tee "$OUT/device.txt"

adb logcat -c
adb logcat -v time -s HomeViewModel:V FlowNeuroEngine:V AndroidRuntime:E > "$OUT/logcat.txt" 2>&1 &
LOGCAT_PID=$!
cleanup() {
    kill "$LOGCAT_PID" 2>/dev/null || true
    wait "$LOGCAT_PID" 2>/dev/null || true
}
trap cleanup EXIT

echo
echo "Recording logcat to: $OUT/logcat.txt"
echo "Follow docs/ultra/device-checks-21-62.md for the ULTRA-021 and ULTRA-062 steps."
echo
echo "Press Enter here when both checks are finished..."
read -r _
adb logcat -d -v time -s HomeViewModel:V FlowNeuroEngine:V > "$OUT/logcat-final.txt" 2>/dev/null || true
echo "Saved: $OUT/device.txt and $OUT/logcat-final.txt"
