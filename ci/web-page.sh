#!/usr/bin/env bash
# Runs the tests under app/src/androidTest on an Android 13 emulator with the owner's screen.
# Needs KVM. Results land in out/.
set -uo pipefail
cd "$(dirname "$0")/.."
OUT="$PWD/out"; WORK="${RUNNER_TEMP:-/tmp}/webpage"; IMAGE="system-images;android-33;google_apis;x86_64"
SDK="${ANDROID_HOME:-/usr/local/lib/android/sdk}"
export ANDROID_HOME="$SDK" ANDROID_SDK_ROOT="$SDK" ANDROID_AVD_HOME="$WORK/avd"
mkdir -p "$OUT" "$ANDROID_AVD_HOME"
say() { echo "$*" | tee -a "$OUT/summary.txt"; }
chmod +x gradlew
# The build and the phone don't need each other until the tests start.
./gradlew assembleDebug assembleDebugAndroidTest >"$OUT/build.log" 2>&1 & BUILD=$!
CLI="$SDK/cmdline-tools/latest/bin"
(set +o pipefail; yes 2>/dev/null | "$CLI/sdkmanager" --install platform-tools emulator "$IMAGE") >"$OUT/sdk.log" 2>&1 || { say "FAIL the Android image"; exit 1; }
export PATH="$SDK/platform-tools:$SDK/emulator:$PATH"
echo no | "$CLI/avdmanager" create avd -f -n page -k "$IMAGE" >>"$OUT/sdk.log" 2>&1
printf 'hw.lcd.width=720\nhw.lcd.height=1612\nhw.lcd.density=320\nhw.ramSize=4096\ndisk.dataPartition.size=6G\n' >>"$ANDROID_AVD_HOME/page.avd/config.ini"
nohup emulator -avd page -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics -gpu swiftshader_indirect >"$OUT/emulator.log" 2>&1 & EMU=$!
trap 'adb emu kill >/dev/null 2>&1; kill $EMU 2>/dev/null' EXIT
wait $BUILD || { grep -E '^e: |What went wrong' -A3 "$OUT/build.log" | head -40; say "FAIL the build"; exit 1; }
timeout 240 adb wait-for-device || { say "FAIL the phone did not start"; exit 1; }
for _ in $(seq 120); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
say "Screen: $(adb shell wm size | tr -d '\r')"
say "Web page engine: $(adb shell dumpsys webviewupdate 2>/dev/null | grep -m1 'Current WebView package' | tr -d '\r')"
adb install -r -t app/build/outputs/apk/debug/app-debug.apk >/dev/null && adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk >/dev/null || { say "FAIL installing"; exit 1; }
timeout 600 adb shell am instrument -w -r com.deathknell.vellumnovel.test/androidx.test.runner.AndroidJUnitRunner >"$OUT/tests.txt" 2>&1
grep -E '^(OK|FAILURES|Tests run)|INSTRUMENTATION_STATUS: stack|Error in|AssertionError|Exception' "$OUT/tests.txt" | head -40 | tee -a "$OUT/summary.txt"
adb logcat -d -v time '*:W' 2>/dev/null | grep -iE 'deathknell|chromium' | tail -200 >"$OUT/logcat.txt"
grep -qE '^OK \(' "$OUT/tests.txt"
