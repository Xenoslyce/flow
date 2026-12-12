#!/usr/bin/env bash
# Prints where each given APK's size goes: totals per part (dex, native code
# per ABI, resource table, res files, assets, signing), the biggest entries,
# and the biggest res and assets folders. Sizes are as stored in the APK
# ("packed") and unpacked ("raw"). Missing files are skipped.
set -euo pipefail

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
  entries "$apk" | sort -t$'\t' -k1,1nr | head -40 | tr '\t' ' '
  echo "--- biggest res and assets folders: packed KiB"
  entries "$apk" | awk -F'\t' '$3 ~ /^(res|assets)\// {
      n = split($3, p, "/"); key = (n > 2) ? p[1] "/" p[2] : p[1]; s[key] += $1
    }
    END { for (k in s) printf "%8.0f %s\n", s[k] / 1024, k }' | sort -nr | head -25
done
