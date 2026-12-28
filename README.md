# VellumNovel

> A modern, ad-free, Material 3 Android novel, audiobook & EPUB reader — engineered as a cleaner, faster, smarter successor to QuickNovel with an intelligent **Auto-Fix Engine**, **full QuickNovel / NeoQN Library Migration**, and exclusively legitimate, open public-domain & web-serial sources.

[![Android CI](https://github.com/DeathKnell837/VellumNovel/actions/workflows/android-ci.yml/badge.svg)](https://github.com/DeathKnell837/VellumNovel/actions/workflows/android-ci.yml)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=android&logoColor=white)
![Min SDK](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white)

## Download APK

Grab the latest **signed release APK** (~2.3 MB) or debug build directly from the [GitHub Releases page](https://github.com/DeathKnell837/VellumNovel/releases/latest).

---

## Migrate from QuickNovel / NeoQN

Already have hundreds of novels in **QuickNovel** or **NeoQN (QuickNovel-Enhanced)**?

1. In QuickNovel / NeoQN, export a backup (`QN_Backup_*.txt`, legacy `.json`, or `neoQN_Backup_*.json`).
2. In **VellumNovel**, tap **`+`** in the top Library search pill (or open **Settings → Migrate from QuickNovel / NeoQN**).
3. Select your backup file **and/or** bulk-import your **`Download/Epub/`** folder (or multi-select files from `Download/`).
4. VellumNovel automatically:
   - Restores **all shelves** (`Reading`, `Plan to Read`, `On Hold`, `Completed`, `Dropped`, plus NeoQN custom categories)
   - Transfers **reading progress** (`reader_epub_visual_position`, `reader_epub_position_chapter`, little-endian `reader_epub_read_biset` BitSet read-chapter tracking, `reader_epub_position_read`)
   - Imports **ratings, personal notes, and word/alias replacement rules**
   - Matches local EPUBs using **4-tier fuzzy/sanitized filename matching**
   - Preserves unsupported third-party scraping entries cleanly as **Tracked (`Needs EPUB`)** cards with 1-tap **Link Local EPUB/TXT**, **Search Open Sources**, or **Attach RSS Feed** (auto-converts Royal Road URLs!)

---

## Highlights

### Editorial & Power-Reader UX (Calibrated for 360dp HD+ & 90/120 Hz Displays)
- **True Edge-to-Edge & 3-Button Nav Safe**: Reactive `SystemBarStyle` sync keeps status/navigation icons crisp on all 6 themes (*Obsidian Ink*, *AMOLED Midnight*, *Nordic Slate*, *Vellum Paper*, *Sepia Tea*, *E-Ink Daylight*).
- **Morphing Active Capsule Floating Pill**: Single-line active capsule navigation built to fit compact `360dp` screens with zero wrapping.
- **4 Library Layouts**: QuickNovel-style **List** (with `downloaded/total Chapters`, `+unread` pill & 1-tap action), **2-Col Bento**, **3-Col Grid**, and **4-Col Compact Grid**.
- **Palette-Extracted Cover Aura**: Zero-blur HSL-clamped radial glow behind hero cards & detail headers.
- **Zero-OOM Streaming EPUB Engine**: Random-access `ZipFile` ingestion, 2-pass WebP cover downsampling, SHA-256 deduplication, resumable `ImportLedger`, and 2-worker parallel folder imports with Coil 2.7.0 caching.
- **Immersive Reader**:
  - **3-Zone Tap Navigation** (Left 26% Prev / Center 48% HUD / Right 26% Next, zero double-tap delay)
  - **Left-Edge Brightness Swipe + Extra-Dim Bedtime Scrim** (restores system brightness on exit)
  - **Always-On Subtle Reading Footer** (`Ch. X · %`, `Book %`, live Clock & Battery via BroadcastReceivers — zero polling!)
  - **Draggable Chapter Progress Scrubber** with **Undo Jump** checkpoint
  - **Overflow-Safe `TextMeasurer` Paged Mode** + virtual End-of-Chapter cards
  - **`withFrameNanos` Auto-Scroll Teleprompter** with floating auto-dimming speed pill & touch-to-pause
  - **TTS Read-Aloud** with sentence highlight, comfort-band auto-scroll, **`Back to Audio`** anti-fight pill, speed/pitch/voice/sleep timer
  - **Bionic Reading**, `Hyphens.Auto` justified text, `680dp` max measure cap, 4-color highlights, notes, bookmarks, in-book search, quick **Alias Rule**, and offline-cached **Dictionary Lookup**
- **Massive-Book Chapter Manager**: Search, `All / Unread / Offline` filter, `Jump #`, and long-press **Mark Previous Read** for 400–2,400+ chapter web serials.

### Intelligent Auto-Fix Engine
- HTML → clean text extraction, mojibake & zero-width char healer, Gutenberg/web-nav boilerplate stripper, hard line-wrap reconstructor, smart typography polish (sparing URLs & abbreviations), duplicate heading removal, safe regex replace rules, malformed-EPUB auto-healing, and Open Library metadata backfill.

### Verified Legitimate Open Sources
| Source | Type | Capabilities |
| :--- | :--- | :--- |
| **Standard Ebooks** | Curated Public Domain | Atom new releases + catalog search + crisp covers + direct EPUB |
| **Project Gutenberg** | 75,000+ PD Classics | OPDS + Gutendex failover + 4-tier EPUB/HTML/TXT failover |
| **Wikisource** | Open Library Wiki | MediaWiki API + natural chapter sort + `redirects=1` clean fetch |
| **Internet Archive PD** | Public Domain Archive | Strictly PD/Gutenberg/Standard collections + smart EPUB picker |
| **LibriVox Audio** | Human-Narrated Audio | Streaming MP3 chapters + interactive scrubber/speed + Gutenberg links |
| **Web Serial RSS** | Open RSS / Atom | Auto-converts Royal Road URLs to official syndication RSS feeds |
| **OPDS Catalogs** | Bring Your Own Feed | HTTPS or LAN HTTP OPDS 1.2 feeds with optional Basic Auth |

---

## Build Locally

```bash
git clone https://github.com/DeathKnell837/VellumNovel.git
cd VellumNovel
./gradlew testDebugUnitTest assembleDebug
```

For a signed release APK, set `VELLUM_KEYSTORE_PATH`, `VELLUM_STORE_PASSWORD`, `VELLUM_KEY_ALIAS`, and `VELLUM_KEY_PASSWORD` before running `./gradlew assembleRelease`.

## License

MIT License — VellumNovel does not host or redistribute copyrighted books. All built-in catalogs serve public-domain or open-syndication content, plus local files imported by the user.
