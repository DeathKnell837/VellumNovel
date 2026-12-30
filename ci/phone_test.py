#!/usr/bin/env python3
"""Drives the real app on an emulator shaped like the owner's phone. Started by ci/phone.sh.

usage: phone_test.py --old old.apk --new new.apk --test test.apk --books folder --books-info books.json --out out

1. Fills version 1.4.0 with a library, partly by hand on the screen and partly in its database.
2. Installs the new version over it and compares every saved row.
3. Opens books, walks through every page, turns, kills and restarts the app, goes offline.
4. Measures both versions the same way, and tries the test app on an empty library.

Results: summary.txt (PASS, FAIL, NOT CHECKED, note), changes.txt, speed.txt, crashes.txt, pictures/, screens/.
Leaves with 1 when anything is FAIL or NOT CHECKED.
"""
import argparse
import json
import os
import re
import sqlite3
import statistics
import sys
import time
import traceback
from pathlib import Path

from phone_lib import App, Failed, Missing, Phone, adb, compare, counts, device_ms, sh, snapshot

# ======================================================================================
# What to look for on the screen. This is the part to change when the app's words change.
# Each entry is tried from first to last. "text=" and "desc=" are exact, "~" takes a pattern,
# "any" looks at both the words shown and the description read out for an icon.
# ======================================================================================
TAB = {  # looked for in the bottom bar only
    "library": ["any=Library"],
    "discover": ["any=Discover"],
    "recent": ["any=Recent", "any=Updates"],
    "more": ["any=More", "any=Settings"],
}
BAR = (1330, 1612)  # where the bottom bar sits, in pixels from the top

FIND = {
    "search field": ["class=EditText"],
    "open search": ["desc~^search", "text~^search"],
    "leave search": ["desc~^(clear|close|clear search|close search|back)$"],
    "add books": ["desc~^(import|add book)", "text~^(auto-scan|add books|import)", "desc~add"],
    "look on the phone": ["text=Find books on this phone"],
    "import all": ["text~^add [\\d,]+ books","text~^(import|add) all\\b.*\\d", "text~^(import|add) .*\\d+ (books|files)", "text~^(import|add) all"],
    "import running": ["text~\\(\\d+/\\d+\\)", "text~\\d+ of \\d+"],
    "close notice": ["desc~^(dismiss|close)$"],
    "read": ["text~^(start reading|resume|continue|read)\\b"],
    "reader menu": ["desc~^(next chapter|chapters|toc|contents|bookmark)", "text~^next chapter"],
    "next chapter": ["desc~^next chapter", "text~^next( chapter)?$"],
    "bookmark": ["desc~^(add )?bookmark"],
    "pick a paragraph": ["desc~^highlight"],
    "note field": ["class=EditText"],
    "save highlight": ["text=Highlight", "text~^save"],
    "text settings": ["desc~^live appearance", "desc~^(text|appearance|reading settings)"],
    "text size": ["text~^(font|text) size", "desc~^(font|text) size"],
    "new shelf": ["text~^(shelf|new shelf|add shelf)$", "desc~^(new|add) shelf"],
    "create": ["text~^(create|save|add)$"],
    "move to shelf": ["desc~^move", "text~^move"],
    "light theme": ["text=Vellum Paper"],
    "text problem": ["text~could not|couldn.t|failed|no chapters|is empty|went wrong|not found"],
    "backup save": ["text=Save a backup", "text~^(save|make|create|back up).*(backup|file|now|library)", "text~^back up", "text~^export"],
    "backup restore": ["text=Choose a backup file", "text~^(bring|restore|open|load)"],
    "yes": ["text=Add to my library", "text~^(restore|bring|yes|continue|ok|add|replace|merge)"],
    "first help": ["text=Got it"],
    "picker save": ["text~^save$"],
    "not built": ["text~^not built yet"],
}
# Extra pages behind a page of More: page name -> rows to open from there. Fine when absent.
INNER = {
    "My taste": ["text~already read"],
    "NSFW sorting": ["text~^(check|review|look through|sort)"],
    "Sources": ["text~^(add|own|your)"],
}
OWN_SHELF = "Rainy days"
# ======================================================================================

MARK = re.compile(r"At bell (\d+) step (\d+)")
RETIRED = [("tapas", "tp_900001", "Tapas"), ("ao3", "ao3_900002", "AO3"), ("spacebattles", "sb_900003", "SpaceBattles"),
           ("inkitt", "ink_900004", "Inkitt"), ("wattpad", "wp_999999999999", "Wattpad")]
RETIRED_TITLES = {"tapas": "Kite Season", "ao3": "Nine Paper Boats", "spacebattles": "Engine Room Hymns",
                  "inkitt": "Velvet Weather", "wattpad": "Postcards to Orion"}
EXT_BOOK = "Underneath the Ferris Wheel"
TRACKED_BOOK = "Winterhithe Express"


