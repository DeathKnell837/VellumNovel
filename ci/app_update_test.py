"""Drives ci/app-update.sh: 8.0.0 updates to 8.1.0 after Android's switch is turned on, then to 8.2.0."""
import hashlib
import json
import re
import sqlite3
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
            time.sleep(5)  # the number is there a moment before Android lets the app start again
            return say(f"OK   {version_wanted} is installed")
        time.sleep(1)
    p.picture(f"stuck-{version_wanted}")
    raise Failed(f"still {version()}, wanted {version_wanted}")


def done(new):
    """Android may ask once more or not. Both are fine, as long as the reader tapped Update before."""
    try:
        until(new, 25)
        say("     and Android had no question of its own")
    except Failed:
        p.tap(["text~^(update|install)$"])
        until(new)


def forget_last_look():
    """The next start looks again at once instead of in six hours."""
    app.stop()
    f = f"{app.home}/shared_prefs/care.xml"
    sh(f"sed -i -E 's/appCheckAt&quot;:[0-9]+/appCheckAt\\&quot;:1/' {f}")


def homeless(count):
    """Novels as a restored list leaves them: a place, but no chapters and no source."""
    app.stop()
    db = app.pull(out / "work")
    c = sqlite3.connect(db)
    now = int(time.time() * 1000)
    for i in range(count):
        row = dict(id=f"tracked_{i}", sourceId="tracked", externalId=str(i), title=f"Quillfen Vorratha {i}", author="Oriel Quist", synopsis="",
                   tagsCsv="", status="Tracked", categoryId=1, inLibrary=1, totalChapters=50, downloadedChapters=0, lastReadChapterIndex=4,
                   lastReadParagraphIndex=0, lastReadAt=now, addedAt=now, updatedAt=now, sourceUrl="", userNotes="", autoFixApplied=0, rating=0.0, language="en")
        c.execute(f"INSERT INTO novels ({','.join(row)}) VALUES ({','.join('?' * len(row))})", list(row.values()))
    c.commit()
    c.execute("PRAGMA wal_checkpoint(TRUNCATE)")
    c.close()
    app.push(db)


def seen(what, check, seconds=20):
    end = time.time() + seconds
    while not check():
        if time.time() > end:
            raise Failed(what)
        time.sleep(0.3)
    say(f"OK   {what}")


def moves_in_background():
    """Long work goes on when the reader leaves the app, and a notification tells about it."""
    homeless(12)
    sh(f"pm revoke {app.pkg} android.permission.POST_NOTIFICATIONS")  # the install gave it
    # Sites that never answer keep it busy for a while, and no real site is asked.
    for tool in ("iptables", "ip6tables"):
        sh(f"{tool} -I OUTPUT -p tcp --dport 443 -j DROP; {tool} -I OUTPUT -p udp --dport 443 -j DROP")
    sh("logcat -c")
    sh(f"am start -n {app.pkg}/.MainActivity -a {app.pkg}.OPEN_MOVES")
    p.wait("text=Move 12 novels", 30)
    p.picture("5-find-sources")
    p.tap("text=Move 12 novels")
    p.wait("text~^allow$", 10)
    p.picture("6-may-it-notify")
    p.tap("text~^allow$")
    time.sleep(2)  # as a person would
    sh("input keyevent 3")
    notes = lambda: sh("dumpsys notification --noredact")
    service = lambda: sh(f"dumpsys activity services {app.pkg}")
    seen("it works on after the app was left", lambda: "WorkService" in service() and "isForeground=true" in service())
    seen("a notification shows how far it is", lambda: "Finding sources" in notes())
    sh("cmd statusbar expand-notifications")
    time.sleep(2)
    p.picture("7-notification")
    sh("cmd statusbar collapse")
    sh(f"am start -n {app.pkg}/.MainActivity -a {app.pkg}.OPEN_MOVES")
    if p.has("text=Stop"):
        p.tap("text=Stop")
    seen("it tells when it ended", lambda: re.search("Finding sources (is done|stopped)", notes()))
    seen("and Android's service is gone", lambda: "WorkService" not in service())
    p.picture("8-ended")
    if "FATAL EXCEPTION" in sh("logcat -d -v brief AndroidRuntime:E *:S"):
        raise Failed("the app crashed")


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
    done("8.1.0")
    app.start()
    time.sleep(4)
    if p.has("text~^VellumNovel 8"):
        raise Failed("it asks again after the update")

    offer("8.2.0")
    forget_last_look()
    app.start()
    p.wait("text=VellumNovel 8.2.0", 40)
    p.tap("text=Update")
    done("8.2.0")
    if sh(f"cat {app.home}/files/kept.txt").strip() != "kept":
        raise Failed("the app's files are gone")
    app.start()
    p.wait("any=Library", 20)
    p.picture("4-after")
    say("OK   its files are still there and it opens")
    moves_in_background()
except Exception as e:
    p.deadline = time.time() + 30
    p.picture("problem")
    say(f"FAIL {e!r}")
    sys.exit(1)
