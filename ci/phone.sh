#!/usr/bin/env bash
# Tests the app on an Android 13 emulator with the owner's screen: 720x1612, 320 dpi,
# three buttons at the bottom. What it checks is written at the top of ci/phone_test.py.
# Needs an Android SDK and KVM. Results land in out/.
set -uo pipefail
cd "$(dirname "$0")/.."
OUT="$PWD/out"; WORK="${RUNNER_TEMP:-/tmp}/phone"; APKS="${PHONE_APKS:-$WORK/apks}"
OLD_TAG=v1.4.0
IMAGE="system-images;android-33;default;x86_64"
SDK="${ANDROID_HOME:-/usr/local/lib/android/sdk}"
export ANDROID_HOME="$SDK" ANDROID_SDK_ROOT="$SDK" ANDROID_AVD_HOME="$WORK/avd"
mkdir -p "$OUT" "$WORK" "$APKS" "$ANDROID_AVD_HOME"
say() { echo "$*" | tee -a "$OUT/summary.txt"; }
stop() { say "FAIL           $*"; exit 1; }
took() { say "  $1: $((SECONDS - T))s"; T=$SECONDS; }
T=$SECONDS

# --- Apps. Release builds without the release key, so both get the shared throwaway key below.
# That is the same shrunk code the owner installs, which a debug build is not.
build() { # folder, then gradle tasks
  local dir="$1"; shift
  (cd "$dir" && chmod +x gradlew && env -u VELLUM_KEYSTORE_PATH ./gradlew "$@" \
    -x lintVitalAnalyzeRelease -x lintVitalReportRelease -x lintVitalRelease) >>"$OUT/build.log" 2>&1
}
if [ ! -f "$APKS/old/app.apk" ]; then
  git fetch -q --depth 1 origin "refs/tags/$OLD_TAG:refs/tags/$OLD_TAG" 2>/dev/null
  git worktree add -f "$WORK/old-src" "$OLD_TAG" >/dev/null 2>&1 || stop "no source for $OLD_TAG"
  build "$WORK/old-src" assembleRelease || { tail -40 "$OUT/build.log"; stop "$OLD_TAG does not build"; }
  mkdir -p "$APKS/old" && cp "$WORK/old-src/app/build/outputs/apk/release/app-release.apk" "$APKS/old/app.apk"
  took "building $OLD_TAG"
fi
if [ ! -f "$APKS/new/app.apk" ] || [ ! -f "$APKS/new/test.apk" ]; then
  build "$PWD" assembleRelease assemblePreview -x lintVitalAnalyzePreview -x lintVitalReportPreview -x lintVitalPreview ||
    { grep -E '^e: |What went wrong' -A3 "$OUT/build.log" | head -60; tail -30 "$OUT/build.log"; stop "this branch does not build"; }
  mkdir -p "$APKS/new"
  cp app/build/outputs/apk/release/app-release.apk "$APKS/new/app.apk"
  cp app/build/outputs/apk/preview/app-preview.apk "$APKS/new/test.apk"
  took "building this branch"
fi
rm -rf "$WORK/signed" && mkdir -p "$WORK/signed"
keytool -genkeypair -keystore "$WORK/key.p12" -storetype PKCS12 -storepass android -alias k -keyalg RSA \
  -dname "CN=Phone test" -validity 30 >/dev/null 2>&1
SIGNER="$(ls "$SDK"/build-tools/*/apksigner | sort -V | tail -1)"
for v in old new; do
  # The files from the releases page keep the owner's signature: whether one updates the other is the question.
  [ -n "${PHONE_RELEASES:-}" ] && cp "$APKS/$v/app.apk" "$WORK/signed/$v.apk" && continue
  "$SIGNER" sign --ks "$WORK/key.p12" --ks-pass pass:android --out "$WORK/signed/$v.apk" "$APKS/$v/app.apk" || stop "signing $v"
done
say "  size: $OLD_TAG $(stat -c %s "$APKS/old/app.apk"), new $(stat -c %s "$APKS/new/app.apk") bytes"

# --- Books
python3 ci/phone_books.py "$WORK/books" 220 >"$WORK/books.json" || stop "making the books"

# --- Phone
CLI="$SDK/cmdline-tools/latest/bin"; [ -d "$CLI" ] || CLI="$(ls -d "$SDK"/cmdline-tools/*/bin | tail -1)"
(set +o pipefail; yes 2>/dev/null | "$CLI/sdkmanager" --install platform-tools emulator "$IMAGE") >"$OUT/sdk.log" 2>&1 || stop "installing the Android 13 image, see sdk.log"
export PATH="$SDK/platform-tools:$SDK/emulator:$PATH"
echo no | "$CLI/avdmanager" create avd -f -n phone -k "$IMAGE" >>"$OUT/sdk.log" 2>&1 || stop "making the phone, see sdk.log"
CONFIG="$ANDROID_AVD_HOME/phone.avd/config.ini"
sed -i -E '/^(hw\.lcd\.|hw\.ramSize|vm\.heapSize|hw\.keyboard|hw\.mainKeys|hw\.gpu|disk\.dataPartition|hw\.cpu\.ncore|skin\.|showDeviceFrame|fastboot)/d' "$CONFIG"
cat >>"$CONFIG" <<'C'
hw.lcd.width=720
hw.lcd.height=1612
hw.lcd.density=320
hw.ramSize=6144
vm.heapSize=512
hw.cpu.ncore=4
hw.keyboard=yes
hw.mainKeys=no
hw.gpu.enabled=yes
hw.gpu.mode=swiftshader_indirect
disk.dataPartition.size=8G
showDeviceFrame=no
C
[ -w /dev/kvm ] || stop "no KVM on this machine"
nohup emulator -avd phone -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics -gpu swiftshader_indirect \
  -camera-back none -camera-front none -accel on >"$OUT/emulator.log" 2>&1 &
EMU=$!
trap 'adb emu kill >/dev/null 2>&1; kill $EMU 2>/dev/null; rm -rf "$OUT/work"' EXIT
timeout 240 adb wait-for-device || stop "the emulator did not start, see emulator.log"
for _ in $(seq 120); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] || stop "Android did not finish starting"
adb root >/dev/null; sleep 2; timeout 60 adb wait-for-device
[ "$(adb shell id -u | tr -d '\r')" = 0 ] || stop "no root on the emulator, the app's data can't be read"
adb logcat -G 16M
adb shell '
cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton
settings put secure immersive_mode_confirmations confirmed
settings put secure show_ime_with_hard_keyboard 0
settings put global hide_error_dialogs 1
settings put global window_animation_scale 0
settings put global transition_animation_scale 0
settings put global animator_duration_scale 0
settings put system accelerometer_rotation 0
settings put system user_rotation 0
settings put system screen_off_timeout 1800000
settings put global stay_on_while_plugged_in 7
input keyevent 82
mkdir -p /sdcard/Download/Epub' >/dev/null 2>&1
adb push "$WORK/books/." /sdcard/Download/Epub/ >/dev/null || stop "copying the books"
took "starting the phone"

timeout "${PHONE_TEST_SECONDS:-3000}" python3 ci/phone_test.py --old "$WORK/signed/old.apk" --new "$WORK/signed/new.apk" \
  --test "$APKS/new/test.apk" --books "$WORK/books" --books-info "$WORK/books.json" --out "$OUT"
code=$?
[ $code = 124 ] && say "FAIL           the whole test ran out of time"
adb logcat -d -v time '*:W' 2>/dev/null | grep -i deathknell | tail -400 >"$OUT/logcat.txt"
took "the test"
exit $code
