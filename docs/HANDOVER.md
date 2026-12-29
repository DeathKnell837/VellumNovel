# VellumNovel — Developer Handover

> **Last updated:** 2026-12-29  
> **Repository:** `https://github.com/DeathKnell837/VellumNovel` (`main` branch)  
> **Package / `applicationId`:** `com.deathknell.vellumnovel`  
> **Current version on `main`:** `1.4.0` (`versionCode = 6`)  
> **Target device:** Infinix HOT 40i (`X6528`) — `720×1612` (`360×806dp`, `xhdpi`), 90 Hz, Android 13 (API 33), 3-button nav, Unisoc T606 / Mali-G57 MP1, 8 GB RAM, 128 GB storage, ~250 EPUBs in `Download/Epub/`  
> **SDK / Stack:** Kotlin, Jetpack Compose Material 3 (`compose-bom:2025.02.00`), Navigation Compose `2.8.6`, Room `2.6.1` (schema **v3**, WAL mode), DataStore Preferences `1.1.2`, OkHttp `4.12.0`, Jsoup `1.18.3`, Coil `2.7.0`, kotlinx.serialization `1.7.3`, WorkManager `2.10.0` (dependency present, unused), `minSdk = 26`, `targetSdk = 35`, `compileSdk = 35`, JVM 17  
> **DI / State Pattern:** Manual dependency container (`AppContainer` inside `VellumApplication.kt`) + lightweight cross-tab state holder (`AppSessionState`). No Hilt/Dagger and no ViewModels.  
> **Signing Identity (persistent across v1.1.0–v1.4.0):** RSA-2048 cert SHA-256 `e929d0932a4b4873aa20eedbf80e64f31b6fe026b27b1c33b92347b0821aa451` (`CN=VellumNovel, OU=Mobile, O=DeathKnell837, L=Manila, C=PH`)

---

## 1. App Map (Every Screen, Sheet, Dialog & Purpose)

### Entry Point, DI & Navigation Shell

| Component | Purpose | File |
|---|---|---|
| `MainActivity` | Single-activity host: splash screen (`installSplashScreen`), edge-to-edge bars, `FLAG_KEEP_SCREEN_ON` during bulk import, SAF/All-Files activity result launchers (`OpenMultipleDocuments`, `OpenDocumentTree`, `OpenDocument`, `CreateDocument`), incoming `ACTION_VIEW` (EPUB/TXT + `vellumnovel://add-repo` & `vellumnovel://add-source`) and `ACTION_SEND` shared URLs. | `app/src/main/java/com/deathknell/vellumnovel/MainActivity.kt` |
| `VellumApplication` / `AppContainer` / `AppSessionState` | Initializes `ResilientHttpClient` with device WebView UA, builds the manual DI graph (Room DB, DataStore, OkHttp, `SourceRegistry`, `ExtensionManager`, `MetadataAutoFixer`, `DictionaryService`, `LocalBookImporter`, `LibraryRepository`, `ReaderRepository`, `BulkImportCoordinator`, `TtsController`, `AudioStreamController`), configures Coil `ImageLoader` (80 MB disk cache + synced UA + `Referer` interceptor), seeds defaults via `SampleLibrarySeeder`. | `app/src/main/java/com/deathknell/vellumnovel/VellumApplication.kt` |
| `VellumNavGraph` / `VellumFloatingBottomBar` | Compose `NavHost` with 5 bottom-pill routes + 2 full-screen routes, floating capsule bottom bar sized for `360dp`, global `SnackbarHost`, and global `BulkImportSheet` modal. | `app/src/main/java/com/deathknell/vellumnovel/ui/navigation/VellumNavGraph.kt` |

### Navigation Routes (7 Screens)

| Route | Screen | Purpose | File |
|---|---|---|---|
| `library` | `LibraryScreen` | Saved library shelves (`All`, `Downloads`, `Needs EPUB`, 5 seeded system categories + custom shelves), live search, 5 sort modes (`Recent`, `Unread`, `Title`, `Chapters`, `Added`), 4 layouts (`List`, `Bento 2-Col`, `Grid 3-Col`, `Compact 4-Col`), resume-reading banner, bulk-import progress bar, multi-select batch actions (move shelf, download, Auto-Fix, remove), custom shelf create/rename/delete. | `app/src/main/java/com/deathknell/vellumnovel/ui/screens/LibraryScreen.kt` |
| `discover` | `DiscoverScreen` | Dual-mode hub: **`Sources` tab** (grouped into *Your Custom Sources* with `+ Add`, *Web-Novel Platforms*, *Feeds & Catalogs*, plus *Popular Genres*) and **`Extensions` tab** (embeds `ExtensionsHubContent`). Also hosts single-source browse/filter/sort/pagination, federated cross-source search, direct URL routing (`SourceRegistry.routeUrl`), `+ Feed` dialog (`AddCustomFeedDialog`), `?` Quick Guide button, and inline `Edit` for `DynamicJsonSource`. | `app/src/main/java/com/deathknell/vellumnovel/ui/screens/DiscoverScreen.kt` |
| `updates` | `UpdatesScreen` | Reading streak/minutes/words strip + **`Updates` tab** (recent chapter updates across online library novels + manual *Check Now*) and **`History` tab** (last-read novels with 1-tap resume, remove single item, clear all history). | `app/src/main/java/com/deathknell/vellumnovel/ui/screens/UpdatesScreen.kt` |
| `autofix` | `AutoFixLabScreen` | Organized into 3 segmented tabs: **`Cleanup`** (Scan Library & Download Folder for duplicate novels, duplicate EPUB files, and already-read downloads; Auto-Migrate tracked/older sources with `>=` chapter guard; batch Auto-Fix entire library; reading stats), **`Text Fix`** (8 Auto-Fix toggles, live Before/After preview on broken sample text, custom regex/text Replace Rules CRUD), **`Sources`** (Source Health diagnostics table with latency/error status, `Test All`, inline `Verify` browser dialog button). | `app/src/main/java/com/deathknell/vellumnovel/ui/screens/AutoFixLabScreen.kt` |
| `settings` | `SettingsScreen` | Quick Start & Help Guide card, QuickNovel/NeoQN migration buttons, 6 themes (`Obsidian Ink`, `AMOLED Midnight`, `Nordic Slate`, `Vellum Paper`, `Sepia Tea`, `E-Ink Daylight`) + Material You Dynamic Color + Cover Aura toggle, global reader defaults, Manage Extensions shortcut, OPDS & RSS feed list (toggle/add/delete), JSON Backup/Restore, Clear Temp & Cover Cache, Clear Browser Cookies, Clear Reading History, About card. | `app/src/main/java/com/deathknell/vellumnovel/ui/screens/SettingsScreen.kt` |
| `detail/{novelId}` | `NovelDetailScreen` | Cover Aura hero header, compact stats strip (Views/Follows/Favs/Words/Chapters), rating + 4-axis breakdown, content warnings, expandable synopsis, clickable genre/tag chips, actions (Start/Resume/Link EPUB, Library/Category, Download/Cancel offline, Auto-Fix, Export EPUB, Migrate Source, Notes, Share Poster, Open Web, Refresh), 3 tabs: **`Chapters`** (`All`/`Unread`/`Offline` filters, search, reverse order, jump dialog), **`Reviews`** (spoiler reveal, pagination), **`Similar`**. | `app/src/main/java/com/deathknell/vellumnovel/ui/screens/NovelDetailScreen.kt` |
| `reader/{novelId}/{chapterIndex}` | `ReaderScreen` | Full-screen vertical **Scroll Mode** (default) and **Paged Horizontal Mode** reader; single-tap HUD toggle; press-and-hold auto-scroll + continuous teleprompter; left-edge brightness + extra-dim scrim; hardware volume-key paging; Bionic Reading; clock/battery/progress footer; chapter scrub checkpoint undo; reading-session logging; hosts reader sheets. | `app/src/main/java/com/deathknell/vellumnovel/ui/screens/ReaderScreen.kt` |

### Modals, Sheets, Dialogs & Shared UI

