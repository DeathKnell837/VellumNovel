"""Tools for ci/phone_test.py: adb, finding things on the screen, reading the app's data."""
import hashlib
import re
import shlex
import sqlite3
import struct
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path


class Missing(Exception):
    """Something on the screen could not be found, so a check could not be made."""


class Failed(Exception):
    """A check was made and the app did the wrong thing."""


# ---------------------------------------------------------------- adb

def adb(*args, timeout=60, binary=False, check=False):
    try:
        p = subprocess.run(["adb", *map(str, args)], capture_output=True, timeout=timeout)
    except subprocess.TimeoutExpired:
        if check:
            raise Missing(f"adb {' '.join(map(str, args))[:80]} took over {timeout}s")
        return b"" if binary else ""
    if check and p.returncode != 0:
        raise Missing(f"adb {' '.join(map(str, args))[:80]}: {p.stderr.decode(errors='replace')[:300]}")
    return p.stdout if binary else p.stdout.decode(errors="replace")


def sh(cmd, timeout=60):
    return adb("shell", cmd, timeout=timeout).replace("\r", "")


def device_ms():
    return int(sh("date +%s%3N").strip() or 0)


# ---------------------------------------------------------------- screen

class Node:
    def __init__(self, el, parent):
        self.el, self.parent = el, parent
        self.text = el.get("text") or ""
        self.desc = el.get("content-desc") or ""
        self.cls = (el.get("class") or "").split(".")[-1]
        self.pkg = el.get("package") or ""
        self.click = el.get("clickable") == "true"
        self.scroll = el.get("scrollable") == "true"
        self.on = "true" in (el.get("selected"), el.get("checked"))
        self.enabled = el.get("enabled") != "false"
        b = list(map(int, re.findall(r"-?\d+", el.get("bounds") or ""))) or [0, 0, 0, 0]
        self.x1, self.y1, self.x2, self.y2 = b
        self.kids = []

    @property
    def cx(self):
        return (self.x1 + self.x2) // 2

    @property
    def cy(self):
        return (self.y1 + self.y2) // 2

    @property
    def label(self):
        return self.text or self.desc

    def walk(self):
        yield self
        for k in self.kids:
            yield from k.walk()

    def labels(self):
        return [n.label for n in self.walk() if n.label]


class Screen:
    def __init__(self, xml):
        self.xml = xml
        self.nodes = []
        root = ET.fromstring(xml)

        def build(el, parent):
            n = Node(el, parent)
            self.nodes.append(n)
            for c in el:
                n.kids.append(build(c, n))
            return n
        for c in root:
            build(c, None)

    def match(self, spec):
        """'text=..' exact, 'text~..' pattern, 'desc=..', 'desc~..', 'any=..', 'any~..' or 'class=..'"""
        m = re.match(r"(text|desc|any|class)([=~])(.*)$", spec, re.S)
        field, how, want = m.groups()
        rx = re.compile(want, re.I) if how == "~" else None
        for n in self.nodes:
            if n.x2 <= n.x1 or n.y2 <= n.y1:
                continue
            values = {"text": [n.text], "desc": [n.desc], "any": [n.text, n.desc], "class": [n.cls]}[field]
            if any(v and (rx.search(v) if rx else v == want) for v in values):
                yield n

    def find(self, specs, area=None):
        for spec in [specs] if isinstance(specs, str) else specs:
            for n in self.match(spec):
                if area is None or area[0] <= n.cy <= area[1]:
                    return n
        return None

    def words(self):
        return [n.label for n in self.nodes if n.label]


