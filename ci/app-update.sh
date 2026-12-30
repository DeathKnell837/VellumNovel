#!/usr/bin/env bash
# Lets the app update itself twice on an Android 13 emulator with the owner's screen, from a releases
# page on this computer. The apps are shrunk like a real release. Needs KVM. Results land in out/.
set -uo pipefail
cd "$(dirname "$0")/.."
OUT="$PWD/out"; WORK="${RUNNER_TEMP:-/tmp}/appupdate"; IMAGE="system-images;android-33;default;x86_64"
SDK="${ANDROID_HOME:-/usr/local/lib/android/sdk}"
export ANDROID_HOME="$SDK" ANDROID_SDK_ROOT="$SDK" ANDROID_AVD_HOME="$WORK/avd"
mkdir -p "$OUT" "$ANDROID_AVD_HOME" "$WORK/page"
say() { echo "$*" | tee -a "$OUT/summary.txt"; }
chmod +x gradlew
# Three versions, all signed with this computer's debug key.
build() {
  for v in 8.0.0 8.1.0 8.2.0; do
    env -u VELLUM_KEYSTORE_PATH ./gradlew assembleRelease -Pvellum.updates=http://localhost:8000 -Pvellum.version=$v \
      -x lintVitalAnalyzeRelease -x lintVitalReportRelease -x lintVitalRelease || return 1
    cp app/build/outputs/apk/release/app-release.apk "$WORK/page/$v.apk"
  done
}
build >"$OUT/build.log" 2>&1 & BUILD=$!
CLI="$SDK/cmdline-tools/latest/bin"
(set +o pipefail; yes 2>/dev/null | "$CLI/sdkmanager" --install platform-tools emulator "$IMAGE") >"$OUT/sdk.log" 2>&1 || { say "FAIL the Android image"; exit 1; }
export PATH="$SDK/platform-tools:$SDK/emulator:$PATH"
echo no | "$CLI/avdmanager" create avd -f -n update -k "$IMAGE" >>"$OUT/sdk.log" 2>&1
printf 'hw.lcd.width=720\nhw.lcd.height=1612\nhw.lcd.density=320\nhw.ramSize=4096\ndisk.dataPartition.size=6G\n' >>"$ANDROID_AVD_HOME/update.avd/config.ini"
nohup emulator -avd update -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics -gpu swiftshader_indirect >"$OUT/emulator.log" 2>&1 & EMU=$!
(cd "$WORK/page" && exec python3 -m http.server 8000) >"$OUT/page.log" 2>&1 & PAGE=$!
trap 'adb emu kill >/dev/null 2>&1; kill $EMU $PAGE 2>/dev/null' EXIT
wait $BUILD || { grep -E '^e: |What went wrong' -A3 "$OUT/build.log" | head -40; say "FAIL the build"; exit 1; }
timeout 240 adb wait-for-device || { say "FAIL the phone did not start"; exit 1; }
for _ in $(seq 120); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
adb root >/dev/null; sleep 2; timeout 60 adb wait-for-device
adb shell 'settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0; settings put system screen_off_timeout 1800000; input keyevent 82'
adb reverse tcp:8000 tcp:8000 >/dev/null
timeout 600 python3 ci/app_update_test.py "$WORK/page" "$OUT"
code=$?
adb logcat -d -v time '*:W' 2>/dev/null | grep -iE 'deathknell|PackageInstall' | tail -300 >"$OUT/logcat.txt"
[ $code = 0 ] && say "OK   the app updated itself twice" || say "FAIL the app did not update itself"
exit $code