| Component | Purpose | File |
|---|---|---|
| `ReaderAppearancePanel`, `ReaderAutoFixSheet`, `ReaderContentsSheet`, `ReaderTtsSheet`, `ParagraphActionSheet` | Translucent live-preview typography panel (font, size, line height, paragraph gap, margin, align, theme override, scroll speed, hold-to-scroll, bionic, paged, volume keys), per-chapter live Auto-Fix toggles, Contents sheet (TOC, Bookmarks, Highlights, In-Book Search), TTS controls (speed/pitch/voice/sleep timer), paragraph long-press actions (Bookmark, Highlight + Note, Dictionary lookup, Add Replace Rule, Copy, TTS from here). | `app/src/main/java/com/deathknell/vellumnovel/ui/screens/ReaderSheets.kt` |
| `BulkImportSheet` | 1-tap All-Files scanner (`Download/Epub/` + QuickNovel/NeoQN/Vellum backups), built-in folder browser, SAF folder/multi-file/backup pickers, live import progress banner with cancel/retry. | `app/src/main/java/com/deathknell/vellumnovel/ui/components/BulkImportSheet.kt` |
| `ExtensionsHubContent`, `AddExtensionRepoDialog`, `ImportExtensionJsonDialog`, `CustomSourceBuilderSheet` | Extension repo manager, collapsible Quick Guide, installed custom source cards (`Open`, `Edit`, `Test`, `JSON` copy, enable toggle, delete), and guided 3-step `+ Custom` source builder (Step 1 homepage `Detect` + inline `Verify in Browser`, Step 2 optional sample novel URL `Detect Chapters`, Step 3 Icon Style + Color + Preset + `Test Live`). | `app/src/main/java/com/deathknell/vellumnovel/ui/components/ExtensionsHub.kt` |
| `MigrateSourceSheet` | Per-novel live search across sources showing only candidates with `>=` current chapter count and migrating while preserving progress, bookmarks, highlights, and replace rules. | `app/src/main/java/com/deathknell/vellumnovel/ui/components/MigrateSourceSheet.kt` |
| `QuickGuideSheet` | 5-topic expandable plain-English guide modal (Add Custom Sources, Fix 403/Browser Check, Migrate 250+ EPUBs & Backups, Reader Controls, Auto-Fix & Storage Cleanup). | `app/src/main/java/com/deathknell/vellumnovel/ui/components/QuickGuideSheet.kt` |
| `SourceBrowserDialog` | Visible, user-controlled WebView popup opened ONLY when the user taps `Verify` / `Verify in Browser` / `Open Web`. Flushes cookies into Android `CookieManager` and syncs `ResilientHttpClient.runtimeUserAgent`. | `app/src/main/java/com/deathknell/vellumnovel/ui/components/SourceBrowserDialog.kt` |
| `NovelCover`, `SourceBadge`, `ExtensionIconAvatar`, `HealthDot`, `EmptyStatePanel` | Cover renderer with deterministic typographic fallback, WCAG AA source badges (dark & light themes), extension icon tile (gradient backdrop + hairline border + Coil favicon or 7 Material vector glyphs over monogram fallback), source health indicator dot, empty states, shimmer & press-scale modifiers. | `app/src/main/java/com/deathknell/vellumnovel/ui/components/SharedComponents.kt` |

### Core Data & Engine Packages

- `data/local/`: `VellumDatabase.kt`, `Entities.kt`, `Daos.kt`, `PreferencesStore.kt`
- `data/network/`: `ResilientHttpClient.kt`
- `data/repository/`: `LibraryRepository.kt`, `ReaderRepository.kt`
- `data/sources/`: `NovelSource.kt`, `SourceRegistry.kt`, `ScribbleHubSource.kt`, `RoyalRoadSource.kt`, `WebNovelSource.kt`, `TapasFreeSource.kt`, `Ao3Source.kt`, `SpaceBattlesSource.kt`, `InkittSource.kt`, `WattpadSource.kt`, `RssSerialSource.kt`, `OpdsSource.kt`, `WebArticleExtractor.kt`
- `data/extensions/`: `ExtensionModels.kt`, `ExtensionRepoParser.kt`, `ExtensionManager.kt`, `DynamicJsonSource.kt`
- `data/migration/`: `DirectStorageScanner.kt`, `SafFolderScanner.kt`, `BulkImportCoordinator.kt`, `QuickNovelBackupParser.kt`, `MigrationReconciler.kt`, `SourceMigrationEngine.kt`
- `data/engine/`: `AutoFixEngine.kt`, `ChapterAutoSplitter.kt`, `EpubParser.kt`, `EpubExporter.kt`, `LocalBookImporter.kt`, `LibraryBackupManager.kt`, `LibraryCleanupEngine.kt`, `MetadataAutoFixer.kt`, `DictionaryService.kt`, `PosterShareGenerator.kt`, `SampleLibrarySeeder.kt`
- `audio/`: `TtsController.kt`, `AudioStreamController.kt`
- `ui/theme/`: `Theme.kt`, `Type.kt`, `AuraUtils.kt`

---

## 2. Feature Status Matrix

Status labels are strictly: **Working on a real phone**, **Working only in tests**, **Partly working**, or **Broken**.

| Feature | Status | Evidence & Notes |
|---|---|---|
| App install & in-place updates (v1.1.0–v1.4.0 persistent signing) | Working on a real phone | Confirmed on Infinix HOT 40i after clean install from debug-signed v1.0.0. v1.4.0 CI APK verified with matching SHA-256 `e929d093…`; on-device install of v1.4.0 pending user download. |
| Navigation & 360dp Material 3 UI (5-tab floating pill, 3-button nav insets) | Working on a real phone | Confirmed in v1.3.0/v1.3.1 screenshots on Infinix HOT 40i. v1.4.0 3-section Discover and 3-tab Auto-Fix verified in Compose screenshots; not yet re-checked on device. |
| Source Health diagnostics (`Test All`, latency & status dots) | Working on a real phone | Confirmed in v1.3.0 phone screenshot (`8 / 10 sources online`, Scribble Hub & SpaceBattles `HTTP 403`). v1.3.1 `HEAD -> GET` fallback & inline `Verify` button verified in unit tests and builds. |
| Built-in web-novel sources (10 platforms) | Partly working | 8/10 passed Source Health on real phone. Scribble Hub & SpaceBattles return Cloudflare `HTTP 403` until manually verified in `SourceBrowserDialog`. VM live E2E passed for Tapas, AO3, Inkitt, Wattpad, RSS; Royal Road/WebNovel/Scribble Hub/SpaceBattles hit Cloudflare challenge from VM datacenter IP; OPDS not tested against a real catalog server. WebNovel, Tapas, SpaceBattles, RSS, and OPDS do not support reviews. |
| Custom Source Builder (`+ Custom`) & Tachiyomi-style JSON extensions | Partly working | On v1.3.1 phone, user added `LibRead` and `Novel Bin` and loaded novel titles, but covers/authors/chapters failed. v1.4.0 adds Coil `Referer` header, OpenGraph/Schema.org/chapter-link fallbacks, Step 2 sample novel URL detector, and `ExtensionIconAvatar` — verified in `ExtensionEngineTest` and Compose screenshots, **not yet re-tested on real phone**. Repo catalogs also reset from memory on cold restart until refreshed. |
| Official Example Extension Repo (`docs/extensions/index.json` — Standard Ebooks) | Partly working | Repo JSON, browse (12 books), and detail (`/text/single-page`) work live. Chapter extraction uses `"contentSelector": "article"`, which matches 0 elements on Standard Ebooks' `<main><section>...</section></main>` XHTML, so it falls back to `WebArticleExtractor` (only extracts a single `<section>`). |
| Extension Icons (`ExtensionIconAvatar` favicons, 7 glyph styles, custom colors) | Working only in tests | Verified in v1.4.0 headless Compose screenshots (`02_discover_hub.png`, `09_extensions_hub.png`). Minor cosmetic truncation: `OPDS` renders as `OPD`. Not yet checked on real phone. |
| Quick Start & Help Guide (`QuickGuideSheet`) | Working only in tests | Added in v1.4.0; verified in builds and Compose; not yet opened on real phone. |
| Bulk Import & QuickNovel / NeoQN migration | Working only in tests | Unit-tested in `QuickNovelMigrationTest` & `DirectStorageScannerTest`, Compose-captured in `07_bulk_import.png`. Full 250-EPUB real-phone migration not yet confirmed by user screenshot. |
| Smart Source Migration (`>=` chapter count guard) | Working only in tests | Verified in `SourceMigrationTest`. Note: manual Discover link flow (`pendingLinkTargetNovelId`) drops bookmarks, highlights, and per-novel replace rules. |
| Auto-Fix Text Engine & Replace Rules | Working only in tests | Verified in `AutoFixEngineTest` & `ChapterAutoSplitterTest`. Replace Rules UI confirmed rendering on real phone in v1.3.0 screenshot (note: `->` replaced with plain ASCII in v1.3.1 for XOS font bug). |
| Auto-Fix Storage & Duplicate Cleanup (`LibraryCleanupEngine`) | Working only in tests | Verified in `LibraryCleanupEngineTest` (duplicate library merge, duplicate download EPUB deletion, already-read download deletion). Not yet confirmed on real phone. |
| Reader Core (Scroll default, 14sp Clean Sans 1.42x, tap HUD, hold-to-scroll, live preview, Paged Mode, Bionic Reading, brightness/extra-dim, bookmarks, highlights, in-book search) | Working only in tests | Scroll load deadlock fixed in `acac4f6`; verified in `ReadmeScreenshotCaptureTest` (`05_reader_live_preview.png`). Not yet confirmed end-to-end on real phone. Hardware volume-key paging depends on Compose focus. |
| Text-to-Speech (`TtsController` & `ReaderTtsSheet`) | Working only in tests | Compiles and wired to Reader UI; never exercised on a real Android TTS engine. |
| EPUB Import (`EpubParser`) & EPUB 3 Export (`EpubExporter`) | Working only in tests | Verified in `EpubRoundTripTest` (including malformed EPUB auto-heal). |
| JSON Library Backup & Restore (`LibraryBackupManager`) | Partly working | Round-trip verified in `LibraryBackupManagerTest`, but omits `reading_sessions`, `PreferencesStore`, `import_ledger`, and local cover image files in `filesDir/covers/`. |
| In-Reader Dictionary (`DictionaryService`) | Working only in tests | Live `api.dictionaryapi.dev` returned HTTP 200 on 2026-12-29; wired in `ParagraphActionSheet`, not tested on real phone. |
| Metadata Auto-Enrich (`MetadataAutoFixer`) | Working only in tests | Live OpenLibrary API returned HTTP 200 on 2026-12-29; best for published books, weak on web serials. |
| Poster Share Card (`PosterShareGenerator`) | Working only in tests | Wired to `NovelDetailScreen` Share button; not tested on real phone. |
| Manual Library Update Check (`UpdatesScreen`) | Working only in tests | Implemented in `LibraryRepository.checkAllLibraryUpdates()`. Automatic background polling is not implemented. |
| Audio Streaming (`AudioStreamController` + `audioUrl`/`audioFeedUrl`) | Broken | Class is instantiated in `AppContainer.audioStreamController`, but **zero UI screens invoke it** and no built-in source provides audio streams. |
| Automatic Background Update Checks (`WorkManager`) | Broken | `androidx.work:work-runtime-ktx:2.10.0` is declared in `app/build.gradle.kts`, but **zero `Worker` / `CoroutineWorker` classes exist**. |

