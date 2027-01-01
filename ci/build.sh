#!/usr/bin/env bash
# Unit tests, Compose pictures at 720x1612 and the test APK. Results land in out/.
set -uo pipefail
chmod +x gradlew
mkdir -p out
fail=0
run() {
  local name="$1"; shift
  echo "== $name: $*" | tee -a out/summary.txt
  if timeout -k 20 12m "$@" >"out/$name.log" 2>&1; then echo "OK   $name" | tee -a out/summary.txt
  else
    fail=1; echo "FAIL $name" | tee -a out/summary.txt
    grep -E '^e: |^w: .*error|FAILED|error:|What went wrong|Exception|Caused by|AssertionError|expected' "out/$name.log" | head -120 | tee -a out/summary.txt
    tail -40 "out/$name.log"
  fi
}
# The picture tests need these files, and one failed download would fail every one of them.
repo="$HOME/.m2/repository/org/robolectric/android-all-instrumented"
for v in 13-robolectric-9030017-i7 15-robolectric-12650502-i7; do
  mkdir -p "$repo/$v"
  for e in pom pom.sha512 jar jar.sha512; do
    f="$repo/$v/android-all-instrumented-$v.$e"
    [ -s "$f" ] || curl -fsSL --connect-timeout 15 --speed-limit 200000 --speed-time 20 --retry 8 --retry-all-errors --retry-delay 5 -o "$f" \
      "https://repo1.maven.org/maven2/org/robolectric/android-all-instrumented/$v/android-all-instrumented-$v.$e" || rm -f "$f"
  done
done
[ "$(ls "$repo"/*/*.jar 2>/dev/null | wc -l)" = 2 ] && touch out/robolectric.ok
bash ci/media-check.sh || true
run compile ./gradlew compileDebugKotlin compileDebugUnitTestKotlin --continue --stacktrace
if [ $fail = 0 ]; then
  # Tests that hang would otherwise hide which one it was.
  ( for _ in $(seq 84); do sleep 5; [ -e out/tests.done ] && exit; done
    pid=$(jps -l | grep GradleWorkerMain | cut -d' ' -f1 | head -1)
    [ -n "$pid" ] && { timeout 20 jstack "$pid" >out/stuck.txt 2>&1; kill -9 "$pid"; echo "The tests hung, see stuck.txt" >>out/summary.txt; } ) >/dev/null 2>&1 &
  run tests ./gradlew testDebugUnitTest -Dvellum.captureScreenshots=true --continue
  touch out/tests.done
  run preview ./gradlew assemblePreview
fi
python3 - <<'P' | tee -a out/summary.txt
import glob, xml.etree.ElementTree as E
t=f=s=0
for p in sorted(glob.glob("app/build/test-results/testDebugUnitTest/TEST-*.xml")):
    r=E.parse(p).getroot(); a=r.attrib
    t+=int(a["tests"]); f+=int(a["failures"])+int(a["errors"]); s+=int(a["skipped"])
    print(a["name"].split(".")[-1], a["tests"], "fail", int(a["failures"])+int(a["errors"]), "skip", a["skipped"], a["time"]+"s")
    for c in r.iter("testcase"):
        for x in list(c.findall("failure"))+list(c.findall("error")):
            print("  FAILED", c.attrib["name"], (x.text or "")[:1800])
print("TOTAL", t, "failed", f, "skipped", s)
P
mkdir -p out/pictures
cp -r app/build/pictures/* out/pictures/ 2>/dev/null || true
cp -r app/build/reports/custom/* out/ 2>/dev/null || true
mkdir -p out/schemas; cp -r app/schemas/*/*.json out/schemas/ 2>/dev/null || true
cp app/build/outputs/apk/preview/*.apk out/ 2>/dev/null || true
exit $fail
