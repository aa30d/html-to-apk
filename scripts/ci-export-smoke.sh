#!/usr/bin/env bash
# Exports the smoke APK on the API-35 emulator and pulls it to /tmp/smoke.apk.
# Failures are published as workflow annotations so they can be read via the checks API.
set -u
OUT=/tmp/smoke-export
mkdir -p "$OUT"
REMOTE=/sdcard/Android/data/dev.folio.app/files/smoke.apk

annotate() {
  local text
  text=$(tail -c 8000 "$2" | sed -e 's/%/%25/g' -e 's/\r/%0D/g' -e ':a;N;$!ba;s/\n/%0A/g')
  echo "::error title=$1::$text"
}

# Install instead of connectedAndroidTest: that task uninstalls the app afterwards, and the APK must still be on the device.
bash ../scripts/ci-run.sh ./gradlew --stacktrace :app:installDebug :app:installDebugAndroidTest > "$OUT/gradle.log" 2>&1
rc=$?
if [ $rc -ne 0 ]; then
  annotate gradle-output "$OUT/gradle.log"
  echo "::error::installing debug and test APKs failed with exit code $rc"
  exit $rc
fi

timeout 300 adb shell am instrument -w -e class 'dev.folio.app.ApkExportInstrumentedTest#saveSmokeApkForLegacyInstall' dev.folio.app.test/androidx.test.runner.AndroidJUnitRunner > "$OUT/instrument.txt" 2>&1
if ! grep -q "OK (1 test)" "$OUT/instrument.txt"; then
  annotate instrument-output "$OUT/instrument.txt"
  echo "::error::smoke export instrumentation did not pass"
  exit 1
fi

# Locate the file the instrumented test wrote; the app-specific path can differ between images.
timeout 60 adb shell 'find /storage /sdcard /data/local/tmp -name smoke.apk 2>/dev/null' > "$OUT/find.txt" 2>&1
annotate smoke-locations "$OUT/find.txt"
REMOTE=$(tr -d '\r' < "$OUT/find.txt" | grep -m1 'smoke.apk' || true)
[ -n "$REMOTE" ] || { echo "::error::smoke.apk not found on device"; exit 1; }
timeout 120 adb pull "$REMOTE" /tmp/smoke.apk > "$OUT/pull.txt" 2>&1 || { annotate adb-pull "$OUT/pull.txt"; exit 1; }
python3 -c "import sys,zipfile;sys.exit(0 if zipfile.is_zipfile(sys.argv[1]) else 1)" /tmp/smoke.apk || { echo "::error::pulled smoke.apk is not a zip"; exit 1; }
echo "smoke APK exported: $(stat -c %s /tmp/smoke.apk) bytes"