*(Note: Automatic Cloudflare/CAPTCHA bypass is intentionally NOT implemented — by design and policy, protected sites use the manual user-controlled `SourceBrowserDialog`.)*

---

## 3. Source-by-Source Deep Dive (All 11 Sources)

Live VM probes below were executed on **2026-12-29** from the devbox VM (datacenter IP, Android Chrome 131 mobile UA). Real-phone results come from the user's **Infinix HOT 40i** screenshot in the Philippines (`Screenshot_20261229-180910.jpg`, v1.3.0) and custom-source screenshots (`183140.jpg`, `183143.jpg`, `183253.jpg`, v1.3.1).

### 1. Scribble Hub (`scribblehub`)
- **File:** `app/src/main/java/com/deathknell/vellumnovel/data/sources/ScribbleHubSource.kt`
- **How it gets data:** HTML scraping with Jsoup. Browse via `/series-ranking/?sort=...&order=...&pg=` and `/series-finder/?sf=1&gi=...&cp=...`; search via `/series-finder/?sf=1&sh=...`; details via `/series/{id}/-/`; full TOC via `POST /wp-admin/admin-ajax.php` (`action=wi_getreleases_pagination`, `pagenum=-1` with fallback `pagenum=1`, headers `X-Requested-With: XMLHttpRequest`, `Referer`, `Origin`); chapter body from `div#chp_raw, div.chp_raw` + `div.wi_authornotes`; reviews from `?pg=N#review` (`div.review_box`).
- **Live tests:**
  - Unit tests: `SourceParsersTest.scribbleHubGenreIdsMatchVerifiedIds` & `scribbleHubParsesCardsDetailsTocReviewsAndChapter` (HTML fixtures, pass).
  - Real phone (v1.3.0 Source Health): **Failed — `HTTP 403`**.
  - VM live probe (2026-12-29): Health & browse **Failed — `HTTP 403`**.
- **What fails today (exact error):** Cloudflare challenge on both mobile IP and VM IP: HTTP `403`, header `cf-mitigated: challenge`, HTML `<title>Just a moment...</title>`. `ResilientHttpClient` throws:
  `BrowserCheckRequiredException: "Scribble Hub requires a quick browser verification check."`
  Also, `NovelDetailScreen`'s initial auto-sync silently swallows this exception until the user taps Refresh or Download manually. Requires manual verification in `SourceBrowserDialog` (`Auto-Fix -> Sources -> Verify`).

### 2. Royal Road (`royalroad`)
- **File:** `app/src/main/java/com/deathknell/vellumnovel/data/sources/RoyalRoadSource.kt`
- **How it gets data:** Official v1 JSON API (`https://api.royalroad.com/v1`): browse `GET /fiction/list/{type}?genre=...&showStubs=false&page=&perPage=20`; search `POST /fiction/search/advanced` (or direct fiction ID URL lookup); detail `GET /fiction/{id}` + `/fiction/{id}/similar` (4-axis scores, content warnings, stats); reviews `GET /review/{id}?page=&sort=Top&dir=Descending`; chapters `GET /fiction/chapters/{chapterId}`. Strictly excludes `visible == false`, `isEarlyAccess == true`, and `isExclusiveChapter == true`. Health check pings `https://www.royalroad.com/`.
- **Live tests:**
  - Unit tests: `SourceParsersTest.royalRoadParsesListDetails4AxisScoresWarningsFreeChaptersAndReviews` (JSON fixtures, pass).
  - Real phone (v1.3.0 Source Health): **Pass — `532 ms`** (against `https://www.royalroad.com/`).
  - VM live probe (2026-12-29): `api.royalroad.com/v1/fiction/list/...`, `/fiction/21220`, and `/review/21220` **Failed — `HTTP 403`**.
- **What fails today (exact error):** From the VM datacenter IP, `api.royalroad.com/v1/*` returns HTTP `403`, header `cf-mitigated: challenge`, `<title>Just a moment...</title>` -> `BrowserCheckRequiredException: "Royal Road requires a quick browser verification check."`. **Design mismatch:** `healthCheckUrl` checks `www.royalroad.com/` while data calls hit `api.royalroad.com/v1`, so Source Health can show green even if the API subdomain challenges the device.

### 3. WebNovel (Free) (`webnovel`)
- **File:** `app/src/main/java/com/deathknell/vellumnovel/data/sources/WebNovelSource.kt`
- **How it gets data:** Browse via `GET /go/pcm/category/categoryAjax` (JSON, `X-Requested-With: XMLHttpRequest`, fallback HTML `/stories/novel`); search via `/search?keywords=`; details via `/book/{id}` (parses embedded `g_data.book=` JSON + OpenGraph meta tags) + `/book/{id}/catalog`; chapters from `.cha-words` (fallback `WebArticleExtractor`). **Strictly skips locked/paid chapters** (`<li>` with `<svg>` lock icon, `.j_locked`, or `data-is-locked="true"`). `supportsReviews = false`.
- **Live tests:**
  - Unit tests: `SourceParsersTest.webNovelParsesAjaxJsonAndSkipsLockedChapters` (fixtures, pass).
  - Real phone (v1.3.0 Source Health): **Pass — `913 ms`**.
  - VM live probe (2026-12-29): `categoryAjax` and `/stories/novel` **Failed — `HTTP 403`**.
