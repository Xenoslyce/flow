#!/usr/bin/env bash
# Hardened, read-only log capture helper for the ULTRA-021/ULTRA-062 owner device checks.
#
# Safety properties (see docs/ultra/device-checks-21-62.md):
# - Never clears logcat buffers; never runs `logcat -d`; never touches app data/settings.
# - Requires an explicit serial and uses `-s <serial>` for every device command.
# - Verifies the exact Flow package and one numeric PID; captures only that PID on the main buffer.
# - Bounds capture by duration and bytes, monitors PID changes, and fails closed on ambiguity.
# - Creates a private 0700 output directory with 0600 files.
#
# FLOW_ADB_BIN may point to an alternate adb executable. It defaults to `adb` from PATH and is
# used exclusively when set (no fallback to PATH); tests use it to point at a fake adb.
set -euo pipefail
umask 077

usage() {
    cat <<'EOF'
Usage: scripts/ultra/device_checks_21_62.sh --serial SERIAL [options]

  scripts/ultra/device_checks_21_62.sh --serial SERIAL [options]

Required:
  --serial SERIAL      Exact adb serial from `adb devices -l` (pinned on every command)

Options:
  --package PACKAGE    Installed Flow package id (optional if exactly one known Flow package)
  --duration SECONDS   Capture time limit, 1..1800 (default 900)
  --max-bytes BYTES    Capture byte limit, 1024..16777216 (default 4194304)
  --out DIR            New absolute directory for outputs (must not exist; mode 0700)
  -h, --help           Show this help

Known Flow packages:
  io.github.aedev.flow  io.github.aedev.flow.debug
  io.github.aedev.flow.nightly  io.github.aedev.flow.nightly.pr

The script never runs `logcat -c` or `logcat -d`; it streams only the verified Flow PID from the
main log buffer and stops at Enter, the duration/byte bound, an app PID change, or an adb error.
EOF
}

fail() {
    printf 'ERROR: %s\n' "$*" >&2
    exit 1
}

