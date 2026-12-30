# VellumNovel

A novel reader for Android phones. It reads the books you already have, finds free novels on three websites, and keeps everything in one library. No ads, no account.

It is one person's own app, made for one phone and shared as open code.

[![Android CI](https://github.com/DeathKnell837/VellumNovel/actions/workflows/android-ci.yml/badge.svg)](https://github.com/DeathKnell837/VellumNovel/actions/workflows/android-ci.yml)

**Download:** the newest signed APK is on the [releases page](https://github.com/DeathKnell837/VellumNovel/releases/latest). It needs Android 8.0 or newer. Every release since 1.1.0 has the same signature, so a new one installs over the old one and keeps your library.

## What it does

**Library**
- Adds EPUB, FB2 and text files, one at a time or hundreds at once. Your files stay where they are.
- Brings your list and your place over from a QuickNovel or NeoQN backup.
- A roomy list or covers, with shelves, sorting, filters and search.
- Finds books you have twice and joins them, keeping the furthest place and all bookmarks and notes.

**NSFW sorting**
- Looks through the text of your books on the phone and tells you which ones are NSFW. Nothing is sent anywhere.
- Splits the NSFW books into categories you can rename, delete and add to, such as Harem or Romance. Say which words put a book in, or pick the books yourself. A book can be in several.
- Your own answer always wins. You can blur or hide those covers and keep the books out of Recent and Discover.
- How it decides, and how often it is wrong, is in [docs/content-sorting.md](docs/content-sorting.md).

**Reader**
- Scroll or turn pages, with your own text size, letters, spacing and page color.
- Bookmarks, highlights, notes, word meanings and search inside a book.
- Reads to you, also with the screen off.
- Text fixes repair broken letters, take out ads and join cut lines. You can change words and names yourself. The original text is always kept.

**Discover**
- Looks through the sources for what you like and leaves out what you don't.
- Can look for new chapters of the online novels in your library.

**Looking after it**
- Backups in one file, by hand or every week.
- Pages for storage, reading stats and help.

## Screenshots

Drawn by the real screens at 720 x 1612. The books and covers in them are made up.

| Library | Discover | A book | Reader |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/01_library.png" width="195" alt="Library" /> | <img src="docs/screenshots/02_discover.png" width="195" alt="Discover" /> | <img src="docs/screenshots/03_book.png" width="195" alt="A book" /> | <img src="docs/screenshots/04_reader.png" width="195" alt="Reader" /> |

| NSFW sorting | Recent | Backup | More |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/05_nsfw-sorting.png" width="195" alt="NSFW sorting" /> | <img src="docs/screenshots/06_recent.png" width="195" alt="Recent" /> | <img src="docs/screenshots/07_backup.png" width="195" alt="Backup" /> | <img src="docs/screenshots/08_more.png" width="195" alt="More" /> |

## Sources

| Site | What the app reads |
| --- | --- |
| [Scribble Hub](https://www.scribblehub.com) | Novels that writers post there themselves |
| [Royal Road](https://www.royalroad.com) | Novels that writers post there themselves |
| [WebNovel](https://www.webnovel.com) | Free chapters only. Locked and paid chapters are skipped |
| [Archive of Our Own](https://archiveofourown.org) | Works anyone can read without signing in. The app asks it for very little at a time |
| Authors' own sites | [The Wandering Inn](https://wanderinginn.com), [A Practical Guide to Evil](https://practicalguidetoevil.wordpress.com), [Pale Lights](https://palelights.com), [Katalepsis](https://katalepsis.net), [Time to Orbit: Unknown and The Void Behind](https://derinstories.com), [Harry Potter and the Methods of Rationality](https://hpmor.com) |

The novels belong to their writers, and each site has its own rules. Whoever uses the app has to keep to them. The app is not connected to any of these sites, holds no novels itself, and asks for one page at a time.

Some sites check that a person is there. The app shows you that check in its own browser window and you pass it by hand. It never goes around it.

You can add plugins made for [LNReader](https://github.com/lnreader/lnreader) by the link of their repository. The app comes with no repository. Each plugin is closed in: it can't reach your library, your files, other plugins or your logins on other sites. After adding one, the app tries it down to a chapter and says what works. Only add sites that share novels with their writers' okay.

You can also follow a story feed, open your own book collection from a home server, or add a source file for a site that has the right to show its novels. See [docs/extensions](docs/extensions/README.md).

## Build it

You need JDK 17 and the Android SDK (API 35).

```bash
git clone https://github.com/DeathKnell837/VellumNovel.git
cd VellumNovel
./gradlew assembleDebug
```

The APK is in `app/build/outputs/apk/debug`.

`./gradlew assemblePreview` makes a test app. It installs next to the real one, has its own library, and can't delete files on the phone.

## Tests

```bash
./gradlew testDebugUnitTest
```

This runs the plain tests in a minute or two. To also run the database tests and draw every screen at the size of a 720 x 1612 phone:

```bash
./gradlew testDebugUnitTest -Dvellum.captureScreenshots=true
```

The pictures land in `app/build/pictures`.

## For developers

[docs/HANDOVER.md](docs/HANDOVER.md) is the map: screens, data, backup file, background work, tests, how a release is made, and what is still open.

## Licence

MIT. The libraries it is built with are listed in the app under More, About.