- **What fails today (exact error):** From VM datacenter IP, HTTP `403`, `cf-mitigated: challenge`, `<title>Just a moment...</title>` -> `BrowserCheckRequiredException: "WebNovel (Free) requires a quick browser verification check."`. Paid/locked chapters are intentionally excluded; no reviews tab support.

### 4. Tapas (Free) (`tapas`)
- **File:** `app/src/main/java/com/deathknell/vellumnovel/data/sources/TapasFreeSource.kt`
- **How it gets data:** Browse via official JSON API `GET https://story-api.tapas.io/cosmos/api/v1/landing/genre?category_type=COMMUNITY_NOVEL&size=24&page={zeroPage}` (strictly keeps `bmType == "FREE"` and excludes `WUF`/`WUF_PLUS`/`PAY`); search via HTML `GET https://tapas.io/search?q=&t=NOVELS&page=`; detail via HTML `/series/{id}/info` + paginated JSON `/series/{id}/episodes?page=N&sort=OLDEST&init_load=0&large=true&last_access=0` (strictly skips `data-is-wait-or-pay`, `data-is-wuf`, `data-is-wuf-plus`, `data-is-charging`); episode body from `article.viewer__body, article.js-episode-article, .ep-html-contents`. `supportsReviews = false`.
- **Live tests:**
  - Unit tests: `SourceParsersTest.tapasFiltersOutPaidAndWufSeriesAndEpisodes` (pass).
  - Real phone (v1.3.0 Source Health): **Pass — `423 ms`**.
  - VM live E2E probe (2026-12-29): **ALL PASS (`HTTP 200`)** — browse (10/10 free items, e.g., `seriesId=284734`), detail info (167 KB, `og:title` & `js-series-description` present), episodes API (20 items), episode body (`viewer__body`, `js-episode-article`, `ep-html-contents` all present), search (`data-series-id` present).
- **What fails today:** No HTTP errors. Limitations: episode pagination stops at `MAX_EPISODE_PAGES = 15` (~300 episodes); WUF/paid series and episodes are intentionally skipped; no reviews support.

### 5. AO3 Originals (`ao3`)
- **File:** `app/src/main/java/com/deathknell/vellumnovel/data/sources/Ao3Source.kt`
- **How it gets data:** HTML scraping with `Cookie: view_adult=true` and `Referer: https://archiveofourown.org`. Browse/search via `/works/search?commit=Search&...&work_search[fandom_names]=Original+Work`; details via `/works/{id}?view_adult=true` + `/works/{id}/navigate?view_adult=true` (`ol.index li a`); reviews/comments via `?show_comments=true&view_adult=true&page=N#comments` (`ol.thread li.comment`); chapter body from `div#chapters div.userstuff`.
- **Live tests:**
  - Unit tests: `SourceParsersTest.ao3ParsesOriginalWorkCardsAndNavigateToc` (pass).
  - Real phone (v1.3.0 Source Health): **Pass — `1081 ms`**.
  - VM live E2E probe (2026-12-29): **ALL PASS (`HTTP 200`)** — browse (20 `li.work.blurb` cards), detail (`id="chapters"`, `userstuff`, not restricted), navigate (`ol.index`), comments (`ol.thread`).
- **What fails today:** Archive-locked works throw `IOException("This AO3 work requires an account login. Tap Open Web to view it.")`. Rapid downloads can trigger AO3 rate limiting (`HTTP 429` or `"Retry later"` -> `IOException("AO3 is temporarily rate-limiting requests. Wait a moment and retry.")`). AO3 works have no cover images (app displays deterministic typographic cover).

### 6. SpaceBattles (+ Sufficient Velocity) (`spacebattles`)
- **File:** `app/src/main/java/com/deathknell/vellumnovel/data/sources/SpaceBattlesSource.kt`
- **How it gets data:** XenForo 2 HTML scraping. Browse `forums.spacebattles.com/forums/{forum}/` (`original-fiction.48`, `creative-writing.18`, `quests.240`); search `/search/search?keywords=...`; details `/threads/{id}/threadmarks`; chapter post body `#js-post-{postId} article.message-body .bbWrapper`. Also routes pasted `forums.sufficientvelocity.com/threads/...` URLs. `supportsReviews = false`.
- **Live tests:**
  - Unit tests: `SourceParsersTest.spaceBattlesParsesForumThreadsAndThreadmarks` (pass).
  - Real phone (v1.3.0 Source Health): **Failed — `HTTP 403`**.
  - VM live probe (2026-12-29): **Failed — `HTTP 403`**.
- **What fails today (exact error):** Cloudflare challenge on both mobile IP and VM IP: HTTP `403`, header `cf-mitigated: challenge`, `<title>Just a moment...</title>` -> `BrowserCheckRequiredException: "SpaceBattles requires a quick browser verification check."`. Additionally, `parseThreadmarksHtml` only parses page 1 of `/threadmarks` (very long threads lose later chapters), and XenForo guest search may require cookies/rate-limit.

### 7. Inkitt (`inkitt`)
- **File:** `app/src/main/java/com/deathknell/vellumnovel/data/sources/InkittSource.kt`
- **How it gets data:** HTML scraping + JSON-LD. Browse `inkitt.com/genres/{genre}?page=`; search `/search?q=&page=` (`div[data-test-id=story-card]`); detail `/stories/{id}` (`script[type=application/ld+json]` for metadata/rating + regex `/stories/{id}/chapters/(\d+)` for chapter links); reviews `/stories/{id}/reviews` (JSON-LD `review[]`); chapter body `div#chapterText` (fallback `article p, main p`).
- **Live tests:**
  - Unit tests: `SourceParsersTest.inkittParsesStoryCard` (pass).
  - Real phone (v1.3.0 Source Health): **Pass — `562 ms`**.
  - VM live E2E probe (2026-12-29): **ALL PASS (`HTTP 200`)** — genre (20 cards), search (20 cards), detail (JSON-LD + 36 chapter URLs), reviews (JSON-LD `reviewBody`), chapter (`div#chapterText` present).
- **What fails today:** No HTTP errors. Limitations: chapter titles are generic (`"Chapter 1"`, `"Chapter 2"`, …) because only chapter numbers are regex-extracted; `loadReviews()` returns `emptyList()` for `page > 1`; only `"Popular"` sort exists.

### 8. Wattpad Free (`wattpad`)
- **File:** `app/src/main/java/com/deathknell/vellumnovel/data/sources/WattpadSource.kt`
- **How it gets data:** Official JSON/text endpoints on `https://www.wattpad.com`: search/browse `GET /v4/search/stories?query=&free=1&limit=20&offset=&fields=...`; detail `GET /api/v3/stories/{id}?fields=...`; chapter body `GET /apiv2/storytext?id={partId}` (server sends `Content-Encoding: gzip` HTML `<p>` blocks, decompressed transparently by OkHttp); comments `GET /v5/comments/namespaces/parts/resources/{partId}/comments?limit=20`. Strictly excludes `isPaywalled == true` and `isPaid == true`. Health check pings `/api/v3/categories`.
- **Live tests:**
  - Unit tests: `SourceParsersTest.wattpadFiltersOutPaywalledStories` (pass).
  - Real phone (v1.3.0 Source Health): **Pass — `298 ms`**.
  - VM live E2E probe (2026-12-29): **ALL PASS (`HTTP 200`)** — categories, search (5 free stories), detail (17 free parts), `storytext` (37 KB HTML paragraphs after gzip decode), comments JSON.
- **What fails today:** No HTTP errors today. Paywalled stories throw `IllegalStateException("This Wattpad story is paywalled and cannot be read for free.")`. Limitations: `browseFiltered` just searches by genre keyword; comments only load page 1 of the *first* chapter part.

### 9. Web Serial RSS (`rss_serial`)
- **File:** `app/src/main/java/com/deathknell/vellumnovel/data/sources/RssSerialSource.kt`
- **How it gets data:** Reads enabled `feedType == "RSS"` rows from Room `custom_feeds` (1 seeded default: Royal Road *Mother of Learning* `https://www.royalroad.com/fiction/syndication/21220`). Parses RSS 2.0 & Atom XML with Jsoup XML parser (60s in-memory TTL cache). Auto-normalizes pasted `royalroad.com/fiction/{id}` URLs to `/syndication/{id}`. If inline body is `< 220` words or contains truncation markers (`[…]`, `continue reading`, etc.), fetches the linked chapter page and runs `WebArticleExtractor`.
- **Live tests:**
  - Unit tests: No dedicated RSS unit test in `SourceParsersTest.kt` (only `WebArticleExtractor` noise pruning is tested).
  - Real phone (v1.3.0 Source Health): **Pass — `255 ms`**.
  - VM live probe (2026-12-29): RSS XML **Pass — `HTTP 200`**, 10 `<item>` entries returned.
