"""Drives ci/app-update.sh: 8.0.0 updates to 8.1.0 with Android's questions, then to 8.2.0."""
import hashlib
import json
import re
import sys
import time
from pathlib import Path

from phone_lib import App, Failed, Phone, sh

page, out = Path(sys.argv[1]), Path(sys.argv[2])
app, p = App("com.deathknell.vellumnovel"), Phone(out)
p.deadline = time.time() + 540


def say(line):
    print(line, flush=True)
    with open(out / "summary.txt", "a") as f:
        f.write(line + "\n")


def offer(version):
    apk = page / f"{version}.apk"
    (page / "latest").write_text(json.dumps({
        "tag_name": f"v{version}", "draft": False, "prerelease": False, "body": "- A test of the updater",
        "assets": [{"name": f"VellumNovel-v{version}.apk", "size": apk.stat().st_size,
                    "digest": "sha256:" + hashlib.sha256(apk.read_bytes()).hexdigest(),
                    "browser_download_url": f"http://localhost:8000/{version}.apk"}]}))


def version():
    m = re.search(r"versionName=(\S+)", sh(f"dumpsys package {app.pkg}"))
    return m.group(1) if m else ""


def until(version_wanted, seconds=60):
    end = time.time() + seconds
    while time.time() < end:
        if version() == version_wanted:
            return say(f"OK   {version_wanted} is installed")
        time.sleep(1)
    p.picture(f"stuck-{version_wanted}")
    raise Failed(f"still {version()}, wanted {version_wanted}")


def forget_last_look():
    """The next start looks again at once instead of in six hours."""
    app.stop()
    f = f"{app.home}/shared_prefs/care.xml"
    sh(f"sed -i -E 's/appCheckAt&quot;:[0-9]+/appCheckAt\\&quot;:1/' {f}")


try:
    offer("8.0.0")
    app.install(page / "8.0.0.apk")
    app.allow_files()
    app.start()
    time.sleep(5)
    if p.has("text~^VellumNovel 8"):
        raise Failed("it offered the version that is installed")
    sh(f"echo kept > {app.home}/files/kept.txt")

    offer("8.1.0")
    forget_last_look()
    app.start()
    p.wait("text=VellumNovel 8.1.0", 40)
    p.picture("1-asks")
    p.tap("text=Update")
    time.sleep(3)
    p.picture("2-allow")
    say("     after Update: " + " / ".join(p.look().words()[:8]))
    sh(f"appops set {app.pkg} REQUEST_INSTALL_PACKAGES allow")
    p.back()
    p.wait(["text~^(update|install)$"], 40)
    time.sleep(1)
    p.picture("3-android")
    say("     Android asks: " + " / ".join(p.look().words()[:8]))
    if version() != "8.0.0":
        raise Failed("it installed without a question the first time")
    p.tap(["text~^(update|install)$"])
    until("8.1.0")
    app.start()
    time.sleep(4)
    if p.has("text~^VellumNovel 8"):
        raise Failed("it asks again after the update")

    offer("8.2.0")
    forget_last_look()
    app.start()
    p.wait("text=VellumNovel 8.2.0", 40)
    p.tap("text=Update")
    try:
        until("8.2.0", 25)
        say("     and Android had no question the second time")
    except Failed:
        p.tap(["text~^(update|install)$"])
        until("8.2.0")
    if sh(f"cat {app.home}/files/kept.txt").strip() != "kept":
        raise Failed("the app's files are gone")
    app.start()
    p.wait("any=Library", 20)
    p.picture("4-after")
    say("OK   its files are still there and it opens")
except Exception as e:
    p.deadline = time.time() + 30
    p.picture("problem")
    say(f"FAIL {e!r}")
    sys.exit(1)