is_positive_int() {
    [[ "$1" =~ ^[0-9]+$ ]] && (( 10#$1 > 0 ))
}

SERIAL=""
PACKAGE=""
DURATION=900
MAX_BYTES=4194304
OUT=""
ADB_TIMEOUT_SEC=15
POLL_SECONDS=0.2

while (( $# > 0 )); do
    case "$1" in
        --serial)
            (( $# >= 2 )) || fail "--serial requires a value"
            SERIAL="$2"
            shift 2
            ;;
        --package)
            (( $# >= 2 )) || fail "--package requires a value"
            PACKAGE="$2"
            shift 2
            ;;
        --duration)
            (( $# >= 2 )) || fail "--duration requires a value"
            DURATION="$2"
            shift 2
            ;;
        --max-bytes)
            (( $# >= 2 )) || fail "--max-bytes requires a value"
            MAX_BYTES="$2"
            shift 2
            ;;
        --out)
            (( $# >= 2 )) || fail "--out requires a value"
            OUT="$2"
            shift 2
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            fail "unknown argument: $1 (try --help)"
            ;;
    esac
done

[[ -n "$SERIAL" ]] || fail "--serial <SERIAL> is required; list devices with: adb devices -l"
[[ "$SERIAL" =~ ^[A-Za-z0-9._:-]+$ ]] || fail "invalid serial format: $SERIAL"
is_positive_int "$DURATION" || fail "--duration must be a positive integer"
(( 10#$DURATION <= 1800 )) || fail "--duration must be <= 1800 seconds"
is_positive_int "$MAX_BYTES" || fail "--max-bytes must be a positive integer"
if (( 10#$MAX_BYTES < 1024 || 10#$MAX_BYTES > 16777216 )); then
    fail "--max-bytes must be between 1024 and 16777216"
fi
DURATION=$(( 10#$DURATION ))
MAX_BYTES=$(( 10#$MAX_BYTES ))

ALLOWED_PACKAGE_RE='^io\.github\.aedev\.flow(\.debug|\.nightly(\.pr)?)?$'
if [[ -n "$PACKAGE" ]]; then
    [[ "$PACKAGE" =~ $ALLOWED_PACKAGE_RE ]] || fail "not a known Flow package id: $PACKAGE"
fi

if [[ -n "$OUT" ]]; then
    [[ "$OUT" = /* ]] || fail "--out must be an absolute path"
    [[ "$OUT" != *$'\n'* ]] || fail "--out must not contain newlines"
    if [[ -e "$OUT" || -L "$OUT" ]]; then
        fail "output path already exists (choose a new path): $OUT"
    fi
fi

# Resolve adb once. If FLOW_ADB_BIN is set, it is used exclusively; never fall back to PATH.
if [[ -v FLOW_ADB_BIN ]]; then
    ADB_BIN="$FLOW_ADB_BIN"
    [[ -n "$ADB_BIN" ]] || fail "FLOW_ADB_BIN is set but empty"
else
    ADB_BIN="adb"
fi
if [[ "$ADB_BIN" == */* ]]; then
    [[ -x "$ADB_BIN" ]] || fail "adb executable not found or not executable: $ADB_BIN"
else
    command -v "$ADB_BIN" >/dev/null 2>&1 || fail "adb not found in PATH"
fi
command -v timeout >/dev/null 2>&1 || fail "timeout (coreutils) is required"

run_adb() {
    timeout "${ADB_TIMEOUT_SEC}s" "$ADB_BIN" "$@"
}

# Create the private output directory after argument/adb validation.
if [[ -z "$OUT" ]]; then
    OUT=$(mktemp -d "${TMPDIR:-/tmp}/flow-device-checks-XXXXXX") || fail "could not create output directory"
else
    mkdir -m 700 -- "$OUT" || fail "could not create output directory: $OUT"
fi
chmod 700 -- "$OUT" || fail "could not set output directory permissions"

SESSION_FILE="$OUT/session.txt"
DEVICE_FILE="$OUT/device.txt"
LOG_FILE="$OUT/logcat.txt"
LOGCAT_PID=""
CAPTURE_STARTED=""
SESSION_FINALIZED=""

cleanup() {
    local rc=$?
    trap - EXIT INT TERM HUP
    if [[ -n "$LOGCAT_PID" ]] && kill -0 "$LOGCAT_PID" 2>/dev/null; then
        kill "$LOGCAT_PID" 2>/dev/null || true
    fi
    if [[ -n "$LOGCAT_PID" ]]; then
        wait "$LOGCAT_PID" 2>/dev/null || true
    fi
    if [[ -n "${SESSION_FILE:-}" && -n "$CAPTURE_STARTED" && -z "$SESSION_FINALIZED" ]]; then
        {
            printf 'ended_utc=%s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)"
            printf 'termination=signal_or_error\n'
            printf 'exit_code=%s\n' "$rc"
        } >> "$SESSION_FILE" 2>/dev/null || true
    fi
    exit "$rc"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP

# 1. Verify the explicit serial is attached, unique, and in state "device".
if ! devices_out=$(run_adb devices 2>/dev/null); then
    fail "adb devices failed"
fi
serial_states=$(printf '%s\n' "$devices_out" | tr -d '\r' | awk -v s="$SERIAL" 'NF >= 2 && $1 == s { print $2 }')
state_count=$(printf '%s\n' "$serial_states" | grep -c . || true)
if [[ "$state_count" -eq 0 ]]; then
    fail "serial $SERIAL is not listed by adb devices"
fi
if [[ "$state_count" -ne 1 ]]; then
    fail "serial $SERIAL appears more than once in adb devices (ambiguous)"
fi
serial_state=$(printf '%s\n' "$serial_states" | sed -n '1p')
if [[ "$serial_state" != "device" ]]; then
    fail "serial $SERIAL is '$serial_state'; expected authorized state 'device'"
fi

# 2. Read device properties with the pinned serial (no device mutation).
getprop() {
    local prop="$1" value
    if ! value=$(run_adb -s "$SERIAL" shell getprop "$prop" 2>/dev/null); then
        return 1
    fi
    value=${value//$'\r'/}
    value=${value//$'\n'/}
    printf '%s' "${value:0:200}"
}
if ! manufacturer=$(getprop ro.product.manufacturer); then
    fail "could not read device manufacturer"
fi
if ! model=$(getprop ro.product.model); then
    fail "could not read device model"
fi
if ! build_id=$(getprop ro.build.display.id); then
    fail "could not read device build"
fi

# 3. Verify the exact installed Flow package. Do not accept a substring/prefix match.
if ! packages_out=$(run_adb -s "$SERIAL" shell pm list packages 2>/dev/null); then
    fail "could not list packages on $SERIAL"
fi
installed_packages=$(printf '%s\n' "$packages_out" | tr -d '\r' | sed -n 's/^package://p' | sed '/^$/d' | sort -u)
if [[ -n "$PACKAGE" ]]; then
    if ! printf '%s\n' "$installed_packages" | grep -Fxq -- "$PACKAGE"; then
        fail "Flow package $PACKAGE is not installed on $SERIAL"
    fi
else
    flow_packages=()
    while IFS= read -r candidate; do
        [[ -n "$candidate" ]] && flow_packages+=("$candidate")
    done < <(printf '%s\n' "$installed_packages" | grep -E "$ALLOWED_PACKAGE_RE" || true)
    if (( ${#flow_packages[@]} == 0 )); then
        fail "no known Flow package installed on $SERIAL"
    fi
    if (( ${#flow_packages[@]} > 1 )); then
        fail "multiple Flow packages installed on $SERIAL (${flow_packages[*]}); pass --package explicitly"
    fi
    PACKAGE="${flow_packages[0]}"
fi

# 4. Resolve exactly one numeric PID for that exact package.
read_pid() {
    local out token
    local -a tokens
    if ! out=$(run_adb -s "$SERIAL" shell pidof "$PACKAGE" 2>/dev/null); then
        return 1
    fi
    out=$(printf '%s' "$out" | tr -d '\r\n')
    read -r -a tokens <<< "$out" || true
    if (( ${#tokens[@]} != 1 )); then
        return 2
    fi
    token="${tokens[0]}"
    [[ "$token" =~ ^[1-9][0-9]*$ ]] || return 2
    printf '%s\n' "$token"
}
if ! PID=$(read_pid); then
    fail "Flow package $PACKAGE has no single numeric PID on $SERIAL (open Flow and retry)"
fi

# 5. Write device metadata (0600 via umask; output dir is 0700).
{
    printf 'captured_utc=%s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)"
    printf 'serial=%s\n' "$SERIAL"
    printf 'manufacturer=%s\n' "${manufacturer:-unknown}"
    printf 'model=%s\n' "${model:-unknown}"
    printf 'build=%s\n' "${build_id:-unknown}"
    printf 'package=%s\n' "$PACKAGE"
    printf 'pid=%s\n' "$PID"
} > "$DEVICE_FILE"
{
    printf 'serial=%s\n' "$SERIAL"
    printf 'package=%s\n' "$PACKAGE"
    printf 'pid=%s\n' "$PID"
    printf 'started_utc=%s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)"
    printf 'duration_limit_s=%s\n' "$DURATION"
    printf 'max_bytes=%s\n' "$MAX_BYTES"
    printf 'capture_filter=logcat --pid=%s -b main -v threadtime -T 1\n' "$PID"
} > "$SESSION_FILE"

# 6. Stream only the verified Flow PID. Never clear logs, never dump historical buffers.
# -T 1 starts at the newest existing line (no -c) and -b main keeps one bounded buffer.
"$ADB_BIN" -s "$SERIAL" logcat --pid="$PID" -b main -v threadtime -T 1 > "$LOG_FILE" 2>&1 &
LOGCAT_PID=$!
CAPTURE_STARTED=1

echo "Recording Flow process logs to: $LOG_FILE"
echo "Serial: $SERIAL | Package: $PACKAGE | PID: $PID"
echo "Limits: ${DURATION}s / ${MAX_BYTES} bytes. Follow docs/ultra/device-checks-21-62.md."
echo "Press Enter when both checks are finished (or let the time/byte bound stop it)..."

status_rc=0
termination=""
detail=""
truncated="no"
start_epoch=$(date +%s)
last_pid_check="$start_epoch"

stop_capture() {
    if [[ -n "$LOGCAT_PID" ]] && kill -0 "$LOGCAT_PID" 2>/dev/null; then
        kill "$LOGCAT_PID" 2>/dev/null || true
    fi
    if [[ -n "$LOGCAT_PID" ]]; then
        wait "$LOGCAT_PID" 2>/dev/null || true
    fi
    LOGCAT_PID=""
}

while :; do
    if ! kill -0 "$LOGCAT_PID" 2>/dev/null; then
        if wait "$LOGCAT_PID" 2>/dev/null; then cap_rc=0; else cap_rc=$?; fi
        LOGCAT_PID=""
        termination="capture_exited"
        detail="exit_code=$cap_rc"
        status_rc=6
        break
    fi

    size=0
    if [[ -f "$LOG_FILE" ]]; then
        size=$(wc -c < "$LOG_FILE" 2>/dev/null | tr -d ' ' || printf '0')
    fi
    [[ -n "$size" ]] || size=0
    if (( size >= MAX_BYTES )); then
        termination="size_limit_reached"
        detail="max_bytes=$MAX_BYTES"
        truncated="yes"
        status_rc=4
        break
    fi

    now=$(date +%s)
    elapsed=$(( now - start_epoch ))
    if (( elapsed >= DURATION )); then
        termination="duration_limit_reached"
        detail="duration=${DURATION}s"
        status_rc=3
        break
    fi

    if (( now > last_pid_check )); then
        last_pid_check=$now
        if current_pid=$(read_pid); then
            if [[ "$current_pid" != "$PID" ]]; then
                termination="pid_changed"
                detail="from=$PID to=$current_pid"
                status_rc=5
                break
            fi
        else
            pid_rc=$?
            termination="pid_changed"
            if [[ "$pid_rc" -eq 1 ]]; then
                detail="from=$PID to=unavailable"
            else
                detail="from=$PID to=empty_or_multiple"
            fi
            status_rc=5
            break
        fi
    fi

    if IFS= read -r -t "$POLL_SECONDS" _; then
        termination="operator_finished"
        status_rc=0
        break
    else
        read_rc=$?
        # Non-interactive stdin (EOF) must not spin; interactive timeout (142) just continues.
        if (( read_rc <= 128 )); then
            sleep "$POLL_SECONDS"
        fi
    fi
done

stop_capture
if [[ "$truncated" == "yes" ]]; then
    head -c "$MAX_BYTES" "$LOG_FILE" > "$LOG_FILE.tmp"
    mv -- "$LOG_FILE.tmp" "$LOG_FILE"
fi
final_size=0
if [[ -f "$LOG_FILE" ]]; then
    final_size=$(wc -c < "$LOG_FILE" 2>/dev/null | tr -d ' ' || printf '0')
fi
[[ -n "$final_size" ]] || final_size=0
chmod 600 -- "$DEVICE_FILE" "$SESSION_FILE" "$LOG_FILE" 2>/dev/null || true

{
    printf 'ended_utc=%s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)"
    printf 'termination=%s\n' "$termination"
    printf 'detail=%s\n' "$detail"
    printf 'capture_bytes=%s\n' "$final_size"
    printf 'truncated=%s\n' "$truncated"
    printf 'exit_code=%s\n' "$status_rc"
} >> "$SESSION_FILE"
SESSION_FINALIZED=1

case "$termination" in
    operator_finished)
        echo "Saved: $DEVICE_FILE and $LOG_FILE ($final_size bytes)"
        ;;
    size_limit_reached)
        printf 'ERROR [size_limit_reached]: capture stopped at the %s-byte bound; evidence is incomplete (truncated log kept)\n' "$MAX_BYTES" >&2
        ;;
    duration_limit_reached)
        printf 'ERROR [duration_limit_reached]: capture stopped at the %ss bound; evidence is incomplete (rerun with a larger --duration up to 1800)\n' "$DURATION" >&2
        ;;
    pid_changed)
        printf 'ERROR [pid_changed]: Flow PID changed or became unverifiable (%s); stopping to avoid mixing processes\n' "$detail" >&2
        ;;
    capture_exited)
        printf 'ERROR [capture_exited]: adb logcat exited unexpectedly (%s); no further capture\n' "$detail" >&2
        ;;
    *)
        printf 'ERROR: capture ended: %s (%s)\n' "$termination" "$detail" >&2
        ;;
esac
exit "$status_rc"