- **What fails today:** Royal Road syndication feeds are rolling (only latest 10 chapters). When an item is truncated or scrolled off, fetching the linked webpage hits Cloudflare on Royal Road from datacenter IPs (`HTTP 403` / `BrowserCheckRequiredException`). If neither inline body nor webpage returns content, throws `IllegalStateException("Chapter content not present in RSS feed.")`.

### 10. OPDS Catalogs (`opds`)
- **File:** `app/src/main/java/com/deathknell/vellumnovel/data/sources/OpdsSource.kt`
- **How it gets data:** Reads enabled `feedType == "OPDS"` rows from Room `custom_feeds` with optional HTTP Basic Auth. Supports OPDS 1.2 Atom XML and OPDS 2.0 JSON. Downloads linked `.epub` files (verifies `PK` zip magic bytes) and unpacks via `EpubParser` in `LibraryRepository.downloadNovelOffline()`.
- **Live tests:**
  - Unit tests: `SourceParsersTest.opdsParsesOpds2JsonFeed` (JSON fixture, pass).
  - Real phone (v1.3.0 Source Health): **Pass (~494 ms)** — **note:** `healthCheckUrl` only pings `https://opds.io/` (marketing homepage), NOT an actual OPDS catalog!
  - VM live probe (2026-12-29): `https://opds.io/` returned `HTTP 200`. Public catalog test against `https://standardebooks.org/feeds/opds` returned **`HTTP 401: Unauthorized`** (Patrons Circle login required). Never tested end-to-end against a live Calibre/Kavita/Komga server.
- **What fails today:** Zero seeded OPDS feeds by default; no OPDS subsection traversal or pagination; non-EPUB entries fail to unpack cleanly and fall back to raw HTML text extraction.

### 11. Extensions — JSON Repos & `+ Custom` Sources (`ext_*`)
- **Files:** `data/extensions/ExtensionModels.kt`, `ExtensionRepoParser.kt`, `ExtensionManager.kt`, `DynamicJsonSource.kt`, `docs/extensions/index.json`
- **How it gets data:** Declarative JSON specs (`VellumExtensionSpec`) with CSS selectors for list/detail/chapter extraction, GET/POST search, custom headers, optional `chapterListUrl`, `reverseChapters`, `iconUrl`/`iconGlyph`, and `accentColor`. In `v1.4.0`, `DynamicJsonSource` adds placeholder image filtering, CSS `background-image` + lazy-load attrs (`data-ll-src`, `data-echo`, `data-bg`), OpenGraph/Schema.org metadata fallbacks, automatic chapter-link fallback, and `WebArticleExtractor` chapter-body fallback. `ExtensionManager.OFFICIAL_EXAMPLE_REPO_URL` points to `docs/extensions/index.json` (Standard Ebooks public-domain examples).
- **Live tests:**
  - Unit tests: `ExtensionEngineTest` (9 tests covering spec normalization, repo parsing, Tachiyomi/LNReader format detection, Madara/blog auto-detect, MockWebServer end-to-end browse/search/detail/chapter, backup round-trip, `HEAD -> GET` 403 Cloudflare classification, favicon/form/novel-page auto-detect, OpenGraph & chapter fallbacks — all pass).
  - Real phone (v1.3.1): User added custom sources (`LibRead`, `Novel Bin`) via `+ Custom`. Browse returned novel titles, **but** covers, authors, descriptions, tags, and chapters failed (fixed in v1.4.0 code; not yet re-tested on device).
  - VM live probe (2026-12-29) on `docs/extensions/index.json` + `standardebooks.org`: Repo JSON **Pass (`HTTP 200`, 3,103 bytes)**, Standard Ebooks browse **Pass (`HTTP 200`, 12 `schema:Book` items)**, detail **Pass (`HTTP 200`, `/text/single-page` found)**, chapter page **Pass (`HTTP 200`, 1.24 MB)** — **but selector bug found**: `<article>` does not exist on `/text/single-page` (it uses `<main>` with `<section>` children).
- **What fails today (exact error):**
  - Standard Ebooks example extension (`docs/extensions/index.json`): `"contentSelector": "article"` matches 0 nodes on `/text/single-page`, triggering fallback to `WebArticleExtractor`.
  - Sites behind Cloudflare Turnstile return `HTTP 403` -> `BrowserCheckRequiredException`.
  - JS-rendered SPAs or mismatched selectors return: `"Connected in Xms, but 0 items matched the list selector. Try another preset or adjust CSS selectors."`
  - On v1.3.1 real phone, custom sources built without Step 2 novel-page detection could fail to fetch covers (`Referer` hotlink block, fixed in v1.4.0 `VellumApplication.kt`) and chapters (mitigated in v1.4.0 `DynamicJsonSource.kt` + Step 2 `Detect Chapters`).

---

## 4. Known Bugs & Unfinished Work (with Repro Steps)

1. **`NovelDetailScreen` silently swallows `BrowserCheckRequiredException` on initial auto-sync**
   - **Where:** `NovelDetailScreen.kt:157-164`
   - **Repro:** Open a Scribble Hub or SpaceBattles novel from Discover (or Library) before passing browser verification. `LaunchedEffect` calls `container.libraryRepository.syncNovelDetails(novelId)` and discards the `Result.failure`. No error banner or `Verify in Browser` prompt appears until you manually tap the top-bar Refresh icon or Download button.

2. **Official Standard Ebooks example extension misses full chapter text (`<article>` vs `<main>`)**
   - **Where:** `docs/extensions/index.json:29,68` (`"contentSelector": "article"`)
   - **Repro:** Add the Official Examples repo (`Extensions -> Add Repo -> Example Repo`), install *Standard Ebooks*, open any ebook, and read `/text/single-page`. Because Standard Ebooks wraps prose in `<main><section>...</section></main>` with no `<article>` tag, `DynamicJsonSource` gets 0 matches and falls back to `WebArticleExtractor`, which returns only a subset/single section instead of the full book.

3. **Extension repo browsable catalogs vanish after cold app restart**
   - **Where:** `ExtensionManager.kt:24` (`_catalogByRepo` is in-memory `MutableStateFlow` only) & `DiscoverScreen.kt:278-323`
   - **Repro:** Add a JSON extension repo -> see its available extensions -> force-close the app -> reopen `Discover -> Extensions`. The repo row persists in Room (`extension_repos`), showing `sourceCount`, **but** the expandable list of uninstalled sources is empty until you tap Refresh.

4. **Missing Room `MIGRATION_1_2` / `MIGRATION_1_3` with `.fallbackToDestructiveMigration()`**
   - **Where:** `VellumDatabase.kt:95-96`
   - **Repro:** Install a `v1.0.0` build (Room v1, signed with the same key), save books, then upgrade directly to `v1.4.0` (Room v3). Because only `MIGRATION_2_3` exists, Room falls back to destructive migration and wipes the entire database. (Note: `v1.0.0` used an ephemeral debug key so most users had to clean-install `v1.1.0+` anyway, where Room v2 -> v3 migrates safely via `MIGRATION_2_3`.)

5. **`ExtensionIconAvatar` truncates 4-letter fallback labels (`"OPDS"` -> `"OPD"`)**
   - **Where:** `SharedComponents.kt:292` (`label.take(3).uppercase()`)
   - **Repro:** Open `Discover -> Sources` -> scroll to *Feeds & Catalogs*. The `OPDS` tile displays `OPD` inside its icon badge (also visible in `docs/screenshots/02_discover_hub.png`).

6. **Manual tracked-novel linking via Discover drops bookmarks, highlights & replace rules**
   - **Where:** `DiscoverScreen.kt:327-345` (`pendingLinkTargetNovelId`)
   - **Repro:** On a QuickNovel-imported `Tracked` novel with bookmarks/highlights/replace rules, tap *Search Open Sources* -> pick a matching web novel. `openNovelAndCache` copies progress/rating/notes and deletes the old tracked row, **without** calling `bookmarkDao().migrateNovelId`, `highlightDao().migrateNovelId`, or `replaceRuleDao().migrateNovelId` (unlike `SourceMigrationEngine` / `LibraryCleanupEngine`).

