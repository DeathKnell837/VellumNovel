#!/usr/bin/env python3
"""Makes a shelf of made-up novels as EPUB files for the phone test.

usage: phone_books.py <empty folder> [how many books, default 220]

Every sentence is put together from word lists, so nothing here is a real book. The
result is the same on every run. Each paragraph starts with "At bell C step P", which
tells the test exactly which chapter and paragraph is on the screen.
Prints one line of JSON: the books with a fixed role, and what an import should give.
"""
import io
import json
import random
import struct
import sys
import zipfile
import zlib
from pathlib import Path

# Books the test opens by name. Titles stay unlike each other so a search finds one book.
MEGA = "A Thousand Steps to the Copper Moon"
READ = "The Harbour of Small Lights"
MARKED = "Seven Letters for the Rainkeeper"
SUFFIXED = "The Clockmaker of Rainhill | SampleSite"
SUFFIXED_OPENED = "Lanterns over Quillmere | SampleSite"
LONG_NAME = ("The Extraordinarily Patient Cartographer Who Drew Every Road Except the One That Led Home "
             "and Other Accounts of the Northern Survey")
FIXED = [  # title, chapters, words in a chapter
    (MEGA, 1500, 1300),
    (READ, 40, 700),
    (MARKED, 30, 600),
    (SUFFIXED, 25, 300),
    (SUFFIXED_OPENED, 25, 300),
    (LONG_NAME, 60, 300),
    ("The Salt Road Ledger - Read Online", 45, 300),
    ("Orchard of Glass (Complete)", 900, 300),
]

ADJ = ("Quiet Hollow Amber Winter Broken Silver Distant Patient Crooked Hidden Paper Iron Velvet Northern "
       "Drowned Gentle Second Burning Forgotten Sleepless Marble Wandering Borrowed Painted").split()
NOUN = ("Lighthouse Orchard Ferryman Archive Staircase Garden Compass Railway Observatory Bakery Meadow Fortress "
        "Tailor Lagoon Workshop Sparrow Bridge Theatre Glacier Beacon Cellar Harvest Expedition Mapmaker").split()
PLACE = ("Quillmere|Tamsin Bay|Old Verrin|the Ninth Hill|Ashcombe|the Low Country|Port Ellory|Greywater|"
         "the Salt Coast|Winterhithe|the Upper Valley|Lindenfall").split("|")
FIRST = "Mara Tobin Elsa Corin Wren Hale Oriel Dessa Piers Juno Alder Nessa Bram Odile Fenn Isolde".split()
LAST = "Vale Thornby Aske Merrow Pell Winslow Garrick Lowe Harrow Quist Ember Stroud Fairley Dunmore".split()
VERB = ("carried followed counted mended opened remembered watched measured borrowed gathered answered painted "
        "questioned folded repaired crossed").split()
THING = ("lantern map kettle ladder letter coat window bell rope notebook wheel basket hammer curtain ledger "
         "barrel key blanket mirror anchor").split()
WHEN = ["before the tide turned", "while the others slept", "without a single word", "as the snow began",
        "long after supper", "when the bridge was empty", "with great care", "for the third time that week",
        "under a low grey sky", "until the candles went out"]
TAGS = ["Fantasy", "Adventure", "Mystery", "Slice of Life", "Science Fiction", "Horror", "Time Loop", "LitRPG",
        "Drama", "Comedy", "Academy", "Kingdom Building", "Post-apocalyptic", "Psychological"]
GROWN_UP_TAGS = ["Adult", "Mature", "R-18"]


def sentence(r):
    who = r.choice(FIRST)
    kind = r.random()
    if kind < 0.5:
        return f"{who} {r.choice(VERB)} the {r.choice(ADJ).lower()} {r.choice(THING)} {r.choice(WHEN)}."
    if kind < 0.8:
        return (f"Nobody in {r.choice(PLACE)} had {r.choice(VERB)} a {r.choice(THING)} like that, and {who} "
                f"said so {r.choice(WHEN)}.")
    return f"\u201cBring the {r.choice(THING)},\u201d said {who}, \u201cand leave the {r.choice(THING)} by the door.\u201d"


