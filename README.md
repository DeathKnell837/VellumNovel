# VellumNovel

> A modern, ad-free, Material 3 Android novel & EPUB reader — built as a cleaner, faster, smarter successor to QuickNovel with **real-time live reader settings**, **tap-and-hold scrolling**, **Scribble Hub & modern web-novel sources with tags & reviews**, an **Auto-Fix Everything Hub** (text repair + duplicate remover + read downloads cleaner), and **one-tap 250+ EPUB bulk migration**.

[![Android CI](https://github.com/DeathKnell837/VellumNovel/actions/workflows/android-ci.yml/badge.svg)](https://github.com/DeathKnell837/VellumNovel/actions/workflows/android-ci.yml)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=android&logoColor=white)
![Min SDK](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white)

## Download APK

Grab the latest **signed release APK** or debug build directly from the [GitHub Releases page](https://github.com/DeathKnell837/VellumNovel/releases/latest).

> **Signing consistency**: Every release from `v1.1.0` onward is signed with the same persistent `VellumNovel` release certificate (`SHA-256: E9:29:D0:93:…:A4:51`), so future updates install cleanly in-place with zero package conflicts.

---

## Screenshots

Captured directly from real Jetpack Compose screens at `360×806dp` (`720×1612`, `xhdpi` — Infinix HOT 40i layout).

### Library & Web-Novel Discovery

| Library & Shelves | 3-Column Source Hub | Scribble Hub Catalog & Tags | Novel Detail & 4-Axis Scores |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/01_library.png" width="195" alt="Library & Shelves" /> | <img src="docs/screenshots/02_discover_hub.png" width="195" alt="3-Column Source Hub" /> | <img src="docs/screenshots/03_discover_scribblehub.png" width="195" alt="Scribble Hub Catalog & Tags" /> | <img src="docs/screenshots/04_novel_detail.png" width="195" alt="Novel Detail & 4-Axis Scores" /> |
| Continue Reading hero, progress bars, unread badges & custom shelves | Scribble Hub, Royal Road, WebNovel Free, Tapas Free, AO3, SpaceBattles & more with live health dots | Ratings, status pills, chapter counts, synopses & single-line budget tags (`+N`) | Stats strip, 2×2 4-axis scores, content warnings, clickable tags & `Chapters \| Reviews \| Similar` tabs |

### Reader & Power Features

| Live Preview Reader (`14sp` Sans) | Auto-Fix Everything Hub | 250+ EPUB Bulk Import | Updates, History & Stats |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/05_reader_live_preview.png" width="195" alt="Live Preview Reader" /> | <img src="docs/screenshots/06_autofix_hub.png" width="195" alt="Auto-Fix Everything Hub" /> | <img src="docs/screenshots/07_bulk_import.png" width="195" alt="250+ EPUB Bulk Import" /> | <img src="docs/screenshots/08_updates_history.png" width="195" alt="Updates, History & Stats" /> |
| QuickNovel-matched `14sp` Sans Scroll Mode with non-scrimmed real-time appearance panel | Duplicate library merger, duplicate file remover & already-read `Download/` cleaner | One-tap Auto-Scan `Download/Epub` + QuickNovel/NeoQN backup migration & SAF picker | Streak, reading time & words strip, dual `Updates \| History` tabs & 1-tap resume |

### Tachiyomi-Style Extensions Hub

<p align="center">
  <img src="docs/screenshots/09_extensions_hub.png" width="220" alt="Tachiyomi-Style Extensions Hub" /><br/>
  <sub>Add JSON repos, install/update sources in one tap, or build custom sources with Auto-Detect &amp; live testing — zero APK installs</sub>
</p>

---

## What's New in v1.4.0

### Better UX, Proper Extension Icons & Smarter Custom Sources
- **Proper Extension Icons & Dark-Mode Polish**: New `ExtensionIconAvatar` with gradient backdrops, hairline borders, auto-fetched site favicons layered over monogram fallbacks, and an **Icon Style** picker (`Favicon`, `Book`, `Sparkles`, `Flame`, `Bolt`, `Globe`, `Castle`). Brightened dark-mode colors for AO3, Royal Road, Scribble Hub, Inkitt, SpaceBattles & WebNovel.
- **Hotlink-Safe Cover Loading & Smarter Auto-Detect**: Coil now sends `Referer` and `Accept: image/*` headers so hotlink-protected covers load cleanly. `DynamicJsonSource` skips placeholder images, supports CSS `background-image`, and adds OpenGraph/Schema.org + automatic chapter-link fallbacks.
- **Guided 3-Step `+ Custom` Source Builder**: Live tile preview, **Step 1** site homepage `Detect` (live selector scoring + `<form>` search URL + favicon), **Step 2** optional sample novel URL `Detect Chapters` (cover, author, synopsis, tags & chapter list), and **Step 3** icon/color picker + rich `Test Live` report (novels + covers + chapters).
- **Organized Tabs & Built-In Instructions**:
  - **Discover → Sources** organized into *Your Custom Sources*, *Web-Novel Platforms*, and *Feeds & Catalogs* with a **`?` Quick Guide** button and inline `Edit` button inside custom sources.
  - **Auto-Fix Hub** reorganized into **`Cleanup | Text Fix | Sources`** segmented tabs (with inline `Verify` buttons for `403` / browser checks).
  - **Quick Start & Help Guide** sheet accessible from Discover, Extensions, and Settings.

---

## What's New in v1.3.0

### Tachiyomi-Style Extension Repos & Custom Source Builder
- **One-Tap JSON Extension Repositories** (`Discover → Extensions`) — paste any VellumNovel `index.json` repo URL (or open a `vellumnovel://add-repo?url=...` deep link) to browse, install, enable/disable, and update custom sources in one tap with zero APK installs or arbitrary code execution.
- **Visual `+ Custom` Source Builder with Auto-Detect** — paste a website URL and tap **Detect** to auto-classify **Madara / WordPress**, **Novel Catalog**, or **Blog / Web Serial** layouts, pick a badge color, customize CSS selectors if needed, verify with **Test Live**, and **Save & Install** immediately.
- **Import / Export JSON Sharing** — import a `.json` file, raw URL, or pasted JSON spec (`vellumnovel://add-source?url=...`), or tap **JSON** on any installed extension to copy and share it. Clear guidance is shown if a Tachiyomi APK or LNReader JS repo URL is pasted.
- **Full Integration Everywhere** — installed custom extensions automatically appear in Discover's Source Hub, federated search, URL paste routing, background update checks, Smart Source Migration, and Library backups (with non-destructive Room **v2 → v3** migration).
- **Official Example Repo** — see [`docs/extensions/index.json`](docs/extensions/index.json) and [`docs/extensions/README.md`](docs/extensions/README.md) (featuring public-domain **Standard Ebooks** sources).

---

## What's New in v1.2.0

### 1. Expanded True Light-Novel & Web-Novel Sources (10 Total!)
- Added **4 major free web-novel & serial platforms** ranked at the top of the 3-column Source Hub:
  - **WebNovel (Free)** — System, Cultivation, Isekai, Xianxia, Xuanhuan & Martial Arts rankings/genres; **strictly skips locked/paid chapters** (`<svg>` lock icons filtered out)
  - **Tapas (Free)** — Official `COMMUNITY_NOVEL` JSON API (no Cloudflare) for free Action Fantasy, Romance Fantasy & light novels; **strictly filters out paid/WUF episodes**
  - **AO3 Originals** — Original Works & long-form web fiction with rich tags, content warnings, stats (*Hits / Kudos / Bookmarks / Words*) & reader comments
  - **SpaceBattles** — Progression Fantasy, LitRPG, sci-fi & original serials via XenForo 2 Threadmarks (also supports pasted **Sufficient Velocity** thread links)
- **QuickNovel-Style Multi-Source Search Filter**: Toggle which sources appear directly inside federated search results with 1-tap `FilterChip` pills.

### 2. Smart Source Migration (Strict `≥` Chapter-Count Guarantee)
- **Automatic Direct Source Linking on Backup Import**: QuickNovel/NeoQN backup entries from Royal Road, Scribble Hub, WebNovel, Tapas, AO3, Wattpad, or SpaceBattles now link **directly to the live source** instead of staying as `"tracked"` placeholders.
- **One-Tap Migrate Source Sheet** ([`MigrateSourceSheet`](app/src/main/java/com/deathknell/vellumnovel/ui/components/MigrateSourceSheet.kt)) on every Novel Detail screen — searches all web-novel sources, verifies exact chapter counts, shows chapter deltas (`+24 ch` / `Same ch` / `-40 ch`), and **strictly recommends only sources with `≥` current chapters**. Lower-count candidates are flagged with warnings and require explicit confirmation.
- **Batch Auto-Migrate Sources (`≥ Chapters`)** card inside **Auto-Fix Hub** — automatically migrates QuickNovel-tracked entries to verified higher-or-equal-chapter sources while preserving reading progress, shelves, bookmarks, highlights, notes, and replace rules.

---

## What's New in v1.1.0

### 1. Legitimate Modern Web-Novel Sources (QuickNovel-Style 3-Column Hub)
- Replaced old public-domain-only catalogs with modern, author-published free platforms:
  - **Scribble Hub** — rankings (`Trending`, `Popular`, `Best Rated`, `Latest`, `Completed`), 22 genre filters, tags, ratings, views/readers stats, full chapter TOC, reader reviews & similar novels
  - **Royal Road** — official JSON API with 8 rankings, 18 genre tags, 4-axis scores (*Story / Style / Grammar / Character*), content warnings, spoiler-tagged reviews, similar novels & author notes
  - **Inkitt** — genres, search, JSON-LD book metadata, reviews & clean chapter extraction
  - **Wattpad (Free Only)** — strictly free stories & parts (`isPaywalled`/`isPaid` filtered out), tags, reads/votes & comments
  - **Web Serial RSS** — auto-fetches full chapter text on summary-only RSS feeds
  - **OPDS 2.0 / 1.2** — Calibre, Kavita & Komga catalogs with Basic Auth support
- **Rich Cards & Detail Pages**: Ratings, status pills, chapter counts, 2-line synopses, single-line budget tags (`+N`), stats strip, 2×2 4-axis scores, content warnings, clickable tag chips, sticky **`Chapters | Reviews | Similar`** tabs with Mali-G57-safe Spoiler Veil, and user-driven **`Open Web` / `Verify in Browser`** dialog (no automated CAPTCHA bypass).
- **Direct URL Paste & Android Share Intent**: Paste or share any Scribble Hub, Royal Road, Inkitt, Wattpad, or RSS URL straight into VellumNovel.

### 2. Reader UX (QuickNovel-Matched Default + Live Preview + Hold-to-Scroll)
- **QuickNovel-Matched Default Style**: Clean Sans-Serif, `14sp`, `1.42x` line height, `10dp` paragraph gap, `18dp` margins, **Scroll Mode default**.
- **Real-Time Live Preview Settings Panel**: Docked bottom panel with **zero dark blocking scrim** — drag Font Size, Line Spacing, Paragraph Gap, Side Margins, or Scroll Speed and watch the actual chapter text above update live at 90 Hz without closing the menu! Includes 1-tap *Reset to QuickNovel Default*.
- **Tap to Show Menus & Tap-and-Hold to Scroll**: Single tap anywhere toggles the HUD; hold on text to smoothly scroll at 90 Hz and release to stop immediately. Dedicated *Highlight / Define* pick mode in the top HUD, plus Share Quote and Read Aloud From Here.

### 3. One-Tap Bulk Import for 250+ EPUBs & QuickNovel/NeoQN Migration
- **Auto-Scan Phone & Import All** (via optional `MANAGE_EXTERNAL_STORAGE` / All Files Access) — pre-checks `Download/Epub/` and QuickNovel/NeoQN backup files (`QN_Backup_*.txt`, `neoQN_Backup_*.json`) for zero-copy 2-worker parallel import.
- **In-App Folder Browser** + SAF fallback (`OpenDocumentTree` pre-pointed to `Download/Epub`).
- Fixed Android Base64 newline BitSet parsing (>456 ch), 16 KB backup sniffing, `+` URI decoding, and concurrent import deduplication.

### 4. Auto-Fix Everything Hub
- **Duplicate Library Merger**: Detects exact SHA-256 and normalized-title duplicates and merges them while keeping highest progress, bookmarks, highlights & replace rules.
- **Duplicate File Remover**: Finds exact duplicate EPUB/book files in `Download/` & `Download/Epub/` with reclaimable MB preview.
- **Already-Read Downloads Cleaner**: Matches finished/Completed novels against files in `Download/` & `Download/Epub/` with checkboxes, MB total, optional *Also remove from library*, and confirmation dialog.
- **LitRPG-Safe Text Auto-Fix**: Preserves `<table>` status screens, `[System]` brackets, and `Lv.`/`Ch.` abbreviations while fixing mojibake, hard wraps, typography, duplicate titles & boilerplate.

### 5. Library, Updates & History Upgrades
- **Updates | History** dual tabs with Reading Stats strip and 1-tap resume.
- **Download Queue Banner** with Cancel / Retry / Verify in Browser, 400ms courtesy delay, and 3-failure circuit breaker.
- **Tag search** in Library, **Select All / Batch Download / Batch Mark Read**, and safe custom shelf deletion.

---

## Build Locally

```bash
git clone https://github.com/DeathKnell837/VellumNovel.git
cd VellumNovel
./gradlew testDebugUnitTest lintDebug assembleDebug
```

For a signed release APK, set `VELLUM_KEYSTORE_PATH`, `VELLUM_STORE_PASSWORD`, `VELLUM_KEY_ALIAS`, and `VELLUM_KEY_PASSWORD` before running `./gradlew assembleRelease`.

## License

MIT License — VellumNovel does not host or redistribute copyrighted books. All built-in sources are legitimate author-published free platforms or open syndication/OPDS feeds, plus local files imported by the user.