7. **Incoming `ACTION_SEND` / `vellumnovel://` deep links are ignored if already on `discover`**
   - **Where:** `VellumNavGraph.kt:120-131,162-168` and `DiscoverScreen.kt:278`
   - **Repro:** Leave VellumNovel open on the `Discover` tab -> share a novel URL from a browser or open `vellumnovel://add-repo?url=...`. Because `DiscoverScreen` reads pending URLs inside `LaunchedEffect(Unit)` instead of keying on `pendingSharedUrlTick`, the screen does not recompose the effect until you switch tabs and come back.

8. **`AudioStreamController` is dead / unwired code**
   - **Where:** `audio/AudioStreamController.kt`, `VellumApplication.kt:73`
   - **Repro:** Inspect references to `audioStreamController` across `app/src/main/java/`: it is created in `AppContainer` and never invoked by any screen.

9. **Automatic background update checks (`WorkManager`) not implemented**
   - **Where:** `app/build.gradle.kts:137` (`work-runtime-ktx:2.10.0`)
   - **Repro:** Check `app/src/main/java/` for `Worker` / `CoroutineWorker`: none exist. Chapter updates only run manually from `Updates -> Refresh / Check Now`.

10. **`LibraryBackupManager` backup JSON is incomplete for full device transfer**
    - **Where:** `LibraryBackupManager.kt:43-64`
    - **Repro:** Export a backup via `Settings -> Backup`, uninstall, reinstall, and restore. Novels, chapters (with `rawContent > 40_000` chars stripped while keeping `cleanedContent`), categories, bookmarks, highlights, replace rules, custom feeds, extension repos, and installed extensions restore — **but** `reading_sessions` (streak/stats), `PreferencesStore` (theme/reader settings), `import_ledger`, and local cover files (`filesDir/covers/*.jpg`) are lost.

11. **Reader volume-key paging can lose focus after closing a modal sheet**
    - **Where:** `ReaderScreen.kt:617-646`
    - **Repro:** Open a chapter -> open `Aa` or `Contents` sheet -> close it -> press hardware Volume Up/Down. Because key handling uses Compose `.onKeyEvent` tied to `focusRequester.requestFocus()` called only in `LaunchedEffect(Unit)`, focus can be stolen by the sheet and not returned, adjusting media volume instead of paging.

12. **OPDS lacks subsection traversal, pagination & real server health checks**
    - **Where:** `OpdsSource.kt:32,38-63`
    - **Repro:** Connect a Calibre/Kavita/Komga root OPDS URL whose entries are navigation subsections rather than direct EPUB acquisition links. `OpdsSource` only parses top-level entries from the single configured URL without following `rel="subsection"` or `rel="next"`. Health check only pings `https://opds.io/`.

13. **Single-page caps on SpaceBattles threadmarks, Inkitt reviews & Wattpad comments**
    - **Where:** `SpaceBattlesSource.kt:206-222`, `InkittSource.kt:79`, `WattpadSource.kt:77-85`
    - **Repro:** Open a SpaceBattles thread with >1 page of threadmarks (later chapters missing), or tap *Load More* on Inkitt reviews / Wattpad comments (stops after page 1).

14. **Real-phone verification still pending for `v1.4.0`**
    - **Repro:** Install `VellumNovel-v1.4.0.apk` on the Infinix HOT 40i and verify: (a) tapping `Edit` on existing `LibRead`/`Novel Bin` custom sources + Step 2 `Detect Chapters` loads covers/authors/chapters, (b) `ExtensionIconAvatar` renders favicons/glyphs cleanly, (c) `Auto-Fix` 3 tabs and `Discover` 3 sections fit well at 360dp, (d) `QuickGuideSheet` opens cleanly, (e) 250-EPUB bulk import + Reader live preview + hold-to-scroll + TTS behave smoothly on hardware.

---

## 5. Why the Android CI Run for 1.3.1 Failed & What Fixed It