def chapter_xhtml(r, number, words, pool):
    title = f"Chapter {number}: The {r.choice(ADJ)} {r.choice(THING).title()}"
    parts, count, step = [], 0, 0
    while count < words:
        step += 1
        body = " ".join(r.choice(pool) for _ in range(r.randint(2, 5)))
        parts.append(f"<p>At bell {number} step {step} the watch changed. {body}</p>")
        count += len(body.split()) + 9
    html = (f'<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head>'
            f"<title>{title}</title></head><body><h2>{title}</h2>\n" + "\n".join(parts) + "</body></html>")
    return title, html


def png(r, width=300, height=450):
    a, b = [tuple(r.randint(20, 235) for _ in range(3)) for _ in range(2)]
    band = r.randint(90, 300)
    rows = bytearray()
    for y in range(height):
        t = y / height
        c = b if band < y < band + 60 else tuple(int(a[i] * (1 - t) + b[i] * t) for i in range(3))
        rows += b"\0" + bytes(c) * width

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(bytes(rows), 6)) + chunk(b"IEND", b""))


def cover(r):
    data = png(r)
    if r.random() < 0.5:
        try:
            from PIL import Image
            out = io.BytesIO()
            Image.open(io.BytesIO(data)).save(out, "JPEG", quality=85)
            return "cover.jpg", "image/jpeg", out.getvalue()
        except ImportError:
            pass
    return "cover.png", "image/png", data


def esc(s):
    return s.replace("&", "&amp;").replace("<", "&lt;")


def write_epub(path, r, title, author, chapters, words, tags, with_cover, toc):
    pool = [sentence(r) for _ in range(400)]
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED, compresslevel=5) as z:
        z.writestr(zipfile.ZipInfo("mimetype"), "application/epub+zip")
        z.writestr("META-INF/container.xml",
                   '<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">'
                   '<rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>'
                   "</rootfiles></container>")
        manifest, spine, points = [], [], []
        for n in range(1, chapters + 1):
            name = f"c{n:04}.xhtml"
            ch_title, html = chapter_xhtml(r, n, words, pool)
            z.writestr("OEBPS/" + name, html)
            manifest.append(f'<item id="c{n}" href="{name}" media-type="application/xhtml+xml"/>')
            spine.append(f'<itemref idref="c{n}"/>')
            points.append(f'<navPoint id="n{n}" playOrder="{n}"><navLabel><text>{ch_title}</text></navLabel>'
                          f'<content src="{name}"/></navPoint>')
        meta = ""
        if with_cover:
            name, kind, data = cover(r)
            z.writestr("OEBPS/" + name, data)
            manifest.append(f'<item id="cover-img" href="{name}" media-type="{kind}"/>')
            meta = '<meta name="cover" content="cover-img"/>'
        ncx = ""
        if toc:
            z.writestr("OEBPS/toc.ncx", '<?xml version="1.0"?><ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" '
                       'version="2005-1"><navMap>' + "".join(points) + "</navMap></ncx>")
            manifest.append('<item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>')
            ncx = ' toc="ncx"'
        subjects = "".join(f"<dc:subject>{t}</dc:subject>" for t in tags)
        about = " ".join(r.choice(pool) for _ in range(3))
        z.writestr("OEBPS/content.opf",
                   '<?xml version="1.0"?><package version="2.0" xmlns="http://www.idpf.org/2007/opf" unique-identifier="id">'
                   '<metadata xmlns:dc="http://purl.org/dc/elements/1.1/">'
                   f'<dc:identifier id="id">made-up-{path.stem}</dc:identifier><dc:title>{esc(title)}</dc:title>'
                   f"<dc:creator>{author}</dc:creator><dc:language>en</dc:language>"
                   f"<dc:description>{about}</dc:description>{subjects}{meta}</metadata>"
                   f'<manifest>{"".join(manifest)}</manifest><spine{ncx}>{"".join(spine)}</spine></package>')


