#!/usr/bin/env bash
# Installs and launches the exported smoke APK on an API-18 emulator.
# On failure, publishes adb/logcat diagnostics as workflow annotations (readable via the checks API).
set -u
APK=${1:-/tmp/smoke.apk}
PKG=com.folio.smoke
OUT=/tmp/smoke-diag
mkdir -p "$OUT"

annotate() { # title, file
  local text
  text=$(head -c 12000 "$2" | sed -e 's/%/%25/g' -e 's/\r/%0D/g' -e ':a;N;$!ba;s/\n/%0A/g')
  echo "::error title=$1::$text"
}

fail() {
  echo "::error::$1"
  adb logcat -d -v brief > "$OUT/logcat.txt" 2>&1
  grep -i -E "folio|smoke|AndroidRuntime|FATAL|Exception|Error|PackageManager|dalvik|Process" "$OUT/logcat.txt" | tail -60 > "$OUT/logcat-filtered.txt"
  annotate "logcat-filtered" "$OUT/logcat-filtered.txt"
  adb shell getprop ro.build.version.release > "$OUT/env.txt" 2>&1
  adb shell getprop ro.build.version.sdk >> "$OUT/env.txt" 2>&1
  annotate "device-env" "$OUT/env.txt"
  exit 1
}

adb wait-for-device
adb shell 'while [ "$(getprop sys.boot_completed | tr -d "\r")" != "1" ]; do sleep 2; done'
adb shell getprop ro.build.version.release > "$OUT/env.txt" 2>&1
adb shell getprop ro.build.version.sdk >> "$OUT/env.txt" 2>&1
adb shell getprop ro.product.cpu.abi >> "$OUT/env.txt" 2>&1
echo "device: $(tr '\n' ' ' < "$OUT/env.txt")"

adb install -r "$APK" > "$OUT/install.txt" 2>&1
cat "$OUT/install.txt"
grep -q "Success" "$OUT/install.txt" || fail "adb install failed"

adb shell am start -W -n "$PKG/dev.folio.runtime.EntryActivity" > "$OUT/start.txt" 2>&1
cat "$OUT/start.txt"
grep -q "Status: ok" "$OUT/start.txt" || fail "am start did not report Status: ok"

sleep 3
adb shell ps > "$OUT/ps.txt" 2>&1
grep -q "$PKG" "$OUT/ps.txt" || fail "app process is not running 3 seconds after launch"
echo "smoke test passed"
