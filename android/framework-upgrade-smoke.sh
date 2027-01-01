#!/usr/bin/env bash
set -euo pipefail
trap 'adb logcat -d -t 1000 > emulator/final-logcat.txt 2>&1 || true; adb logcat -d -b crash || true; tail -200 emulator/final-logcat.txt || true' EXIT
pkg=org.tvbridge.browser.gecko.dev
adb install --no-incremental emulator/baseline-resigned.apk
adb shell am start -W -n "$pkg/com.phlox.tvwebbrowser.activity.main.MainActivity"
sleep 3
adb shell am force-stop "$pkg"
# Seed real V85 preference names in the existing app data with the debug-only run-as.
adb shell run-as "$pkg" mkdir -p shared_prefs files
printf '%s' 'v85-user-data' | adb shell "run-as $pkg sh -c 'cat > files/release_smoke_marker'"
printf '%s' '<?xml version="1.0" encoding="utf-8" standalone="yes"?><map><string name="marker">preserved_v85</string></map>' | adb shell "run-as $pkg sh -c 'cat > shared_prefs/tvbridge_release_smoke.xml'"
printf '%s' '<?xml version="1.0" encoding="utf-8" standalone="yes"?><map><boolean name="muted" value="true"/></map>' | adb shell "run-as $pkg sh -c 'cat > shared_prefs/tv_bridge_audio_v1.xml'"
printf '%s' '<?xml version="1.0" encoding="utf-8" standalone="yes"?><map><string name="engine">gecko</string></map>' | adb shell "run-as $pkg sh -c 'cat > shared_prefs/tv_bridge_engine_v1.xml'"
adb shell run-as "$pkg" cat files/release_smoke_marker
adb install -r emulator/production-resigned.apk
adb install emulator/framework-smoke.apk
# Independently prove that the release application itself can start before instrumentation.
adb logcat -c
adb shell am start -W -n "$pkg/com.phlox.tvwebbrowser.activity.main.MainActivity"
sleep 5
adb shell pidof "$pkg"
adb logcat -d -s TVBridgeLifecycle:I AndroidRuntime:E '*:S'
adb shell am force-stop "$pkg"
# Confirm app is no longer debuggable; no device-wide changes.
if adb shell run-as "$pkg" id 2>&1 | grep -q 'uid='; then echo "Release remained debuggable"; exit 1; fi
for engine in gecko chromium; do
  adb shell am force-stop "$pkg"
  adb logcat -c
  result=$(adb shell am instrument -w -r -e expectedEngine "$engine" org.tvbridge.releasecheck/.UpgradeInstrumentation || true)
  printf '%s\n' "$result"
  grep -F "SMOKE_PASS engine=$engine" <<< "$result"
  grep -F 'INSTRUMENTATION_CODE: -1' <<< "$result"
  adb logcat -d -s TVBridgeLifecycle:I '*:S' | tee "emulator/$engine-startup.log"
  grep -F "engine=$engine event=engine_selected" "emulator/$engine-startup.log"
done
echo 'Verified in-place V85 -> optimized V87 upgrade and Gecko/Chromium startup; test certificate only.'