class Phone:
    W, H = 720, 1612

    def __init__(self, out):
        self.out = Path(out)
        (self.out / "pictures").mkdir(parents=True, exist_ok=True)
        (self.out / "screens").mkdir(parents=True, exist_ok=True)
        self.deadline = time.time() + 3600
        self.last = None

    def left(self):
        return self.deadline - time.time()

    def pause(self, seconds):
        if self.left() < 0:
            raise Missing("out of time for this step")
        time.sleep(seconds)

    def look(self, tries=4):
        for _ in range(tries):
            if self.left() < 0:
                raise Missing("out of time for this step")
            raw = adb("exec-out", "uiautomator", "dump", "/dev/tty", timeout=25)
            end = raw.rfind("</hierarchy>")
            start = raw.find("<?xml")
            if start >= 0 and end > 0:
                try:
                    self.last = Screen(raw[start:end + 12])
                    return self.last
                except ET.ParseError:
                    pass
            time.sleep(0.6)
        raise Missing("the screen could not be read (it never came to rest)")

    def wait(self, specs, seconds=12, area=None, gone=False):
        end = time.time() + seconds
        while True:
            n = self.look().find(specs, area)
            if (n is None) == gone:
                return n
            if time.time() > end:
                what = specs if isinstance(specs, str) else " or ".join(specs)
                raise Missing(f"{'still there' if gone else 'not found'}: {what[:200]}")
            self.pause(0.4)

    def has(self, specs, area=None):
        return self.look().find(specs, area) is not None

    def tap_at(self, x, y):
        sh(f"input tap {int(x)} {int(y)}")
        self.pause(0.5)

    def tap(self, specs, seconds=12, area=None):
        n = self.wait(specs, seconds, area)
        self.tap_at(n.cx, n.cy)
        return n

    def hold(self, n, ms=900):
        sh(f"input swipe {n.cx} {n.cy} {n.cx} {n.cy} {ms}")
        self.pause(0.5)

    def swipe(self, y1, y2, ms=300, x=None):
        x = x or self.W // 2
        sh(f"input swipe {x} {y1} {x} {y2} {ms}")
        self.pause(0.6)

    def scroll_to(self, specs, swipes=12, area=(110, 1420), down=True):
        """Scrolls until it shows, and stops when the page no longer moves."""
        before = None
        for _ in range(swipes + 1):
            s = self.look()
            n = s.find(specs, area)
            if n:
                return n
            now = [(x.label, x.cy) for x in s.nodes if x.label]
            if now == before:
                break
            before = now
            self.swipe(1250, 560) if down else self.swipe(560, 1250)
        what = specs if isinstance(specs, str) else " or ".join(specs)
        raise Missing(f"not on the page, also after scrolling: {what[:200]}")

    def back(self):
        sh("input keyevent 4")
        self.pause(0.7)

    def type(self, text):
        sh("input text " + shlex.quote(text.replace(" ", "%s")))
        self.pause(0.6)

    def clear_field(self, n):
        self.tap_at(n.cx, n.cy)
        sh("input keyevent 123; for i in $(seq 1 " + str(len(n.text) + 2) + "); do input keyevent 67; done", timeout=60)

    def picture(self, name, dump=True):
        png = adb("exec-out", "screencap", "-p", timeout=30, binary=True)
        if png[:4] == b"\x89PNG":
            (self.out / "pictures" / f"{name}.png").write_bytes(png)
        if dump:
            try:
                (self.out / "screens" / f"{name}.xml").write_text(self.look().xml)
            except Missing:
                pass


# ---------------------------------------------------------------- the app's data