- **Failing run:** `Android CI` run [`52499692456`](https://github.com/DeathKnell837/VellumNovel/actions/runs/52499692456) on commit `fcebaeb` (`v1.3.1`, 2026-12-29 10:19 UTC), step **`Run Unit Tests`** (`./gradlew testDebugUnitTest`).
- **Exact error from CI log:**
  ```text
  ReadmeScreenshotCaptureTest > captureAllReadmeScreenshots FAILED
      java.lang.AssertionError at MavenArtifactFetcher.java:129
          Caused by: java.util.concurrent.ExecutionException at AbstractFuture.java:596
              Caused by: java.io.IOException at HttpURLConnection.java:2059
  40 tests completed, 1 failed
  > Task :app:testDebugUnitTest FAILED
  ```
- **Root cause:** `ReadmeScreenshotCaptureTest` is the only `@RunWith(RobolectricTestRunner::class)` test in the repo (`@Config(sdk = [33])`). Even though the test method started with `Assume.assumeTrue(System.getProperty("vellum.captureScreenshots") == "true")`, JUnit initializes `RobolectricTestRunner` **before** executing the `@Test` body. That forced Robolectric's `MavenArtifactFetcher` to download the uncached ~150 MB Android 13 SDK jar from Maven Central over `HttpURLConnection` on every CI run (because `~/.m2` is not cached by `gradle/actions/setup-gradle@v4`). Whenever Maven Central rate-limited or dropped the connection, CI failed on a test that was supposed to be skipped. *(The same Maven Central flakiness also hit an earlier `Android CI` run `52440521394` with `HTTP 429 Too Many Requests` on `nativeruntime-dist-compat-1.0.16.jar` and attempt 1 of `v1.3.1` `Release APK` run `52499693876`.)*
- **What fixed it:**
  1. **On `v1.3.1`:** `Release APK` run `52499693876` was re-run with `gh run rerun --failed` and passed on attempt 2. (`Android CI` run `52499692456` on `fcebaeb` remained red because it wasn't re-run.) On `v1.4.0` (`82e0204`), `Android CI` run `52505094173` passed when Maven Central responded normally.
  2. **Permanent fix (applied in this handover commit):** Updated `app/build.gradle.kts` `testOptions.unitTests.all` to exclude `**/ReadmeScreenshotCaptureTest*` whenever `-Dvellum.captureScreenshots=true` is not passed. Default `./gradlew testDebugUnitTest` runs now execute only the **41 fast pure-JVM tests** with zero Robolectric initialization or Maven Central SDK downloads, while screenshot generation still works with `-Dvellum.captureScreenshots=true`.

---

## 6. Storage Architecture & Safe-Update Checklist

### Where Everything Lives

1. **Room SQLite Database (`vellum_novel.db`, WAL mode, `version = 3`)**
   - Exported schemas: `app/schemas/com.deathknell.vellumnovel.data.local.VellumDatabase/{1,2,3}.json`
   - Defined in `data/local/VellumDatabase.kt` & `data/local/Entities.kt` (13 tables):
     - `novels` — primary metadata, `inLibrary`, `categoryId`, `lastReadChapterIndex`, `lastReadParagraphIndex`, `lastReadAt`, `contentHash` (SHA-256), `localCoverPath`, `coverUrl`, `userNotes`, `rating`, `totalChapters`, `downloadedChapters`. Unique index on `(sourceId, externalId)`.
     - `chapters` — per-chapter `rawContent` & `cleanedContent` (both online downloads and imported local EPUB/FB2/TXT chapters live directly in SQLite), `isDownloaded`, `isRead`, `wordCount`, `autoFixCount`. Unique index on `(novelId, chapterIndex)`.
     - `categories` — 5 seeded system shelves (`1=Reading`, `2=Plan to Read`, `3=Completed`, `4=On Hold`, `5=Dropped`) + custom user shelves.
     - `bookmarks` — saved chapter/paragraph positions + excerpts.
     - `highlights` — saved quotes, notes & color hex.
     - `replace_rules` — global (`novelId = NULL`) or per-novel plain/regex replacement rules (3 disabled starter rules seeded).
     - `reading_sessions` — daily duration, words read, chapters completed (powers reading streak).
     - `custom_feeds` — OPDS & RSS feed URLs + optional Basic Auth credentials (1 seeded default: Royal Road *Mother of Learning* RSS).
     - `extension_repos` — added JSON repo URLs & sync status (added in `MIGRATION_2_3`).
     - `installed_extensions` — installed custom sources with full `VellumExtensionSpec` JSON in `specJson` (added in `MIGRATION_2_3`).
     - `source_health` — per-source status (`HEALTHY`, `SLOW`, `DEGRADED`, `UNKNOWN`), latency, counts, last error.
     - `dictionary_cache` — cached `api.dictionaryapi.dev` definitions.
     - `import_ledger` — canonical file fingerprints + SHA-256 + status for resumable bulk imports.

2. **Preferences DataStore (`filesDir/datastore/vellum_prefs.preferences_pb`)**
   - Managed by `PreferencesStore.kt`: theme mode, dynamic color, cover aura, library layout, reader font/size/line-height/paragraph-gap/margin/align, scroll vs paged mode, hold-to-scroll, bionic reading, volume-key paging, keep-screen-on, auto-scroll speed, reader theme override, 8 Auto-Fix toggles, TTS speed/pitch/voice.

3. **App-Private Disk Directories** (`res/xml/file_paths.xml`)
   - **Persistent:** `filesDir/covers/<novelId>.jpg` (referenced by `NovelEntity.localCoverPath`; **NOT** deleted by `clearCaches()`).
   - **Clearable caches:** `cacheDir/coil_cover_cache/` (80 MB Coil cover disk cache), `cacheDir/exports/` (temporary exported EPUBs), `cacheDir/posters/` (generated share cards), `cacheDir/import_tmp/` (SAF staging temp files).

4. **Android WebView `CookieManager`**
   - Shared between `SourceBrowserDialog` and `ResilientHttpClient.webViewBackedCookieJar` for Cloudflare/session verification cookies. Cleared only via `Settings -> Clear Browser Cookies`.

5. **External Storage & Backups**
   - User's original EPUB/FB2/TXT files in `/storage/emulated/0/Download/Epub/` (and `Download/`, `Documents/`, `QuickNovel/`, `LNReader/`, `Books/`, etc.) are read-only during import via `DirectStorageScanner` (`MANAGE_EXTERNAL_STORAGE`) or SAF. Original files are **never deleted** unless the user explicitly selects and confirms deletion in `Auto-Fix -> Cleanup`.
   - Manual JSON backups exported via SAF (`vellumnovel-backup-YYYY-MM-DD.json`) by `LibraryBackupManager` include: `novels`, `chapters` (drops `rawContent` > 40,000 chars while keeping `cleanedContent`), `categories`, `bookmarks`, `highlights`, `replaceRules`, `customFeeds`, `extensionRepos`, `installedExtensions`. They **omit** `reading_sessions`, `PreferencesStore`, `import_ledger`, and `filesDir/covers/`.
   - QuickNovel / NeoQN migration imports `QN_Backup_*.txt` / `neoQN_Backup_*.json` via `QuickNovelBackupParser`.

### What Every Future Update MUST Keep So Saved Books Stay Safe

1. **Same `applicationId`:** Always `com.deathknell.vellumnovel`.
2. **Same release signing keystore:** Certificate SHA-256 must stay `e929d0932a4b4873aa20eedbf80e64f31b6fe026b27b1c33b92347b0821aa451`. Signing with any different key triggers Android `"App not installed as package conflicts with an existing package"` and forces an uninstall (wiping all saved books).
3. **Strictly higher `versionCode`:** Next release must use `versionCode = 7` or higher (`v1.4.0` is `versionCode = 6`).
4. **Explicit Room migrations:** `VellumDatabase` still enables `.fallbackToDestructiveMigration()`. If you bump Room `version` above `3`, you **must** add `MIGRATION_3_4` (and `MIGRATION_1_2` if ever supporting direct v1.0.0 upgrades). Whenever possible for extensions, store new fields inside `VellumExtensionSpec` JSON with default values (as `v1.4.0` did for `iconUrl`/`iconGlyph`) to keep Room at `version = 3`.
5. **Preserve `filesDir/covers/` and never delete it inside `clearCaches()`.**
6. **Preserve `NovelEntity.id` prefixes** (`sh_`, `rr_`, `wn_`, `tp_`, `ao3_`, `sb_`, `ink_`, `wp_`, `rss_serial_`, `opds_`, `local_`, `ext_`) and `(sourceId, externalId)` uniqueness so chapters, bookmarks, highlights, and replace rules remain linked.

---

## 7. Screenshots, Tests & Signed Release Pipeline

### Generating README Screenshots
Headless Compose rendering via Robolectric 4.14.1 (`@GraphicsMode(NATIVE)`, `@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi")`, `drawToBitmap`) writes all 9 PNGs to `docs/screenshots/01_library.png` … `09_extensions_hub.png`:

```bash
./gradlew testDebugUnitTest -Dvellum.captureScreenshots=true \
  --tests "com.deathknell.vellumnovel.ReadmeScreenshotCaptureTest" --no-daemon
```

### Running Unit Tests & Lint
Normal unit tests exclude `ReadmeScreenshotCaptureTest` (fast, offline-safe, **41 tests across 10 classes**):

```bash
./gradlew testDebugUnitTest --no-daemon
./gradlew lintDebug --no-daemon
```

> **Build pitfall:** Never run `assembleDebug` and `assembleRelease` in parallel in the same workspace — Room KSP tasks can race.

Test suite inventory (`app/src/test/java/com/deathknell/vellumnovel/`):
- `AutoFixEngineTest.kt` (5 tests) — mojibake, zero-width, boilerplate, typography, URL/abbreviation safety, regex rules, HTML extraction, LitRPG bracket/table preservation
- `ChapterAutoSplitterTest.kt` (2 tests) — heading/prologue detection & balanced splitting of long flat TXT
- `DirectStorageScannerTest.kt` (2 tests) — `Download/Epub/` & backup discovery, nested book counting
- `EpubRoundTripTest.kt` (2 tests) — EPUB 3 export/re-import round-trip & malformed EPUB auto-heal
- `ExtensionEngineTest.kt` (9 tests) — spec normalization, repo parsing, Tachiyomi/LNReader detection, auto-detect (Madara/blog/favicon/form/novel page), MockWebServer `DynamicJsonSource` + OpenGraph/chapter fallbacks, backup round-trip, `HEAD -> GET` 403 Cloudflare detection
- `LibraryBackupManagerTest.kt` (1 test) — snapshot JSON encode/decode round-trip
- `LibraryCleanupEngineTest.kt` (2 tests) — duplicate novel detection (SHA-256 & normalized title), duplicate download files & already-read files
- `QuickNovelMigrationTest.kt` (5 tests) — backup sniffing, QuickNovel 3.9 BitSet/slash-title parsing, NeoQN triple-encoded parsing, title matching, zip path-traversal protection
- `SourceMigrationTest.kt` (2 tests) — QuickNovel source ID mapping & strict `>=` chapter count guard
- `SourceParsersTest.kt` (11 tests) — Scribble Hub, Royal Road, Wattpad, WebArticleExtractor, Inkitt, OPDS 2.0, WebNovel, Tapas, AO3, SpaceBattles
- `ReadmeScreenshotCaptureTest.kt` (1 Robolectric test, excluded unless `-Dvellum.captureScreenshots=true`)

### CI Workflows & Signed Release Build
- **`.github/workflows/android-ci.yml`** (`push` / `pull_request` on `main`): runs `./gradlew testDebugUnitTest`, `./gradlew assembleDebug`, uploads `VellumNovel-debug-apk` artifact. *(Note: GitHub Actions emits deprecation warnings for Node 20 actions `checkout@v4`, `setup-java@v4`, `setup-gradle@v4`, `upload-artifact@v4`.)*
- **`.github/workflows/release.yml`** (`push` tag `v*`, or `workflow_dispatch` with `tag` input):
  1. Runs `./gradlew testDebugUnitTest --no-daemon` and `./gradlew assembleDebug --no-daemon`
  2. Base64-decodes release keystore to `$RUNNER_TEMP/vellumnovel-release.jks`
  3. Runs `./gradlew assembleRelease --no-daemon`
  4. Verifies with `apksigner` that the certificate is **not** `CN=Android Debug`
  5. Writes `SHA256SUMS.txt` and uploads `VellumNovel-<tag>.apk`, `VellumNovel-<tag>-debug.apk`, and `SHA256SUMS.txt` to the GitHub Release

**Required GitHub Actions Secrets (names only — no values stored in repo):**
- `VELLUM_KEYSTORE_BASE64`
- `VELLUM_STORE_PASSWORD`
- `VELLUM_KEY_ALIAS`
- `VELLUM_KEY_PASSWORD`
*(Plus the built-in `GITHUB_TOKEN` provided automatically with `contents: write`.)*

**Local signed release verification commands:**
```bash
# Export VELLUM_KEYSTORE_PATH, VELLUM_STORE_PASSWORD, VELLUM_KEY_ALIAS, VELLUM_KEY_PASSWORD first
./gradlew assembleRelease --no-daemon
apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
# Expect SHA-256: e929d0932a4b4873aa20eedbf80e64f31b6fe026b27b1c33b92347b0821aa451
apkanalyzer apk summary app/build/outputs/apk/release/app-release.apk
# Expect: com.deathknell.vellumnovel	6	1.4.0
```

> **Note:** On the remote VM, `gh release upload` / uploading assets directly hits a proxy 401 on `uploads.github.com`. Standard release workflow: push `main`, run `gh release create vX.Y.Z --target main ...` (no local assets), and let `.github/workflows/release.yml` build, sign, and attach the APKs + `SHA256SUMS.txt`.

---

## 8. Complete User Request Log (Verbatim)

| # | User Request (Verbatim) | Status | Notes |
|---|---|---|---|
| 1 | `Btw can u build an app that you scan people face u can get their like in Facebook linked and other sites` | Still open | Declined / pivoted to VellumNovel (privacy/doxxing concern; not part of this app). |
| 2 | `What about an app like quicknovel` | Done | Built VellumNovel (`com.deathknell.vellumnovel`). |
| 3 | `I mean a better version with better UI with better sources with auto fix and fill the plan more brainstorm till your usage used up apk it after send it to me u can create repository in my GitHub` | Done | Created `DeathKnell837/VellumNovel`, Material 3 UI, Auto-Fix engine, signed APK releases `v1.0.0`–`v1.4.0`. |
| 4 | `Use all available resources you have even u can research everything about related to it too` | Done | Researched QuickNovel, LNReader, Tachiyomi, and web-novel APIs/UI patterns. |
| 5 | `/grill-me the UI and UX u must research and grill urself and research if there is slightest wrong ness fix and improve` | Done | Iterative 360dp Material 3 polish, contrast badges, insets, and scroll-lock fixes. |
| 6 | `Also it should have a feature to migrate my books I have a lot of novels I read I mean tons in the quicknovel app u can't see it all` | Done | Implemented `QuickNovelBackupParser`, `DirectStorageScanner`, `BulkImportCoordinator`, `MigrationReconciler` (real-phone 250-EPUB run still unconfirmed). |
| 7 | `U can see my screen size here make it easier for u` | Done | Tuned layouts and screenshots to Infinix HOT 40i `720×1612` (`360×806dp`). |
| 8 | `The importation should be all not one by one wtfits so many u know` | Done | Added 1-tap `Auto-Scan Phone & Import All` batch importer. |
| 9 | `And man what are these loauesy sources full of shitty novels u should research sources like in quicknovels and remove those shitty sources especially use sceibblehuh` | Done | Removed weak catalog defaults; built Scribble Hub, Royal Road, WebNovel Free, Tapas Free, AO3, SpaceBattles/SV, Inkitt, Wattpad Free (copyrighted/pirate sites excluded by policy). |
| 10 | `All novels results should have their tags and reviews and others features that is useful should be in the all` | Still open | Tags, stats, and reviews are implemented where supported (Scribble Hub, Royal Road, AO3, Inkitt, Wattpad), but WebNovel, Tapas, SpaceBattles, RSS, and OPDS still lack reviews. |
| 11 | `Nevermind I saw the features for multiple or bulk import of migration sorry` | Done | Acknowledged. |
| 12 | `Yea research all sources popular one we are using and the best ones being used similar to apps like quicknovel and research for users too make sure to research everything cover this app of ours use 10subagnets` | Done | Launched research subagents; results informed v1.2.0 source set & UI upgrades. |
| 13 | `Auto fix should cover everything including removing duplicates and deleting already read novels in the download folder` | Done | Implemented `LibraryCleanupEngine` (`Auto-Fix -> Cleanup`); unit-tested, real-phone confirmation pending. |
| 14 | `Continue and I also want the default style tof the texts should be like what I'm reading how small and font and space  of it so I won't get confused and it's scroll reading default also when I change settings I should be able to see texts realtime so I can see how it looks not closing the tab again and again also it should be tap to show menus and if it's tap to hold in scrolling the novel` | Done | Set default to Clean Sans 14sp / 1.42x line height / Scroll Mode, live translucent `ReaderAppearancePanel`, tap HUD, press-and-hold auto-scroll. |
| 15 | `U didn't research like I say to use many as subagents? This why I hate Gemini keep forgetting conversation and do no follow exactly what I asked` | Done | Addressed in follow-up source research waves (note: earlier 10-subagent wave hit quota errors on some agents). |
| 16 | `Man yoiu are compacting u might forget many things again careful including this one` | Done | Captured requirements across compactions; this handover document records everything durably in git. |
| 17 | `Add screenshots for the UI and features in readme` | Done | Added 9 Compose screenshots in `docs/screenshots/` and embedded them in `README.md`. |
| 18 | `Make sure it updated the existing one because it just says the version conflicts` | Done | Created persistent release keystore (SHA-256 `e929d093…`), wired GitHub Actions secrets, enforced in-place updates for `v1.1.0`–`v1.4.0`. |
| 19 | `I'm where are the other sources like libread and novelbin? Man didn't I say make as many subagents I mean it in researching about that like 10 at minimum for sources for webnovels` | Still open | Cannot legally bundle/hardcode unlicensed aggregator sites (`LibRead`, `NovelBin`) as built-in sources; instead shipped the Tachiyomi-style JSON extension system & `+ Custom` builder so the user can add their own sources. |
| 20 | `Man u didn't fix it` | Done | Fixed package-conflict signing mismatch permanently in `v1.1.0`+; confirmed user installed `v1.3.0`/`v1.3.1`. |
| 21 | `Can u just get quicknovel sources on their GitHub and put it in my app like migrating all things in quicknovel to mine` | Still open | Built-in migration imports QuickNovel backups/EPUBs and supports legal sources + custom JSON extensions; unlicensed pirate/aggregator scrapers from QuickNovel's repo were not bundled. |
| 22 | `Can u make it that easy to add sources ok my own like tachiyomi` | Done | Shipped JSON Extension Repos, `vellumnovel://add-repo` / `add-source` deep links, JSON paste/file import, and 3-step `+ Custom` builder (`v1.3.0` & `v1.4.0`). |
| 23 | `Also where can I get custom sources for novels` | Done | Explained official example repo (`docs/extensions/index.json`), JSON spec docs (`docs/extensions/README.md`), and legitimate public-domain/web-serial options (pirate repos not recommended). |
| 24 | `My` *(attached v1.3.0 Source Health screenshot showing Scribble Hub & SpaceBattles HTTP 403 and broken `->` arrow glyph)* | Done | Fixed in `v1.3.1` (WebView UA sync, `HEAD -> GET` fallback, inline `Verify` button, plain ASCII `->`). Real-phone re-test of Scribble Hub/SpaceBattles verification still pending. |
| 25 | `Can u organize all things sfor best User Experience and has instructions like I tried addings things and it doesn't work also make things  easier` | Done | Shipped in `v1.4.0`: 3-section Discover, 3-tab Auto-Fix (`Cleanup`/`Text Fix`/`Sources`), `QuickGuideSheet`, 3-step `+ Custom` builder with Step 2 chapter detector, Coil `Referer` + OpenGraph/chapter fallbacks. Real-phone re-test pending. |
| 26 | `Also add proper icons and designs for the extensions` | Done | Shipped `ExtensionIconAvatar` (auto-fetched favicons, 7 glyph styles, custom colors, brighter dark-mode tiles) in `v1.4.0`. Minor `OPDS` -> `OPD` truncation noted in Section 4. |
| 27 | `/goal Write a complete handover for VellumNovel so another developer can continue from here.` | Done | This document (`docs/HANDOVER.md`) + permanent `Android CI` Robolectric flake fix in `app/build.gradle.kts`. |