def main():
    out = Path(sys.argv[1])
    total = int(sys.argv[2]) if len(sys.argv) > 2 else 220
    out.mkdir(parents=True, exist_ok=True)
    r = random.Random(20)

    broken = {
        "Broken - cut off half way.epub": None,
        "Broken - no chapters inside.epub": None,
        "Broken - a web page in disguise.epub": b"<html><body>Sorry, this page has moved.</body></html>" * 40,
        "Broken - random bytes.epub": bytes(r.randrange(256) for _ in range(6000)),
        "Broken - empty file.epub": b"",
    }
    copies = 2
    healed = 1
    plan = [(t, c, w) for t, c, w in FIXED]
    seen = {t for t, _, _ in plan}
    good = total - len(broken) - copies - healed
    while len(plan) < good:
        style = r.randrange(4)
        a, n, p = r.choice(ADJ), r.choice(NOUN), r.choice(PLACE)
        title = [f"The {a} {n}", f"The {n} of {p}", f"{a} {n}, Volume {r.randint(1, 9)}", f"Notes from the {a} {n}"][style]
        if title in seen:
            continue
        seen.add(title)
        size = r.random()
        chapters = r.randint(400, 800) if size < 0.03 else r.randint(100, 260) if size < 0.18 else r.randint(20, 60)
        if len(seen) % 9 == 0:
            title += " | SampleSite"
        plan.append((title, chapters, r.randint(150, 420)))

    chapters_total = 0
    for i, (title, chapters, words) in enumerate(plan):
        tags = r.sample(TAGS, r.randint(1, 4)) if i % 2 else []
        if i % 12 == 7:
            tags = tags + [r.choice(GROWN_UP_TAGS)]
        name = "".join(ch if ch.isalnum() or ch in " -,'()" else "_" for ch in title)[:90].strip()
        write_epub(out / f"{name}.epub", r, title, f"{r.choice(FIRST)} {r.choice(LAST)}", chapters, words, tags,
                   with_cover=i % 8 != 5, toc=i % 5 != 4)
        chapters_total += chapters

    # One that only opens after a repair: chapters are there, the book's own list is not.
    first = out / (READ + ".epub")
    with zipfile.ZipFile(first) as src, zipfile.ZipFile(out / "Repairable - list missing.epub", "w") as dst:
        for n in range(1, 13):
            dst.writestr(f"text/part{n}.xhtml", src.read(f"OEBPS/c{n:04}.xhtml"))
    data = (out / (MARKED + ".epub")).read_bytes()
    broken["Broken - cut off half way.epub"] = data[: len(data) // 2]
    empty = io.BytesIO()
    with zipfile.ZipFile(empty, "w") as z:
        z.writestr("mimetype", "application/epub+zip")
        z.writestr("readme.css", "p { margin: 0 }" * 200)
    broken["Broken - no chapters inside.epub"] = empty.getvalue()
    for name, content in broken.items():
        (out / name).write_bytes(content)
    for n in range(copies):
        src = out / ((READ, MARKED)[n] + ".epub")
        (out / f"Copy {n + 1} of a book.epub").write_bytes(src.read_bytes())

    print(json.dumps({
        "mega": MEGA, "read": READ, "marked": MARKED, "suffixed": SUFFIXED, "suffixed_opened": SUFFIXED_OPENED,
        "long_name": LONG_NAME, "files": len(list(out.iterdir())), "good_books": len(plan) + healed,
        "chapters": chapters_total + 12, "broken": len(broken), "copies": copies,
        "bytes": sum(f.stat().st_size for f in out.iterdir()),
    }))


main()