class App:
    def __init__(self, package):
        self.pkg = package
        self.home = f"/data/data/{package}"

    def installed(self):
        return bool(sh(f"pm path {self.pkg}").strip())

    def install(self, apk):
        out = adb("install", "-r", "-g", apk, timeout=240) or ""
        if "Success" not in out:
            p = subprocess.run(["adb", "install", "-r", "-g", str(apk)], capture_output=True, timeout=240)
            out = (p.stdout + p.stderr).decode(errors="replace")
            if "Success" not in out:
                raise Failed(f"install did not work: {out.strip()[-300:]}")

    def allow_files(self):
        sh(f"appops set {self.pkg} MANAGE_EXTERNAL_STORAGE allow")

    def start(self):
        out = sh(f"am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER "
                 f"-n {self.pkg}/com.deathknell.vellumnovel.MainActivity", timeout=90)
        m = re.search(r"TotalTime: (\d+)", out)
        return int(m.group(1)) if m else None

    def stop(self):
        sh(f"am force-stop {self.pkg}")

    def pid(self):
        return sh(f"pidof {self.pkg}").strip()

    def ask(self, sql):
        """A read while the app runs. Empty when the phone has no sqlite3."""
        return sh(f"sqlite3 -readonly {self.home}/databases/vellum_novel.db {shlex.quote(sql)}", timeout=40).strip()

    def pull(self, folder):
        """Copies the database out. The app must be stopped."""
        folder = Path(folder)
        folder.mkdir(parents=True, exist_ok=True)
        for f in folder.glob("vellum_novel.db*"):
            f.unlink()
        for name in sh(f"ls {self.home}/databases").split():
            if name.startswith("vellum_novel.db"):
                adb("pull", f"{self.home}/databases/{name}", folder / name, timeout=180, check=True)
        db = folder / "vellum_novel.db"
        if not db.exists():
            raise Failed("the app has no database")
        c = sqlite3.connect(db)
        c.execute("PRAGMA wal_checkpoint(TRUNCATE)")
        c.close()
        adb("pull", f"{self.home}/files/datastore/vellum_prefs.preferences_pb", folder / "prefs.pb", timeout=30)
        return db

    def push(self, db):
        """Puts an edited database back. The app must be stopped."""
        d = f"{self.home}/databases"
        uid = sh(f"stat -c %u {self.home}").strip()
        adb("push", db, f"{d}/vellum_novel.db", timeout=180, check=True)
        sh(f"rm -f {d}/vellum_novel.db-wal {d}/vellum_novel.db-shm; chown {uid}:{uid} {d}/vellum_novel.db; "
           f"chmod 660 {d}/vellum_novel.db; restorecon -R {d}")

    def covers(self):
        out = sh(f"cd {self.home}/files/covers 2>/dev/null && sha1sum *", timeout=60)
        return dict(reversed(line.split(None, 1)) for line in out.splitlines() if len(line.split(None, 1)) == 2)


def read_prefs(path):
    """The settings file (a protobuf map of name to value) without a protobuf library."""
    path = Path(path)
    if not path.exists():
        return {}
    data = path.read_bytes()

    def varint(b, i):
        v = s = 0
        while True:
            v |= (b[i] & 127) << s
            s += 7
            i += 1
            if b[i - 1] < 128:
                return v, i

    def fields(b):
        i = 0
        while i < len(b):
            tag, i = varint(b, i)
            kind = tag & 7
            if kind == 0:
                v, i = varint(b, i)
            elif kind == 5:
                v, i = b[i:i + 4], i + 4
            elif kind == 1:
                v, i = b[i:i + 8], i + 8
            else:
                n, i = varint(b, i)
                v, i = b[i:i + n], i + n
            yield tag >> 3, v

    out = {}
    for _, entry in fields(data):
        e = dict(fields(entry))
        name = e[1].decode()
        for no, v in fields(e.get(2, b"")):
            out[name] = {1: lambda: bool(v), 2: lambda: round(struct.unpack("<f", v)[0], 4), 3: lambda: v, 4: lambda: v,
                         5: lambda: v.decode(), 6: lambda: sorted(x.decode() for _, x in fields(v)),
                         7: lambda: struct.unpack("<d", v)[0]}.get(no, lambda: v)()
    return out


def snapshot(app, folder):
    """Every row of every table, with chapter text as a hash. The app must be stopped."""
    db = app.pull(folder)
    c = sqlite3.connect(db)
    c.row_factory = sqlite3.Row
    snap = {"file": db, "version": c.execute("PRAGMA user_version").fetchone()[0],
            "check": c.execute("PRAGMA quick_check").fetchone()[0],
            "bytes": db.stat().st_size, "tables": {}}
    names = [r[0] for r in c.execute("SELECT name FROM sqlite_master WHERE type='table'")]
    for t in sorted(names):
        if t.startswith(("sqlite_", "android_", "room_")):
            continue
        pk = [r["name"] for r in c.execute(f"PRAGMA table_info(`{t}`)") if r["pk"]] or ["rowid"]
        rows = {}
        for r in c.execute(f"SELECT * FROM `{t}`"):
            d = dict(r)
            if t == "chapters":
                for k in ("rawContent", "cleanedContent"):
                    v = d[k] or ""
                    d[k] = f"{len(v)}:{hashlib.sha1(v.encode()).hexdigest()[:16]}" if v else ""
            rows["|".join(str(d[k]) for k in pk)] = d
        snap["tables"][t] = rows
    c.close()
    snap["prefs"] = read_prefs(Path(folder) / "prefs.pb")
    snap["covers"] = app.covers()
    return snap