class Run:
    def __init__(self, a):
        self.a = a
        self.out = Path(a.out)
        self.out.mkdir(parents=True, exist_ok=True)
        self.info = json.loads(Path(a.books_info).read_text())
        self.p = Phone(self.out)
        self.app = App("com.deathknell.vellumnovel")
        self.test = App("com.deathknell.vellumnovel.test")
        self.cur = self.app
        self.bad = 0
        self.seen_crashes = set()
        self.speeds = {}
        self.keep = {}
        self.t0 = time.time()

    # ------------------------------------------------------------ results

    def say(self, line):
        line = f"{line}"
        print(line, flush=True)
        with open(self.out / "summary.txt", "a") as f:
            f.write(line + "\n")

    def note(self, line):
        self.say(f"  note         {line}")

    def step(self, name, fn, seconds=180, need=None):
        """Runs one step. Whatever happens in it, the next one still runs."""
        if need and not self.keep.get(need):
            self.bad += 1
            return self.say(f"NOT CHECKED    {name}: it needs an earlier step ({need}) that did not work")
        self.p.deadline = time.time() + seconds
        began, how, why = time.time(), "PASS", ""
        try:
            why = fn() or ""
        except Missing as e:
            how, why = "NOT CHECKED", str(e)
        except Failed as e:
            how, why = "FAIL", str(e)
        except Exception as e:
            how, why = "NOT CHECKED", f"the test itself broke: {e!r}"
            traceback.print_exc()
        self.p.deadline = time.time() + 60
        crash = self.new_crashes()
        if crash:
            how, why = "FAIL", f"the app crashed: {crash}. {why}"
        if how in ("FAIL", "NOT CHECKED"):
            self.bad += 1
            self.p.picture("problem-" + re.sub(r"[^a-z0-9]+", "-", name.lower())[:50])
        else:
            self.keep[name] = True
        self.say(f"{how:<14} {name}{': ' if why else ''}{why}  [{time.time() - began:.0f}s]")

    def new_crashes(self):
        found = []
        log = adb("logcat", "-d", "-b", "crash", "-v", "epoch", timeout=30)
        for block in re.split(r"(?=^\s*\d+\.\d+\s+\d+\s+\d+ E AndroidRuntime: FATAL EXCEPTION)", log, flags=re.M):
            if "FATAL EXCEPTION" in block and "com.deathknell" in block and block[:40] not in self.seen_crashes:
                self.seen_crashes.add(block[:40])
                lines = [ln.split("AndroidRuntime: ", 1)[-1] for ln in block.splitlines() if "AndroidRuntime:" in ln]
                found.append(" / ".join(x.strip() for x in lines[2:4])[:260])
                with open(self.out / "crashes.txt", "a") as f:
                    f.write("\n".join(lines[:60]) + "\n\n")
        anr = adb("logcat", "-d", "-b", "system", "-v", "epoch", "-s", "ActivityManager:E", timeout=30)
        for line in anr.splitlines():
            if "ANR in com.deathknell" in line and line[:30] not in self.seen_crashes:
                self.seen_crashes.add(line[:30])
                found.append("it stopped answering (ANR)")
                with open(self.out / "crashes.txt", "a") as f:
                    f.write(anr[anr.find(line):][:4000] + "\n\n")
        return "; ".join(found)

    # ------------------------------------------------------------ moving around

    def home(self, app=None):
        """To the Library tab from wherever the app is."""
        self.cur = app or self.cur
        for _ in range(8):
            s = self.p.look()
            if not any(n.pkg == self.cur.pkg for n in s.nodes):
                self.cur.start()
                self.p.pause(1.5)
                continue
            n = s.find(TAB["library"], BAR)
            if n and s.find(TAB["discover"], BAR):  # both, as a page can have a row called Library down there
                self.p.tap_at(n.cx, n.cy)
                return
            self.p.back()
        self.cur.stop()
        self.cur.start()
        self.p.tap(TAB["library"], 20, BAR)

    def tab(self, name):
        self.home()
        if name != "library":
            self.p.tap(TAB[name], 10, BAR)
        self.p.pause(0.8)

    def search(self, words):
        self.home()
        s = self.p.look()
        leave = s.find(["desc~^clear"])
        if leave:
            self.p.tap_at(leave.cx, leave.cy)
            s = self.p.look()
        field = s.find(FIND["search field"])
        if not field:
            self.p.tap(FIND["open search"])
            field = self.p.wait(FIND["search field"])
        self.p.tap_at(field.cx, field.cy)
        self.p.type(words)
        return field.y2

    def open_book(self, title):
        """Finds a book by typing part of its name, and opens its page."""
        plain = title.split(" |")[0].split(" - ")[0]
        words = " ".join(plain.split()[-3:]) if len(plain) < 60 else " ".join(plain.split()[:4])
        below = self.search(re.sub(r"[^A-Za-z0-9 ]", "", words))
        n = self.p.wait(["text~^" + re.escape(plain[:40])], 15, (below, 1500))
        self.p.tap_at(n.cx, n.cy)
        self.p.pause(0.8)
        self.p.wait(FIND["read"] + ["text~link epub|needs a file|add (its|the|a) file"], 25)

    def close_search(self):
        self.home()
        s = self.p.look()
        n = s.find(FIND["leave search"])
        if n and s.find(FIND["search field"]):
            self.p.tap_at(n.cx, n.cy)

    def read(self, title, wait=30):
        self.open_book(title)
        self.p.tap(FIND["read"])
        at = self.marks(wait)
        help_ = self.p.last.find(FIND["first help"])
        if help_:
            self.p.picture("reader-first-help", dump=False)
            self.p.tap_at(help_.cx, help_.cy)
            self.p.pause(0.8)
            at = self.marks(wait)
        return at

    def marks(self, wait=20):
        """Chapter and paragraph of the first few paragraphs on the screen."""
        end = time.time() + wait
        while True:
            s = self.p.look()
            found = sorted((n.y1, tuple(map(int, m.groups()))) for n in s.nodes for m in [MARK.search(n.text)] if m and n.y2 > n.y1)
            if found:
                return [m for _, m in found]
            bad = s.find(FIND["text problem"])
            if bad:
                raise Failed(f"no text, the page says: {bad.label[:120]}")
            if time.time() > end:
                raise Failed(f"no chapter text on the screen, only: {s.words()[:8]}")
            self.p.pause(0.5)

    def menu(self):
        """Opens the reader's menu."""
        for _ in range(3):
            if self.p.has(FIND["reader menu"]):
                return
            self.p.tap_at(360, 806)
            self.p.pause(0.5)
        raise Missing("the reader's menu does not open with a tap in the middle")

    def no_menu(self):
        for _ in range(3):
            if not self.p.has(FIND["reader menu"]):
                return
            self.p.tap_at(360, 806)
            self.p.pause(0.5)

    def next_chapter(self):
        chapter = self.marks()[0][0]
        self.menu()
        self.p.tap(FIND["next chapter"])
        self.p.pause(1.0)
        now = self.marks()[0][0]
        if now != chapter + 1:
            raise Failed(f"Next chapter went from chapter {chapter} to {now}")
        self.no_menu()

    def read_on(self, swipes=4):
        for _ in range(swipes):
            self.p.swipe(1250, 500, 350)
        self.p.pause(1.5)  # the place is saved a moment after the page stops
        return self.marks()[0]

    @staticmethod
    def same_place(was, now, when):
        if was[0] != now[0]:
            raise Failed(f"{when}: was at chapter {was[0]} paragraph {was[1]}, now at chapter {now[0]} paragraph {now[1]}")
        if abs(was[1] - now[1]) > 2:
            raise Failed(f"{when}: right chapter, but paragraph {was[1]} became {now[1]}")
        return f"chapter {now[0]}, paragraph {was[1]} then {now[1]}"

    # ------------------------------------------------------------ 1.4.0

    def import_all(self, app, label):
        app.allow_files()
        sh(f"cmd package compile -m speed -f {app.pkg}", timeout=240)
        app.start()
        self.cur = app
        self.p.wait(TAB["library"], 40, BAR)
        self.p.picture(f"{label}-empty-library")
        self.p.tap(FIND["add books"])
        self.p.wait(FIND["look on the phone"] + FIND["import all"], 40)
        look = self.p.look().find(FIND["look on the phone"])
        if look:
            self.p.picture(f"{label}-add-ways")
            self.p.tap_at(look.cx, look.cy)
        n = self.p.scroll_to(FIND["import all"], 4, (0, 1612)) if self.p.wait(FIND["import all"], 40) else None
        self.p.picture(f"{label}-add-books")
        want = int((re.findall(r"\d+", n.label.replace(",", "")) or [0])[0])
        began = device_ms()
        self.p.tap_at(n.cx, n.cy)
        last, still, end = -1, 0, time.time() + 1100
        while time.time() < end:
            time.sleep(4)
            done = int(app.ask("select count(*) from import_ledger") or 0)
            still = still + 1 if done == last else 0
            last = done
            if (want and done >= want and still >= 1) or still >= 15:
                break
        ended = int(app.ask("select max(updatedAt) from import_ledger") or 0)
        seconds = max(0.001, (ended - began) / 1000)
        self.p.pause(2)
        self.p.picture(f"{label}-after-import")
        done = self.p.look().find(["text=Done"])
        if done:
            self.p.tap_at(done.cx, done.cy)
        books = int(app.ask("select count(*) from novels where inLibrary=1") or 0)
        chapters = int(app.ask("select count(*) from chapters") or 0)
        failed = int(app.ask("select count(*) from import_ledger where status='FAILED'") or 0)
        self.speeds.setdefault(label, {}).update({
            "import, seconds in all": round(seconds, 1), "import, ms a book": round(seconds * 1000 / max(1, last)),
            "import, ms a chapter": round(seconds * 1000 / max(1, chapters), 1)})
        text = f"{books} books, {chapters} chapters, {failed} unreadable files, {seconds:.0f}s"
        if books != self.info["good_books"] or chapters != self.info["chapters"]:
            raise Failed(f"{text}, expected {self.info['good_books']} books and {self.info['chapters']} chapters")
        self.keep["library " + label] = True
        return text

    def old_import(self):
        self.app.install(self.a.old)
        v = re.search(r"versionName=(\S+)", sh(f"dumpsys package {self.app.pkg}"))
        self.say(f"  old version  {v and v.group(1)}")
        return self.import_all(self.app, "old")

    def old_read(self):
        self.read(self.info["read"])
        self.p.picture("old-reader")
        self.read_on(3)
        self.next_chapter()
        self.next_chapter()
        self.read_on(2)
        self.menu()
        self.p.tap(FIND["bookmark"])
        self.p.picture("old-reader-menu")
        self.no_menu()
        at = self.read_on(3)
        self.home()
        return f"chapter {at[0]}, paragraph {at[1]}"

    def old_highlight(self):
        self.read(self.info["marked"])
        self.p.swipe(1250, 700)
        self.menu()
        self.p.tap(FIND["pick a paragraph"])
        n = self.p.wait(["text~^At bell"], 8, (400, 1300))
        self.p.tap_at(n.cx, n.cy)
        field = self.p.wait(FIND["note field"])
        self.p.tap_at(field.cx, field.cy)
        self.p.type("ask who rang it")
        if not self.p.has(["text=Highlight"], (0, 1500)):
            self.p.back()
        self.p.tap(["text=Highlight"])
        self.home()

    def old_shelf(self):
        self.close_search()
        for _ in range(8):
            n = self.p.look().find(FIND["new shelf"], (100, 500))
            if n:
                break
            sh("input swipe 620 220 120 220 250")
            self.p.pause(0.5)
        self.p.tap(FIND["new shelf"], 5, (100, 500))
        field = self.p.wait(FIND["note field"], 8, (300, 1300))
        self.p.tap_at(field.cx, field.cy)
        self.p.type(OWN_SHELF)
        self.p.tap(FIND["create"])
        below = self.search("Small Lights")
        n = self.p.wait([f"text={self.info['read']}"], 10, (below, 1500))
        self.p.hold(n)
        self.p.tap(FIND["move to shelf"])
        self.p.tap([f"text~^{OWN_SHELF}"], 8, (300, 1500))
        self.p.pause(1)
        self.close_search()
        where = self.app.ask("select c.name from novels n join categories c on c.id=n.categoryId "
                             "where n.title='" + self.info["read"] + "'")
        if where != OWN_SHELF:
            raise Missing(f"the book went to {where!r}")

    def old_look(self):
        self.tab("more")
        n = self.p.scroll_to(FIND["light theme"])
        self.p.tap_at(n.cx, n.cy)
        self.p.picture("old-settings")
        self.read(self.info["read"])
        self.menu()
        self.p.tap(FIND["text settings"])
        n = self.p.wait(FIND["text size"])
        bar = min((s for s in self.p.last.nodes if s.cls == "SeekBar" and s.cy > n.y1), key=lambda s: s.cy, default=None)
        y = bar.cy if bar else n.y2 + 45
        self.p.tap_at(400, y)
        self.p.picture("old-text-settings")
        self.p.back()
        self.home()

    def seed(self):
        """The rest of a used library, written straight into the stopped app's database."""
        self.app.stop()
        db = self.app.pull(self.out / "work" / "seed")
        c = sqlite3.connect(db)
        now = device_ms()
        day = 86_400_000

        def add(table, **cols):
            q = f"INSERT INTO {table} ({','.join(cols)}) VALUES ({','.join('?' * len(cols))})"
            return c.execute(q, list(cols.values())).lastrowid

        def novel(id, source, ext, title, **more):
            base = dict(id=id, sourceId=source, externalId=ext, title=title, author="Oriel Quist",
                        synopsis="A made-up book for the phone test.", tagsCsv="Fantasy,Drama", status="Completed",
                        categoryId=1, inLibrary=1, totalChapters=0, downloadedChapters=0, lastReadChapterIndex=0,
                        lastReadParagraphIndex=0, lastReadAt=0, addedAt=now - 40 * day, updatedAt=now - 9 * day,
                        sourceUrl="", userNotes="", autoFixApplied=1, rating=0.0, language="en")
            add("novels", **{**base, **more})

        def chapters(id, total, with_text, url):
            for i in range(total):
                text = "\n\n".join(f"At bell {i + 1} step {p} the watch changed. Wren kept the lamp lit and wrote the "
                                   f"hour down, as every keeper had done before." for p in range(1, 41))
                has = i < with_text
                html = "".join(f"<p>{x}</p>" for x in text.split("\n\n"))
                add("chapters", id=f"{id}_ch_{i}_{1000 + i}", novelId=id, chapterIndex=i, title=f"Chapter {i + 1}: The Watch",
                    sourceUrl=f"{url}/{i + 1}", audioDurationSec=0, rawContent=html if has else "",
                    cleanedContent=text if has else "", isDownloaded=int(has), isRead=int(i < 2), wordCount=900 if has else 0,
                    autoFixCount=0, updatedAt=now - 9 * day)

        ids = {t: i for i, t in c.execute("SELECT id, title FROM novels WHERE sourceId='local'")}
        fixed = {self.info[k] for k in ("mega", "read", "marked", "suffixed", "suffixed_opened", "long_name")}
        others = sorted((t, i) for t, i in ids.items() if t not in fixed)
        shelf = c.execute("SELECT id FROM categories WHERE name=?", (OWN_SHELF,)).fetchone()
        shelf = shelf[0] if shelf else add("categories", name=OWN_SHELF, sortOrder=6, isSystem=0)
        second = add("categories", name="Read again, slowly", sortOrder=7, isSystem=0)
        for n, (title, id) in enumerate(others[:60]):
            total = c.execute("SELECT COUNT(*) FROM chapters WHERE novelId=?", (id,)).fetchone()[0]
            at = total - 1 if n % 6 == 5 else (n * 7) % total
            if n < 36:
                c.execute("UPDATE novels SET lastReadChapterIndex=?, lastReadParagraphIndex=?, lastReadAt=?, categoryId=? WHERE id=?",
                          (at, n % 5, now - (n + 1) * day // 2, [1, 1, 4, 5, shelf, 3][n % 6], id))
                c.execute("UPDATE chapters SET isRead=1 WHERE novelId=? AND chapterIndex<=?", (id, at))
            else:
                c.execute("UPDATE novels SET categoryId=? WHERE id=?", ([2, shelf, second][n % 3], id))
            if n % 4 == 0:
                c.execute("UPDATE novels SET userNotes=? WHERE id=?", (f"Stopped at the \u201cgood part\u201d, page {n}\nsecond line", id))
        c.execute("UPDATE novels SET lastReadChapterIndex=4, lastReadParagraphIndex=3, lastReadAt=? WHERE title=?",
                  (now - 3 * day, self.info["suffixed_opened"]))
        for n, (title, id) in enumerate(others[:15]):
            for k in range(1 + n % 3):
                add("bookmarks", novelId=id, chapterIndex=k, paragraphIndex=k + 1, label=f"Chapter {k + 1}",
                    excerpt="Bring the lantern, said Wren.", createdAt=now - n * day)
                add("highlights", novelId=id, chapterIndex=k, paragraphIndex=k + 2, quoteText="leave the ladder by the door",
                    noteText="who left it there? \u2192 ch. 9" if k else "", colorHex="#E8B86D", createdAt=now - n * day)
        for n in range(40):
            date = time.strftime("%Y-%m-%d", time.gmtime((now - n * day) / 1000))
            add("reading_sessions", novelId=others[n][1], dateIso=date, durationSeconds=300 + 11 * n, wordsRead=1100 + 40 * n,
                chaptersCompleted=n % 4, timestamp=now - n * day)
        add("replace_rules", novelId=None, pattern="watchman", replacement="keeper", isRegex=0, ignoreCase=1, enabled=1, label="Same job")
        add("replace_rules", novelId=others[0][1], pattern="\\bAske\\b", replacement="Ashe", isRegex=1, ignoreCase=0, enabled=1, label="Name")
        add("custom_feeds", name="Made-up feed", url="https://feeds.example.invalid/one.xml", feedType="RSS", username="", password="",
            lastSyncedAt=0, enabled=0)

        for source, id, name in RETIRED:
            half = source in ("spacebattles", "wattpad")
            url = f"https://{source}.example.invalid/{id}"
            novel(id, source, id.split("_")[1], RETIRED_TITLES[source], totalChapters=6, downloadedChapters=4 if half else 6,
                  lastReadChapterIndex=1, lastReadParagraphIndex=5, lastReadAt=now - 5 * day, sourceUrl=url, categoryId=1 if half else shelf)
            chapters(id, 6, 4 if half else 6, url)
            add("bookmarks", novelId=id, chapterIndex=1, paragraphIndex=2, label="Chapter 2", excerpt="the lamp lit", createdAt=now)

        novel("tracked_qn_77", "tracked", "qn_77", TRACKED_BOOK, status="Tracked", tagsCsv="Tracked", categoryId=4,
              synopsis="Tap Link Local EPUB to add the book.", lastReadChapterIndex=11, lastReadAt=now - 12 * day, totalChapters=80)
        spec = {"id": "ext_my_sample_site", "name": "My Sample Site", "baseUrl": "https://novels.example.invalid",
                "browseUrl": "https://novels.example.invalid/list?page={page}", "searchUrl": "https://novels.example.invalid/find?q={query}",
                "listItemSelector": "div.book", "chapterItemSelector": "ul.chapters li a", "contentSelector": "div.text"}
        add("installed_extensions", id="ext_my_sample_site", name="My Sample Site", version=1, lang="en", baseUrl=spec["baseUrl"],
            repoUrl="", specJson=json.dumps(spec), enabled=1, installedAt=now - 20 * day, updatedAt=now - 20 * day)
        novel("ext_my_sample_site_55", "ext_my_sample_site", "55", EXT_BOOK, totalChapters=8, downloadedChapters=8,
              sourceUrl="https://novels.example.invalid/book/55", lastReadChapterIndex=2, lastReadParagraphIndex=4, lastReadAt=now - 6 * day)
        chapters("ext_my_sample_site_55", 8, 8, "https://novels.example.invalid/book/55")
        novel("local_left_behind", "local", "sha256_left", "Taken Off the Shelf", inLibrary=0, totalChapters=3, downloadedChapters=3,
              lastReadChapterIndex=1, lastReadAt=now - 30 * day)
        chapters("local_left_behind", 3, 3, "")
        c.commit()
        c.execute("PRAGMA wal_checkpoint(TRUNCATE)")
        c.close()
        self.app.push(db)
        self.app.start()
        self.p.wait(TAB["library"], 40, BAR)
        self.p.pause(3)
        self.p.picture("old-library")

    def old_places(self):
        """What 1.4.0 itself shows for the books the new version has to open at the same place."""
        places = {}
        for title in (self.info["read"], RETIRED_TITLES["wattpad"], EXT_BOOK):
            places[title] = self.read(title)[0]
            self.p.pause(1)
            self.home()
        self.keep["places"] = places
        return ", ".join(f"{t} at {c}.{p}" for t, (c, p) in places.items())

    def old_snapshot(self):
        self.p.pause(2)
        self.app.stop()
        self.old = snapshot(self.app, self.out / "work" / "old")
        self.old_counts = counts(self.old)
        return f"database version {self.old['version']}, {self.old['bytes'] / 1e6:.0f} MB"

    # ------------------------------------------------------------ the update

    def update(self):
        self.app.install(self.a.new)
        v = re.search(r"versionName=(\S+)", sh(f"dumpsys package {self.app.pkg}"))
        self.app.allow_files()
        ms = self.app.start()
        self.speeds.setdefault("new", {})["first start after the update, ms"] = ms
        self.cur = self.app
        self.p.wait(TAB["library"], 90, BAR)
        self.p.pause(4)
        self.p.picture("new-first-start")
        self.p.pause(20)  # one-off tidying runs now
        if not self.app.pid():
            raise Failed("the app is no longer running 25 seconds after its first start")
        self.p.picture("new-first-start-later")
        return f"now version {v and v.group(1)}, first start {ms} ms"

    def compare_all(self):
        self.app.stop()
        self.new = snapshot(self.app, self.out / "work" / "new")
        now = counts(self.new)
        self.say(f"  {'saved data':<24}{'1.4.0':>10}{'new':>10}")
        for k, v in self.old_counts.items():
            self.say(f"  {k:<24}{v:>10}{now[k]:>10}{'' if v == now[k] else '   <-- differs'}")
        lost, expected, other = compare(self.old, self.new)
        with open(self.out / "changes.txt", "a") as f:
            for title, lines in (("LOST OR CHANGED, MUST NOT HAPPEN", lost), ("expected tidying", expected), ("other changes", other)):
                f.write(f"== {title}: {len(lines)}\n" + "\n".join(lines[:600]) + "\n\n")
        for line in lost[:12]:
            self.say(f"    lost: {line}")
        if lost:
            raise Failed(f"{len(lost)} saved things were lost or changed, see changes.txt")
        if self.new["version"] <= self.old["version"]:
            raise Failed(f"the database is still version {self.new['version']}")
        return (f"nothing lost in {sum(map(len, self.old['tables'].values()))} rows, database {self.old['version']} to "
                f"{self.new['version']}, {len(expected)} expected tidy-ups, {len(other)} other changes (changes.txt)")

    def open_after(self, title, need_place=True):
        def go():
            now = self.read(title)[0]
            self.p.picture("new-reader-" + re.sub(r"[^a-z]+", "-", title.lower())[:30], dump=False)
            was = (self.keep.get("places") or {}).get(title)
            self.p.pause(1)
            self.home()
            if was:
                return self.same_place(was, now, "after the update")
            return f"opens at chapter {now[0]}, paragraph {now[1]}"
        return go

    def retired(self):
        done = []
        for source, _, _ in RETIRED:
            at = self.read(RETIRED_TITLES[source])[0]
            if at[0] != 2:
                raise Failed(f"the book saved from {source} opens at chapter {at[0]}, not at 2")
            done.append(source)
            self.home()
        return ", ".join(done) + " all open at the saved chapter"

    def file_missing(self):
        self.open_book(TRACKED_BOOK)
        self.p.picture("new-book-needs-file")
        self.home()

    # ------------------------------------------------------------ pages

    def pages_down(self, name, most=3):
        self.p.picture(name)
        before = self.p.last.words() if self.p.last else None
        for i in range(2, most + 1):
            self.p.swipe(1250, 450, 500)
            now = self.p.look().words()
            if now == before:
                return
            self.p.picture(f"{name}-{i}")
            before = now

    def tour(self, prefix, deep=True):
        self.close_search()
        for i, name in enumerate(("library", "discover", "recent", "more"), 1):
            self.tab(name)
            self.p.pause(1.2)
            self.pages_down(f"{prefix}-{i}-{name}", 3 if deep else 1)
        return "library, discover, recent, more"

    def rows(self):
        """Every row on More, top to bottom."""
        self.tab("more")
        for _ in range(4):
            self.p.swipe(500, 1300, 200)
        found, before = [], None
        for _ in range(8):
            s = self.p.look()
            for n in s.nodes:
                if n.click and n.labels() and 120 < n.cy < BAR[0] and n.x2 - n.x1 > 400 and n.labels()[0] not in found:
                    found.append(n.labels()[0])
            if s.words() == before:
                break
            before = s.words()
            self.p.swipe(1250, 700, 500)
        if len(found) < 5:
            raise Missing(f"More shows only {found}")
        return found

    def more_pages(self):
        names, missed, empty = self.rows(), [], []
        for name in names:
            try:
                self.tab("more")
                for _ in range(3):
                    self.p.swipe(500, 1300, 150)
                n = self.p.scroll_to([f"text={name}"], 10, (120, BAR[0]))
                self.p.tap_at(n.cx, n.cy)
                self.p.pause(1.5)
                slug = "new-more-" + re.sub(r"[^a-z0-9]+", "-", name.lower())
                self.pages_down(slug)
                if self.p.last.find(FIND["not built"]):
                    empty.append(name)
                for k, inner in enumerate(INNER.get(name, [])):
                    m = self.p.last.find([inner], (150, 1500))
                    if m and m.enabled:
                        self.p.tap_at(m.cx, m.cy)
                        self.p.pause(1.2)
                        self.p.picture(f"{slug}-inner{k + 1}")
                        self.p.back()
            except Missing as e:
                missed.append(f"{name} ({e})")
        if empty:
            self.note("still empty pages: " + ", ".join(empty))
        if missed:
            raise Missing("; ".join(missed))
        return ", ".join(names)

    def sources(self):
        self.tab("more")
        n = self.p.scroll_to(["text=Sources"])
        self.p.tap_at(n.cx, n.cy)
        self.p.wait(["text=Pinned sources only"])

    def pins(self):
        """Pins a source and asks for results from pinned ones only, then takes both back."""
        self.sources()
        self.p.tap(["desc=Pin Royal Road"])
        self.p.wait(["desc=Unpin Royal Road"])
        self.p.tap(["text=Pinned sources only"])
        self.p.pause(1)
        self.p.picture("new-pins")
        self.home()
        self.tab("discover")
        self.p.pause(3)
        self.p.picture("new-pins-discover")
        self.home()
        self.sources()
        self.p.tap(["text=Pinned sources only"])
        self.p.tap(["desc=Unpin Royal Road"])
        self.p.wait(["desc=Pin Royal Road"])
        self.home()
        return "pinned, only that one asked, and back"

    def many(self):
        """Tests five made-up plugins at once and adds the ones that work. LNReader's own list is only opened. Needs the net."""
        self.sources()
        n = self.p.scroll_to(["text=Add another list"])
        self.p.tap_at(n.cx, n.cy)
        field = self.p.wait(["class=EditText"])
        self.p.tap_at(field.cx, field.cy)
        self.p.type(f"https://raw.githubusercontent.com/DeathKnell837/VellumNovel/{os.environ['GITHUB_SHA']}/ci/made-up/plugins.min.json")
        self.p.tap(["text=Show its plugins"])
        self.p.tap(["text=Add many at once"], 60)
        self.p.tap(["text=Test 5 plugins"], 20)
        self.p.pause(1)
        self.p.picture("new-many-testing")
        self.p.wait(["text=Add 2 plugins"], 120)
        self.p.picture("new-many-results")
        self.p.tap(["text=Add 2 plugins"])
        self.p.wait(["text~^Works "], 60, gone=True)
        self.p.wait(["text~^Doesn't work now .3.$"], 60)
        self.p.pause(1)
        self.p.picture("new-many-added")
        self.home()
        self.sources()
        n = self.p.scroll_to(["text=LNReader plugins"])
        self.p.tap_at(n.cx, n.cy)
        self.p.wait(["text~^Name or site"], 90)
        self.p.pause(1)
        self.p.picture("new-list-built-in")
        self.p.tap(["text=Add many at once"])
        n = self.p.wait(["text~^Test [0-9]+ plugins"], 20)
        self.p.pause(1)
        self.p.picture("new-list-built-in-many")
        self.home()
        return "2 of 5 made-up plugins worked and were added; LNReader's list: " + n.text

    def plugins(self):
        """Pastes the link of a repository, adds a plugin for AO3 and lets the app try it down to a chapter. Needs the net."""
        self.tab("more")
        n = self.p.scroll_to(["text=Sources"])
        self.p.tap_at(n.cx, n.cy)
        n = self.p.scroll_to(["text=Add another list"])
        self.p.tap_at(n.cx, n.cy)
        field = self.p.wait(["class=EditText"])
        self.p.tap_at(field.cx, field.cy)
        self.p.type("https://github.com/lnreader/lnreader-plugins")
        self.p.picture("new-repository-link")
        self.p.tap(["text=Show its plugins"])
        self.p.wait(["text~^Name or site"], 60)
        self.p.pause(2)
        self.p.picture("new-repository")
        field = self.p.wait(["class=EditText"])
        self.p.tap_at(field.cx, field.cy)
        self.p.type("archiveofourown")
        self.p.tap(["text=Add"], area=(500, 1500))
        self.p.wait(["text=What it can do"])
        self.p.pause(1)
        self.p.picture("new-plugin")
        n = self.p.wait(["text=Add"], 12, (self.p.last.find(["text=What it can do"]).y2, 1612))
        self.p.tap_at(n.cx, n.cy)
        self.p.pause(2)
        self.p.wait(["text~^(Adding it|Trying a novel)"], 150, gone=True)
        self.p.picture("new-plugin-added")
        if self.p.last.find(["text=Keep it"]):
            raise Missing("the plugin was added, but the site did not give a chapter: see new-plugin-added")
        if self.p.last.find(["text=What it can do"]):
            raise Failed("the plugin was not added, see new-plugin-added")
        self.home()
        self.tab("more")
        n = self.p.scroll_to(["text=Sources"])
        self.p.tap_at(n.cx, n.cy)
        self.p.scroll_to(["text=Archive Of Our Own"])
        self.p.picture("new-sources-plugins")
        self.home()
        return "added, and it read a chapter"

    def categories(self):
        """Makes an NSFW category, sees it fill itself, and puts one more book in by hand."""
        self.tab("more")
        self.p.scroll_to(["text=NSFW sorting"])
        self.p.tap(["text=NSFW sorting"])
        n = self.p.scroll_to(["text=NSFW categories"])
        self.p.tap_at(n.cx, n.cy)
        self.p.tap(["text=New category"])
        field = self.p.wait(["class=EditText"])
        self.p.tap_at(field.cx, field.cy)
        self.p.type("Lantern")
        self.p.picture("new-category-dialog")
        if not self.p.last.find(["text=lantern"]):
            raise Failed("a new category does not look for its own name")
        self.p.tap(["text=Make it"])
        self.p.wait(["text=Lantern"])
        self.p.pause(6)
        self.p.picture("new-categories")
        self.home()
        self.tab("library")
        for spec in (["desc~^clear the search"], ["text=Dismiss"], ["desc=Not now"]):  # left there by earlier steps
            n = self.p.look().find(spec)
            if n:
                self.p.tap_at(n.cx, n.cy)
                self.p.pause(1)
        self.p.tap(["text=NSFW"], area=(130, 320))
        self.p.wait(["text=Harem"], area=(200, 420))
        self.p.pause(1)
        self.p.picture("new-library-nsfw")
        first = self.p.wait(["text~chapter"], area=(740, 1330))  # below the Continue card
        self.p.hold(first)
        self.p.wait(["text=1 selected"])
        self.p.tap(["text=Category"], area=(1300, 1612))
        n = self.p.wait(["text=Harem"], area=(385, 1450))
        self.p.tap_at(n.cx, n.cy)
        self.p.pause(1)
        self.p.picture("new-category-picker")
        self.p.tap(["text=Done"])
        self.p.tap(["text=Harem"], area=(200, 420))
        self.p.pause(1.5)
        self.p.picture("new-library-nsfw-harem")
        first = self.p.wait(["text~chapter"], area=(740, 1330))  # below the Continue card
        self.p.tap_at(first.cx, first.cy)
        self.p.pause(1.5)
        self.p.scroll_to(["text~^Harem"])
        self.p.picture("new-book-nsfw")
        self.p.back()
        self.p.wait(["text=Harem"], area=(200, 420))
        self.p.tap(["text=NSFW"], area=(130, 320))  # off again
        self.p.pause(1)
        self.app.stop()
        end = snapshot(self.app, self.out / "work" / "kinds")
        t = end["tables"]
        names = {str(k["id"]): k["name"] for k in t["nsfw_kinds"].values()}
        inside = {}
        for m in t["nsfw_kind_marks"].values():
            if m["state"] in ("YES", "APP"):
                inside.setdefault(names[str(m["kindId"])], []).append(m["state"])
        self.app.start()
        self.p.wait(TAB["library"], 30, BAR)
        if "YES" not in inside.get("Harem", []):
            raise Failed(f"the book put in by hand is not there: {inside}")
        return ", ".join(f"{k} {len(v)}" for k, v in inside.items())

    def reader_pages(self):
        self.read(self.info["mega"], 60)
        self.p.picture("new-reader")
        self.menu()
        self.p.picture("new-reader-menu")
        for spec, name in ((["desc~^(chapters|toc|contents)"], "chapters"), (FIND["text settings"], "text"),
                           (["desc~^(read aloud|listen)"], "listen")):
            self.menu()
            n = self.p.look().find(spec)
            if not n:
                self.note(f"no button for {name} in the reader's menu")
                continue
            self.p.tap_at(n.cx, n.cy)
            self.p.pause(1.5)
            self.p.picture(f"new-reader-{name}")
            self.p.back()
            self.p.pause(0.5)
            if not self.p.has(["text~At bell"]):
                self.home()
                self.read(self.info["mega"], 60)
        self.home()
        self.open_book(self.info["long_name"])
        self.pages_down("new-book-long-name", 2)
        self.home()
        self.open_book(self.info["mega"])
        self.pages_down("new-book", 2)
        self.home()

    def small_buttons(self):
        """A rough look for tap targets under 44 dp and icons with no description, from the saved screens."""
        from phone_lib import Screen
        lines = []
        for f in sorted((self.out / "screens").glob("new-*.xml")):
            for n in Screen(f.read_text()).nodes:
                if not n.click or not n.pkg.startswith("com.deathknell") or n.y1 < 60 or n.y2 > BAR[0] + 80:
                    continue
                w, h = (n.x2 - n.x1) / 2, (n.y2 - n.y1) / 2
                if not n.labels():
                    lines.append(f"{f.stem}: a {w:.0f}x{h:.0f} dp button without words at {n.x1},{n.y1}")
                elif (w < 44 or h < 44) and w > 0 and h > 0:
                    lines.append(f"{f.stem}: {n.labels()[0][:40]!r} is {w:.0f}x{h:.0f} dp")
        lines = sorted(set(lines))
        (self.out / "small-buttons.txt").write_text("\n".join(lines) + "\n")
        return f"{len(lines)} to look at in small-buttons.txt (a hint, not a failure)"

    # ------------------------------------------------------------ rough handling

    def turn(self):
        self.read(self.info["read"])
        was = self.read_on(2)
        sh("settings put system user_rotation 1")
        self.p.pause(3)
        turned = self.marks()[0]
        self.p.picture("new-reader-sideways", dump=False)
        sh("settings put system user_rotation 0")
        self.p.pause(3)
        now = self.marks()[0]
        self.same_place(was, turned, "on its side")
        return self.same_place(was, now, "turned and turned back")

    def turn_after_next(self):
        self.read(self.info["read"])
        self.next_chapter()
        was = self.read_on(2)
        sh("settings put system user_rotation 1")
        self.p.pause(3)
        sh("settings put system user_rotation 0")
        self.p.pause(3)
        return self.same_place(was, self.marks()[0], "turned after going to the next chapter")

    def killed(self, after_next):
        def go():
            self.read(self.info["read"])
            if after_next:
                self.next_chapter()
            was = self.read_on(2)
            sh("input keyevent 3")
            self.p.pause(3)
            sh(f"am kill {self.app.pkg}")
            self.p.pause(1.5)
            if self.app.pid():
                raise Missing("Android did not end the app in the background")
            self.app.start()
            self.p.pause(2)
            s = self.p.look()
            if s.find(TAB["library"], BAR):  # it may also start at the library, then the book has to open there
                self.read(self.info["read"])
            return self.same_place(was, self.marks()[0], "Android ended the app in the background")
        return go

    def forced(self):
        self.read(self.info["read"])
        self.next_chapter()
        was = self.read_on(3)
        self.app.stop()
        self.app.start()
        self.p.wait(TAB["library"], 30, BAR)
        return self.same_place(was, self.read(self.info["read"])[0], "after a forced stop")

    def offline(self):
        self.home()
        sh("cmd connectivity airplane-mode enable")
        try:
            self.app.stop()
            self.app.start()
            self.p.wait(TAB["library"], 30, BAR)
            at = self.read(self.info["read"])[0]
            self.home()
            other = self.read(RETIRED_TITLES["ao3"])[0]
            self.home()
            self.read(EXT_BOOK)
            self.tab("discover")
            self.p.pause(4)
            self.p.picture("new-offline-discover")
            self.tab("recent")
            self.p.picture("new-offline-recent")
        finally:
            sh("cmd connectivity airplane-mode disable")
        return f"books open without a connection (chapter {at[0]} and chapter {other[0]})"

    def big_text(self):
        sh("settings put system font_scale 1.3")
        try:
            self.p.pause(2)
            self.app.stop()
            self.app.start()
            self.p.wait(TAB["library"], 30, BAR)
            self.tour("new-big-text", deep=False)
            self.open_book(self.info["long_name"])
            self.p.picture("new-big-text-book")
            self.p.tap(FIND["read"])
            self.marks()
            self.menu()
            self.p.picture("new-big-text-reader-menu")
        finally:
            sh("settings put system font_scale 1.0")
            self.p.pause(2)
        self.home()

    def after_use(self):
        """After all of that, every book that was not opened is as it was."""
        self.home()
        self.p.pause(2)
        self.app.stop()
        end = snapshot(self.app, self.out / "work" / "end")
        opened = {k for k, n in end["tables"]["novels"].items()
                  if n["lastReadAt"] != self.new["tables"]["novels"].get(k, {}).get("lastReadAt")}
        for snap in (self.new, end):
            snap["tables"]["novels"] = {k: v for k, v in snap["tables"]["novels"].items() if k not in opened}
            snap["tables"]["chapters"] = {k: v for k, v in snap["tables"]["chapters"].items() if v["novelId"] not in opened}
        lost, _, other = compare(self.new, end)
        with open(self.out / "changes.txt", "a") as f:
            f.write(f"== after using the new version, lost: {len(lost)}\n" + "\n".join(lost[:200]) + f"\n\n== other: {len(other)}\n"
                    + "\n".join(other[:200]) + "\n")
        if lost:
            raise Failed(f"{len(lost)} saved things changed in books nobody opened: {lost[0]}")
        return f"{len(opened)} opened books left out, the rest is unchanged"

    # ------------------------------------------------------------ speed

    def frames(self, app, swipes=8):
        sh(f"dumpsys gfxinfo {app.pkg} reset")
        moves = "input swipe 360 1250 360 420 140; sleep 0.45; "
        ups = "input swipe 360 420 360 1250 140; sleep 0.45; "
        sh(moves * swipes + ups * (swipes // 2), timeout=90)
        out = sh(f"dumpsys gfxinfo {app.pkg}")

        def num(rx):
            m = re.search(rx, out)
            return float(m.group(1)) if m else None
        return {"frames": num(r"Total frames rendered: (\d+)"), "janky %": num(r"Janky frames: \d+ \(([\d.]+)%\)"),
                **{f"{p}th": num(rf"\b{p}th percentile: (\d+)ms") for p in (50, 90, 95, 99)}}

    def speed(self, app, label):
        def go():
            r = self.speeds.setdefault(label, {})
            sh(f"cmd package compile -m speed -f {app.pkg}", timeout=240)
            for s in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
                sh(f"settings put global {s} 1")
            try:
                self.cur = app
                times = []
                for _ in range(5):
                    app.stop()
                    sh("sync; echo 3 > /proc/sys/vm/drop_caches")
                    time.sleep(2)
                    times.append(app.start() or 0)
                    self.p.pause(2.5)
                r["cold start, ms (middle of 5)"] = statistics.median(times)
                r["cold start, ms (all)"] = " ".join(map(str, times))
                self.close_search()
                self.p.pause(1)
                self.frames(app, 4)  # one round first, so covers are loaded
                self.put_frames(r, "library list", self.frames(app))
                r["memory in the library, MB"] = self.memory(app)
                self.open_book(self.info["mega"])
                self.p.pause(2)
                self.put_frames(r, "1500 chapter list", self.frames(app))
                r["memory on the 1500 chapter page, MB"] = self.memory(app)
                self.home()
                self.open_book(self.info["mega"])
                self.p.tap(FIND["read"])
                self.marks(90)
                self.p.pause(3)
                r["memory reading the 1500 chapter book, MB"] = self.memory(app)
                self.put_frames(r, "reader", self.frames(app, 6))
                self.home()
                size = sh(f"du -k {app.home}/databases/vellum_novel.db | cut -f1").strip()
                r["database, MB"] = round(int(size or 0) / 1024, 1)
            finally:
                for s in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
                    sh(f"settings put global {s} 0")
            return f"cold start {r['cold start, ms (middle of 5)']:.0f} ms, the rest in speed.txt"
        return go

    @staticmethod
    def put_frames(r, where, f):
        for k, v in f.items():
            r[f"{where}, {k}{' percentile, ms' if k.endswith('th') else ''}"] = v

    @staticmethod
    def memory(app):
        m = re.search(r"TOTAL PSS:\s+(\d+)", sh(f"dumpsys meminfo {app.pkg}"))
        return round(int(m.group(1)) / 1024) if m else None

    def write_speed(self):
        names = [n for n in ("old", "new", "test") if n in self.speeds]
        titles = {"old": "1.4.0", "new": "new", "test": "test app"}
        keys = list(dict.fromkeys(k for n in names for k in self.speeds[n]))
        lines = ["Measured on an emulator on a server with software graphics. Compare the columns with each other;",
                 "these are not the numbers of a real phone. Lower is better, apart from the number of frames.", "",
                 f"{'':<48}" + "".join(f"{titles[n]:>26}" for n in names)]
        for k in keys:
            lines.append(f"{k:<48}" + "".join(f"{str(self.speeds[n].get(k, '')):>26}" for n in names))
        (self.out / "speed.txt").write_text("\n".join(lines) + "\n")
        (self.out / "speed.json").write_text(json.dumps(self.speeds, indent=1))
        self.say("")
        for line in lines:
            self.say("  " + line)

    # ------------------------------------------------------------ the test app

    def files_now(self):
        return sh("cd /sdcard/Download/Epub && sha1sum * | sha1sum; ls /sdcard/Download/Epub | wc -l", timeout=90).split()

    def test_app(self):
        self.test.install(self.a.test)
        text = self.import_all(self.test, "test")
        self.home(self.test)
        self.tour("test", deep=False)
        return text

    def files_kept(self):
        now = self.files_now()
        if now != self.files:
            raise Failed(f"the book files on the phone changed: {self.files} then {now}")
        return f"all {now[-1]} book files are still on the phone"

    def backup(self):
        self.home(self.app)
        self.tab("more")
        n = self.p.scroll_to(["text=Backup", "text~^backup"], 10, (120, BAR[0]))
        self.p.tap_at(n.cx, n.cy)
        self.p.pause(1.5)
        if self.p.has(FIND["not built"]):
            self.note("backup and restore: skipped, the Backup page is not built yet")
            return "skipped"
        self.p.tap(FIND["backup save"])
        self.p.picture("backup-save")
        before = set(sh("ls /sdcard/Download").split("\n"))
        self.p.tap(FIND["picker save"], 20)
        new, end = set(), time.time() + 180
        while time.time() < end and not new:
            self.p.pause(3)
            new = {f for f in set(sh("ls /sdcard/Download").split("\n")) - before if f.strip()}
        if not new:
            raise Failed("no backup file turned up in Download")
        name, size = new.pop().strip(), -1
        while time.time() < end:  # until it stops growing
            now = int(sh(f"stat -c %s '/sdcard/Download/{name}'").strip() or 0)
            if now == size and now > 0:
                break
            size = now
            self.p.pause(4)
        self.p.picture("backup-saved")
        self.p.pause(2)
        self.app.stop()
        source = snapshot(self.app, self.out / "work" / "backup-from")

        sh(f"pm clear {self.test.pkg}")
        self.test.start()
        self.home(self.test)
        self.tab("more")
        n = self.p.scroll_to(["text=Backup", "text~^backup"], 10, (120, BAR[0]))
        self.p.tap_at(n.cx, n.cy)
        self.p.tap(FIND["backup restore"])
        self.p.pause(2)
        stem = re.escape(name.rsplit(".", 1)[0][:30])
        for _ in range(3):
            if self.p.has([f"text~^{stem}"]):
                break
            self.p.tap(["desc~show roots", "desc~navigate up"], 5)
            self.p.tap(["text~^downloads?$"], 5)
        self.p.tap([f"text~^{stem}"])
        self.p.pause(2)
        yes = self.p.look().find(FIND["yes"], (300, 1500))
        if yes and self.p.last.find(["text~cancel|not now"]):
            self.p.tap_at(yes.cx, yes.cy)
        last, end = -1, time.time() + 300
        while time.time() < end:
            self.p.pause(6)
            now = int(self.test.ask("select count(*) from chapters") or 0)
            if now == last and now > 0:
                break
            last = now
        self.p.picture("backup-restored")
        self.test.stop()
        back = snapshot(self.test, self.out / "work" / "backup-to")
        a, b = counts(source), counts(back)
        self.say(f"  {'backup':<24}{'saved':>10}{'restored':>10}")
        for k in a:
            self.say(f"  {k:<24}{a[k]:>10}{b[k]:>10}{'' if a[k] == b[k] else '   <-- differs'}")
        t1, t2 = source["tables"], back["tables"]
        bad = []
        for id, n in t1["novels"].items():
            if n["inLibrary"]:
                m = t2["novels"].get(id)
                if not m or any(m[c] != n[c] for c in ("title", "lastReadChapterIndex", "lastReadParagraphIndex", "userNotes", "categoryId")):
                    bad.append(n["title"])
        for k in ("bookmarks", "highlights", "shelves", "chapters with text", "word rules", "own sources"):
            if b[k] < a[k]:
                bad.append(f"{k}: {a[k]} then {b[k]}")
        if bad:
            raise Failed(f"{len(bad)} things did not come back, such as {bad[:4]}")
        return f"{name}, {size / 1e6:.1f} MB, everything came back in a second app"

    # ------------------------------------------------------------ all of it

    def go(self):
        i, s = self.info, self.step
        self.files = self.files_now()
        self.say(f"  {i['files']} files, {i['good_books']} good books, {i['chapters']} chapters, {i['bytes'] / 1e6:.0f} MB")
        self.say(f"  screen {sh('wm size').strip()}, {sh('wm density').strip()}, Android {sh('getprop ro.build.version.release').strip()}")

        self.say("\n== Version 1.4.0")
        s("import 1.4.0", self.old_import, 1300)
        s("1.4.0: read, bookmark, next chapter", self.old_read)
        s("1.4.0: highlight with a note", self.old_highlight)
        s("1.4.0: own shelf, move a book", self.old_shelf)
        s("1.4.0: theme and text size", self.old_look)
        s("1.4.0: fill in the rest of a used library", self.seed)
        if not os.environ.get("PHONE_SHORT"):
            s("1.4.0: speed", self.speed(self.app, "old"), 420)
        s("1.4.0: where three books open", self.old_places, 240)
        s("saved data of 1.4.0", self.old_snapshot, 300)

        self.say("\n== The update")
        s("update in place", self.update, 300, need="saved data of 1.4.0")
        s("nothing is lost", self.compare_all, 300, need="update in place")
        for title in (i["read"], EXT_BOOK, i["suffixed_opened"]):
            s(f"open {title}", self.open_after(title), 120)
        s("books from sites the old version read", self.retired, 300)
        s("a book that still needs its file", self.file_missing)
        s("NSFW categories", self.categories, 240)
        s("a list of plugins and one of them", self.plugins, 420)
        s("many plugins at once", self.many, 420)
        s("pinned sources", self.pins, 240)

        if os.environ.get("PHONE_SHORT"):  # only: does this update keep a library?
            self.write_speed()
            self.say(f"\nRESULT: {'everything passed' if not self.bad else str(self.bad) + ' steps failed or could not be checked'}, {(time.time() - self.t0) / 60:.0f} minutes")
            return

        self.say("\n== Pages")
        s("main tabs", lambda: self.tour("new"), 240)
        s("every page under More", self.more_pages, 900)
        s("reader menus and book pages", self.reader_pages, 400)
        s("small or unnamed buttons", self.small_buttons)

        self.say("\n== Rough handling")
        s("turn the phone while reading", self.turn)
        s("turn the phone after Next chapter", self.turn_after_next)
        s("ended in the background while reading", self.killed(False))
        s("ended in the background after Next chapter", self.killed(True))
        s("forced stop while reading", self.forced)
        s("no connection", self.offline, 300)
        s("text at 1.3 times the size", self.big_text, 300)
        s("speed of the new version", self.speed(self.app, "new"), 420)
        s("the rest of the library after all this", self.after_use, 300, need="nothing is lost")

        self.say("\n== The test app beside it")
        s("import with the test app", self.test_app, 1400)
        s("backup and restore", self.backup, 700)
        s("book files on the phone", self.files_kept)
        self.write_speed()
        self.say(f"\nRESULT: {'everything passed' if not self.bad else str(self.bad) + ' steps failed or could not be checked'}, "
                 f"{(time.time() - self.t0) / 60:.0f} minutes")


def main():
    ap = argparse.ArgumentParser()
    for name in ("old", "new", "test", "books", "books-info", "out"):
        ap.add_argument("--" + name, required=True)
    run = Run(ap.parse_args())
    run.go()
    sys.exit(1 if run.bad else 0)


main()
