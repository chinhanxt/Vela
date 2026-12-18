#!/usr/bin/env bash
# Median and p90 of each step of Vela's spoken turns, in ms after the person stopped talking.
# Reads the "VelaLatency words=… sent=… text=… sound=… acted=…" lines the app logs (one per turn).
#   ANDROID_SERIAL=<device> tools/voice/vela-latency.sh            # from the phone's log buffer
#   tools/voice/vela-latency.sh saved-logcat.txt                    # from a saved log
set -euo pipefail

if [[ $# -gt 0 ]]; then
  src=$(cat "$@")
else
  : "${ANDROID_SERIAL:?set ANDROID_SERIAL to the phone to read}"
  src=$(adb -s "$ANDROID_SERIAL" logcat -d -s VelaLatency)
fi

grep -o 'VelaLatency words=.*' <<<"$src" | awk '
  function pct(arr, n, p,   i) { i = int((n - 1) * p + 0.5) + 1; return arr[i] }
  {
    turns++
    for (f = 2; f <= NF; f++) {
      split($f, kv, "=")
      k = kv[1]; if (!(k in seen)) { seen[k] = 1; order[++cols] = k }
      if (kv[2] != "-") { n[k]++; v[k, n[k]] = kv[2] + 0 }
    }
  }
  END {
    if (!turns) { print "no VelaLatency lines" > "/dev/stderr"; exit 1 }
    printf "%d turns\n%-7s %5s %7s %7s\n", turns, "stage", "n", "p50", "p90"
    for (c = 1; c <= cols; c++) {
      k = order[c]; m = n[k] + 0
      if (!m) { printf "%-7s %5d %7s %7s\n", k, 0, "-", "-"; continue }
      delete a
      for (i = 1; i <= m; i++) a[i] = v[k, i]
      # insertion sort: a handful of turns
      for (i = 2; i <= m; i++) { x = a[i]; j = i - 1; while (j > 0 && a[j] > x) { a[j + 1] = a[j]; j-- } a[j + 1] = x }
      printf "%-7s %5d %7d %7d\n", k, m, pct(a, m, 0.5), pct(a, m, 0.9)
    }
  }'