def counts(snap):
    t = snap["tables"]
    ch = t["chapters"].values()
    return {
        "novels in the library": sum(1 for n in t["novels"].values() if n["inLibrary"]),
        "novels in all": len(t["novels"]),
        "chapters": len(ch),
        "chapters with text": sum(1 for c in ch if c["rawContent"] or c["cleanedContent"]),
        "chapters marked read": sum(1 for c in ch if c["isRead"]),
        "books started": sum(1 for n in t["novels"].values() if n["lastReadAt"] > 0 or n["lastReadChapterIndex"] > 0),
        "bookmarks": len(t["bookmarks"]), "highlights": len(t["highlights"]),
        "notes on highlights": sum(1 for h in t["highlights"].values() if h["noteText"]),
        "notes on books": sum(1 for n in t["novels"].values() if n["userNotes"]),
        "shelves": len(t["categories"]), "reading sessions": len(t["reading_sessions"]),
        "word rules": len(t["replace_rules"]), "own sources": len(t["installed_extensions"]),
        "web feeds": len(t["custom_feeds"]), "import records": len(t["import_ledger"]),
        "covers": len(snap["covers"]), "settings": len(snap["prefs"]),
    }


# What an update may change by itself, and nothing else.
SITE_ENDING = re.compile(r"\s*([|\u2013\u2014-]\s*[^|]+|\([^)]*\)|\[[^\]]*\])\s*$")
PROGRESS = ("lastReadChapterIndex", "lastReadParagraphIndex", "lastReadAt", "userNotes", "inLibrary", "contentHash",
            "sourceId", "externalId", "totalChapters", "downloadedChapters", "localCoverPath", "addedAt")
SOFT = {"source_health", "dictionary_cache"}  # rebuilt by the app at any time


def compare(old, new):
    """Returns (losses, expected changes, other changes) between two snapshots."""
    lost, expected, other = [], [], []
    if new["check"] != "ok":
        lost.append(f"the database is damaged: {new['check']}")
    for table, rows in old["tables"].items():
        now = new["tables"].get(table)
        if table in SOFT:
            continue
        if now is None:
            lost.append(f"table {table} is gone with {len(rows)} rows")
            continue
        gone = [k for k in rows if k not in now]
        if gone:
            lost.append(f"{table}: {len(gone)} of {len(rows)} rows are gone, such as {gone[:4]}")
        added = [k for k in now if k not in rows]
        if added:
            other.append(f"{table}: {len(added)} new rows, such as {added[:4]}")
        for key, was in rows.items():
            is_now = now.get(key)
            if is_now is None:
                continue
            for col, v in was.items():
                w = is_now.get(col)
                if w == v and col in is_now:
                    continue
                line = f"{table} {was.get('title') or was.get('name') or key}: {col} {str(v)[:70]!r} is now {str(w)[:70]!r}"
                if table == "novels":
                    opened = was["lastReadAt"] > 0 or was["lastReadChapterIndex"] > 0
                    if col == "title" and w and v.startswith(w) and SITE_ENDING.fullmatch(v[len(w):]):
                        expected.append(line)
                    elif col == "categoryId" and (v, w) == (1, 2) and not opened:
                        expected.append(line)
                    elif col in PROGRESS or col not in is_now:
                        lost.append(line)
                    else:
                        other.append(line)
                elif table == "chapters":
                    grew = col in ("rawContent", "cleanedContent") and not v and w
                    (other if grew or col in ("updatedAt", "autoFixCount", "wordCount") else lost).append(line)
                elif table == "import_ledger":
                    other.append(line)
                else:
                    lost.append(line)
    for k, v in old["prefs"].items():
        if new["prefs"].get(k) != v:
            lost.append(f"setting {k}: {v!r} is now {new['prefs'].get(k)!r}")
    for k, v in old["covers"].items():
        if k not in new["covers"]:
            lost.append(f"cover file {k} is gone")
    return lost, expected, other
