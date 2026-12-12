#!/usr/bin/env bash
# Prints where each given APK's size goes: totals per part (dex, native code
# per ABI, resource table, res files, assets, signing), the biggest entries,
# and the biggest res and assets folders. Sizes are as stored in the APK
# ("packed") and unpacked ("raw"). With R8's mapping file and the SDK's
# apkanalyzer, it also splits the code by library package and counts what
# the resource table holds. Missing files and tools are skipped.
#
# Usage: apk-size-report.sh [--mapping mapping.txt] app.apk...
set -euo pipefail

mapping=""
if [ "${1:-}" = "--mapping" ]; then
  mapping="$2"
  shift 2
fi

# First N lines without closing the pipe early, so pipefail never sees a
# SIGPIPE from the command feeding it.
first() { awk -v n="$1" 'NR <= n'; }

analyzer=""
for candidate in "${ANDROID_HOME:-}/cmdline-tools/latest/bin/apkanalyzer" "$(command -v apkanalyzer || true)"; do
  if [ -n "$candidate" ] && [ -x "$candidate" ]; then
    analyzer="$candidate"
    break
  fi
done

# unzip -Zl rows: perms version os raw type packed method date time name
entries() { unzip -Zl "$1" | awk '$1 ~ /^-/ && NF >= 10 { print $6 "\t" $4 "\t" $NF }'; }

for apk in "$@"; do
  [ -f "$apk" ] || continue
  echo "=== $(basename "$apk"): $(($(stat -c %s "$apk") / 1024)) KiB on disk"
  printf '%10s %10s %7s  %s\n' 'packed KiB' 'raw KiB' files part
  entries "$apk" | awk -F'\t' '{
      name = $3
      if (name ~ /^classes[0-9]*\.dex$/) part = "dex"
      else if (name ~ /^lib\//) { split(name, p, "/"); part = "native " p[2] }
      else if (name == "resources.arsc") part = "resource table"
      else if (name ~ /^res\//) part = "res files"
      else if (name ~ /^assets\//) part = "assets"
      else if (name ~ /^META-INF\//) part = "signing and metadata"
      else if (name ~ /^kotlin\//) part = "kotlin metadata"
      else part = "other"
      packed[part] += $1; raw[part] += $2; count[part]++; total += $1
    }
    END {
      for (k in packed) printf "%10.0f %10.0f %7d  %s\n", packed[k] / 1024, raw[k] / 1024, count[k], k
      printf "%10.0f %10s %7s  %s\n", total / 1024, "", "", "(all entries)"
    }' | sort -nr
  echo "--- 40 biggest entries: packed bytes, raw bytes, name"
  entries "$apk" | sort -t$'\t' -k1,1nr | first 40 | tr '\t' ' '
  echo "--- biggest res and assets folders: packed KiB"
  entries "$apk" | awk -F'\t' '$3 ~ /^(res|assets)\// {
      n = split($3, p, "/"); key = (n > 2) ? p[1] "/" p[2] : p[1]; s[key] += $1
    }
    END { for (k in s) printf "%8.0f %s\n", s[k] / 1024, k }' | sort -nr | first 25

  maps=()
  [ -n "$mapping" ] && [ -f "$mapping" ] && maps=(--proguard-mappings "$mapping")
  # Rows: type, state, defined methods, referenced methods, bytes, name.
  packages=""
  [ -n "$analyzer" ] && packages="$("$analyzer" dex packages --defined-only "${maps[@]}" "$apk" 2>/dev/null || true)"
  [ -z "$packages" ] && echo "--- (no apkanalyzer output, so no split by library)"
  if [ -n "$packages" ]; then
    for depth in 2 3; do
      echo "--- code by package, $depth name parts deep: KiB in dex, methods"
      printf '%s\n' "$packages" | awk -v d="$depth" '$1 == "P" { n = split($6, parts, ".") } $1 == "P" && (n == d || (d == 2 && n < 2)) {
          printf "%8.0f %7d %s\n", $5 / 1024, $3, $6
        }' | sort -nr | first 30 || true
    done
  fi
  aapt2="$(ls -d "${ANDROID_HOME:-/nonexistent}"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -1 || true)"
  if [ -n "$aapt2" ]; then
    echo "--- resource table: values by type (one per name and language or screen it has a value for)"
    "$aapt2" dump resources "$apk" 2>/dev/null | awk '
        /^  type [^ ]+ id=/ { type = $2; next }
        /^      \(/ { values[type]++; if ($1 != "()") configured[type]++ }
        /^    resource / { names[type]++ }
        END { for (t in values) printf "%8d values %7d names %8d not default  %s\n", values[t], names[t], configured[t], t }
      ' | sort -nr | first 15 || true
    echo "--- strings: languages with the most values"
    "$aapt2" dump resources "$apk" 2>/dev/null | awk '
        /^  type [^ ]+ id=/ { type = $2; next }
        type == "string" && /^      \(/ { n = $1; gsub(/[()]/, "", n); if (n == "") n = "default"; count[n]++ }
        END { for (c in count) printf "%7d %s\n", count[c], c }
      ' | sort -nr | first 10 || true
    echo "    ($("$aapt2" dump resources "$apk" 2>/dev/null | awk '/^  type [^ ]+ id=/ { t = $2 } t == "string" && /^      \(/ { print $1 }' | sort -u | wc -l || true) string configurations in all)"
  fi
done
