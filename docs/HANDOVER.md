# VellumNovel: map for the next developer

Written for 2.4.1 (`versionCode` 13). It says where things are and why they are that way. For what the app does, read the [README](../README.md).

## In short

- Kotlin, Jetpack Compose with Material 3, Room, DataStore, WorkManager, OkHttp, jsoup, Coil. `minSdk` 26, `targetSdk` 35, JVM 17. Versions are in `app/build.gradle.kts`.
- One activity, one navigation graph, no view models and no injection library. `AppContainer` in `VellumApplication.kt` builds every long-lived object once. Screens get the container and read flows.
- Work that must outlive a screen runs in `container.appScope`. Work that must outlive the app runs in WorkManager.
- It is made for a slow phone with a 720 x 1612 screen (360 x 806 dp) and a library of 200 to 500 books, some with 1500 chapters. Check every change against that.
- All code is under `app/src/main/java/com/deathknell/vellumnovel/`. Paths below start there.

## Screens

Four tabs, then the pages the More tab opens. Routes are in `ui/navigation/Routes.kt`, the graph is in `VellumNavGraph.kt`.

| Page | File | What it is for |
| --- | --- | --- |
| Library | `ui/screens/LibraryScreen.kt`, `LibrarySheets.kt`, `LibraryModel.kt` | Continue reading, search, shelves, sorting, filters, picking several books |
| Discover | `ui/screens/DiscoverScreen.kt`, `ui/screens/discover/` | Finding novels, judged by the taste settings |
| Recent | `ui/screens/RecentScreen.kt`, `RecentModel.kt` | Reading history and new chapters |
| More | `ui/screens/more/MoreScreen.kt`, `MoreLines.kt` | List of the pages below, each with how it stands now |
| A novel | `ui/screens/NovelDetailScreen.kt`, `ui/screens/novel/` | Details, chapters, reviews, moving to another source |
| Reader | `ui/screens/ReaderScreen.kt`, `ui/screens/reader/` | `ReaderState.kt` holds the state, `TextLook.kt` measures text, `ReaderGestures.kt` reads touches |
| Add books | `ui/components/BulkImportSheet.kt` | A sheet, opened from Library, Discover and More |

Pages in `ui/screens/more/`:

| Page | File |
| --- | --- |
| NSFW sorting and its review list | `ContentScreen.kt`, `ContentReviewScreen.kt` |
| NSFW categories | `NsfwKindsScreen.kt`, and `KindSheets.kt` in the folder above |
| Clean up | `CleanupScreen.kt` |
| Backup | `BackupScreen.kt` |
| My taste, already read | `TasteScreen.kt`, `AlreadyReadScreen.kt` |
| Sources | `SourcesScreen.kt`, `SourceSheets.kt`, `SourceStatus.kt` |
| A list of plugins | `PluginScreens.kt` |
| Testing and adding many plugins | `AddPluginsScreen.kt` |
| All added plugins | `MyPluginsScreen.kt` |
| New chapter checks | `UpdateChecksScreen.kt` |
| Reading settings | `ReadingSettingsScreen.kt`, the same settings as the reader's own panel in `reader/TextPanel.kt` |
| Text fixes | `TextFixesScreen.kt`, `WordChange.kt` |
| Reading stats | `StatsScreen.kt`, sums in `data/local/ReadingStats.kt` |
| Appearance | `AppearanceScreen.kt` |
| Storage | `StorageScreen.kt` |
| Help, About | `HelpScreen.kt`, `AboutScreen.kt` |

Shared pieces are in `ui/components/Kit.kt` (headers, cards, rows, buttons, sheets, dialogs). Use them before drawing something new. `LocalContentLook` tells covers which books are NSFW and whether to blur or hide them.

House rules for screens: 20 dp margins, 48 dp or more to tap, no text under 12 sp, one filled button a screen, plain words, no raw error messages, and every step that destroys something asks first and says what goes and what stays.

## Data

Room database, version 5, in `data/local/` (`Entities.kt`, `Daos.kt`, `VellumDatabase.kt`).

| Table | Holds |
| --- | --- |
| `novels` | Every book and online novel. `inLibrary` says if it is in the library. The place is `lastReadChapterIndex` and `lastReadParagraphIndex` |
| `chapters` | `rawContent` is the original text and is never changed. `cleanedContent` is a fixed copy for search and lengths |
| `categories` | Shelves. Ids 1 to 5 are the built-in ones, see `Shelves.kt` |
| `bookmarks`, `highlights` | With their notes |
| `replace_rules` | The reader's word changes. No `novelId` means every book |
| `content_ratings` | NSFW answers. `detected` is the app's, `userChoice` is the reader's and always wins |
| `nsfw_kinds`, `nsfw_kind_marks` | The reader's NSFW categories, and which book is in which |
| `read_titles` | Novels already read elsewhere, so Discover leaves them out |
| `chapter_updates` | Chapters found after a novel was saved |
| `reading_sessions` | Seconds, words and chapters, by day and book |
| `custom_feeds`, `extension_repos`, `installed_extensions`, `source_health` | Feeds and sources the reader added, and how each source did last |
| `import_ledger` | Which files were added already |
| `dictionary_cache` | Word meanings that were looked up |

Rules:
- A new table or column needs a real migration and a higher version. There is no destructive fallback, on purpose: a missing migration has to fail in a test and not wipe a library.
- Never load chapter text for a list. Use `ChapterDao.observeChapterRows` or `getChapterRowsOnce`. `observeChapters` and `getChaptersOnce` read a whole book into memory.
- Saving a novel again must not touch progress or ratings. That is why ratings have their own table and progress its own update query.

Settings are in DataStore (`PreferencesStore.kt`). `runOnce(name)` is for a repair that should happen a single time. `data/reader/ReaderMemory.kt` keeps small reader things in shared preferences: the exact letter each book was left at, brightness, the status line.

## How the main parts work

**Adding books.** `data/migration/` finds files (`DirectStorageScanner`, `SafFolderScanner`) and runs the queue (`BulkImportCoordinator`). `data/engine/LocalBookImporter.kt` hashes a file, reads it (`EpubParser` and others), fixes the text and saves it. The same file is never added twice, and the same book under other bytes is recognised by title, author and chapters.

**Text fixes.** `data/engine/AutoFixEngine.kt` runs each time a chapter opens: page to text (`ChapterHtml`), broken letters (`BrokenLetters`), site lines (`SiteLines`), repeated title, cut lines (`ParagraphBuilder`), punctuation, word changes (`WordSwaps`). It starts from `rawContent`, so switching a fix off shows the original again. Each step would sooner leave a flaw than touch the story. The test file is full of text it must leave alone; add to it before changing a rule. `LibraryTextFixer` writes the fixed copy for all books at once, and with the fixes off it puts the original back.

**NSFW sorting.** `data/content/`. See [content-sorting.md](content-sorting.md) for how it decides and how well it does.

**Sources.** `data/sources/SourceRegistry.kt` knows Royal Road, Scribble Hub, WebNovel, story feeds, book catalogs and the sources the reader added (`data/extensions/`, ids start with `ext_`). Sources that older versions had are listed in `SourceNames.RETIRED`: their saved chapters still open, nothing new is fetched. `data/network/ResilientHttpClient.kt` spaces requests out and keeps cookies. `PlainError.kt` turns every failure into words a reader understands.

**When a source counts as working.** `SourceTrial.kt` tries the list, a novel's page, its chapter list and the text of one chapter, and says in plain words which part failed. "Works" is never shown for less. A site that only tracks chapters says so. `LiveSitesCheck` in the tests does the same with the real sites, by hand: `./gradlew :app:testDebugUnitTest -Dvellum.live=true --tests '*LiveSitesCheck*'`.

**Rules of the newer sites.** Read a site's rules before adding it, and keep to these:

- Author sites (`AuthorSitesSource.kt`) are one list. A new story is one entry. Worm and Pale are left out because their author asks people not to share scrapers.
- Project Gutenberg (`GutenbergSource.kt`) is finished but off while `CONTACT` is empty. Its terms want an address where the app's makers can be reached. It expects to end this feed in 2027.
- `ASKED_GAPS_MS` in the web client holds the pause a site wants between requests.

**Plugins of other apps.** `data/plugins/`, ids start with `ext_js_`. `PluginManager` is the one way in: lists by link, adding, updating, removing, and the sources they become. `PluginBox` runs each plugin in a QuickJS runtime of its own, with limits on memory, time and stack. The script has one door to the app, and every rule is enforced on the Kotlin side of it. Keep these:

- `PluginNetwork.kt` and `PublicAddresses.kt`: public web addresses only, checked again after each redirect. The reader's cookies go only to the plugin's own site.
- `PluginPictures.kt`: covers of plugins are marked behind a `#` in their address and load without cookies.
- An update comes only from the list the plugin came from. Another site or another list asks the reader first.
- LNReader's list is built in (`PluginManager.OWN_LIST`) and can't be removed. The app comes with none of its plugins. Test only with made-up plugins or with sites whose writers publish there themselves.
- `PluginTests` tries many plugins before any is added: three at a time, each site at the usual pace, no going round a human check. Results are kept in `added_plugins/tests.json`, and the code that passed is kept too, so adding uses exactly what was tested.
- Only four resting plugin engines stay in memory (`PluginLibs.rests`), and a search asks at most five plugins at the same time.
- Pins (`Pins` in `SourceRegistry.kt`) order the sources. With "Pinned sources only" they also limit search, lists and moving a book, unless no pinned source fits, because an empty page helps nobody.
- `ResultsState.round`, `loading` and `asking` say how far the sites are; `ui/screens/discover/SiteProgress.kt` shows it. The strip keeps its height, because rows must not move while sites answer.
- For the same reason `DiscoverPicker` gets the ids of the rows on the screen (`seen`) and puts new ones below them. When every site answered and the reader is still at the top, the list is sorted afresh.
- "Never show" counts in searches too. Lists often come without tags, so `SeenTags` also uses the tags of every novel page the reader opened, by id, and by title for rows without tags.
- Files are in `filesDir/added_plugins`, not in the database, and not in backups.
- The helpers that plugins expect are built in `tools/plugin-libs` into `assets/plugin-libs`. The module `:jsengine` exists because Kotlin 2.0 can't read the engine's library; `SpillingKt` can go once the app is on Kotlin 2.2 or later.

Not done: pages for a plugin's own settings and filters (`PluginSource.settings`, `filters`), and plugins that need a web page of their own. `PluginLiveCheck` tries real plugins by hand, and `PluginOnPhoneTest` does it on Android.

**A site's check for humans.** The client recognises it and stops. The reader opens the site in `SourceBrowserDialog` and passes the check by hand, then the app goes on with the same cookies. Some sites let that page in but still turn plain requests away. For those `OpenedSites.kt` reads through an unseen page of the site, only after the reader opened it, and it stops at once when a check shows up. `ci/web-page.sh` tries this on a real Android: put `[web page]` in the commit message. Keep it that way: no solving, no tricks, no retries against it.

**Moving many novels.** `data/migration/BulkMover.kt` finds a source for every novel without one (More, Change source). It also moves all books or the ones selected in Library (`MoveScope`): to a source the reader picked, or by itself only to one with more chapters. It works on three novels at a time, asks the sites in groups of five and stops at the first sure match: same title, no other author, at least as many chapters as are known. A site that wants its check or fails three times is left out of the run. Everything unsure is listed for the reader. `SourceMigrationEngine.moveTo` does the move, all or nothing.

**Deleting books with their files.** `data/work/BookDeleter.kt`: looks first, shows what it found, deletes only after a yes. A file counts only when it was imported as that book (place, size and date, or the same SHA-256) and belongs to no book that stays.

**Notifications.** `ChapterChecks` tells about new chapters. `data/work/WorkAlerts.kt` tells about downloads and moves, and its `WorkService` keeps the app alive meanwhile.

**Updates of the app itself.** `data/work/AppUpdates.kt` asks GitHub's page of the latest release when the app comes to the front, at most every 6 hours. On Wi-Fi it also gets the APK. It checks the size, GitHub's fingerprint, the app id and the version, and `PackageInstaller` does the rest. Android itself refuses a file with another signature. So a release must keep an asset that ends in `.apk`, a tag such as `v2.3.0` and a higher `versionCode`. The text of the release is shown in the app, so write a few plain lines there. The test app and debug builds don't look. `ci/app-update.sh` tries a whole update on an emulator: put `[app update]` in the commit message.

**Read aloud.** `audio/`. `ReadAloudService` is a media service, so it goes on with the screen off.

## Background work

| What | Where | When |
| --- | --- | --- |
| New chapter checks | `data/work/ChapterChecks.kt` | As often as the reader chose, off at first |
| Weekly backup | `data/work/BackupRunner.kt` | When switched on. Keeps the last 3 of its own files and never touches others |
| NSFW sorting | `ContentRatingRepository` | After books were added, while the app runs. Each answer is saved at once |
| Fixing all books | `LibraryTextFixer` | When asked, while the app runs. Can be stopped at any point |
| Downloads | `data/repository/DownloadQueue.kt` | One queue, while the app runs |

`data/work/WorkPlans.kt` decides what to schedule without needing Android, so it can be tested. `CareState` remembers when the last backup and check were.

## The backup file

A zip, version 2, written and read one chapter at a time (`data/engine/BackupArchive.kt`):

| File in the zip | Holds |
| --- | --- |
| `manifest.json` | Format name, version, date, counts, whether book text is in it |
| `settings.json` | Every setting, name and value |
| `shelves.jsonl`, `books.jsonl` | One a line |
| `chapters/00001.jsonl` and on | The chapters of one book, one a line |
| `covers/` | Covers that came with books |
| `marks.jsonl` | Bookmarks, highlights, word changes, NSFW answers and categories, already read, reading time, feeds and own sources |
| `end.json` | Counts. If it is missing the file was cut short, and the app says so |

`OldBackupReader.kt` still reads the single-file backups of 1.x. `LibraryRestorer.kt` can add a backup to the library or replace it. Passwords of feeds are left out. When you add a table or a setting that matters to the reader, add it here and to the round-trip test.

## Tests

- `./gradlew testDebugUnitTest` runs plain tests.
- With `-Dvellum.captureScreenshots=true` it also runs classes with `Pictures` or `PhoneTest` in their name. Those use Robolectric with a real database, and the `Pictures` ones save screens at 720 x 1612 in `app/build/pictures`. Look at the pictures after every change to a screen. `PictureTestBase.kt` explains how to write one, `DemoLibrary.kt` and `DemoCovers.kt` make up books.
- Site pages in the tests are made-up or cut-down copies (`FakeSite.kt`). They show that the reading code works, not that a site still looks the same.
- Every push to a `claude/**` branch runs `.github/workflows/branch-build.yml`: compile, all tests, pictures and the test app. Results go to the branch `ci-out/<name>-build`. It never signs with the real key.
- `main` and pull requests run `android-ci.yml`.

The test app (`assemblePreview`, id ends in `.test`) installs beside the real one. `BuildConfig.TEST_APP` is true in it, and then no file on the phone may be deleted. Its key is in the repo on purpose and is good for nothing else.

## Making a release

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`, and update What's new in `AboutScreen.kt`.
2. Try the test app on a phone. Then install the new version over the old one and see that the library is still there.
3. Merge to `main`, then push a tag such as `v2.0.0`, or start "Release APK" on the Actions page with that tag (the box starts at `v1.0.0`, change it). `.github/workflows/release.yml` tests, signs and uploads the APK with checksums.

The workflow needs these repository secrets: `VELLUM_KEYSTORE_BASE64`, `VELLUM_STORE_PASSWORD`, `VELLUM_KEY_ALIAS`, `VELLUM_KEY_PASSWORD`. Without the first two it stops, so it can't sign with a wrong key. If the key is ever lost, nobody can update the installed app in place, so its owner should keep a copy away from GitHub.

To sign on your own computer, set `VELLUM_KEYSTORE_PATH` and the last three, then run `./gradlew assembleRelease`.

All releases since 1.1.0 are signed with the certificate `SHA-256 e929d0932a4b4873aa20eedbf80e64f31b6fe026b27b1c33b92347b0821aa451`. Compare a new APK with it (`apksigner verify --print-certs`).

## Open points

- Scribble Hub, Royal Road and WebNovel show their human check to build computers. Only a phone can show that browsing, search and chapters work there today.
- NSFW sorting was measured on made-up and simple texts. Translated novels with unusual words will be missed more often.
- Speeds were measured on a build computer. The slow phone may need ten times as long.
- WebNovel and feeds have no reviews in the app.
- Book catalogs are read one level deep, and only the first page of each list.
- "Fix all my books" and NSFW sorting stop when Android closes the app. They go on when started again.
- The README says MIT, but there is no LICENSE file in the repo yet.
- The app looks for new versions of itself only when it is opened. There is no notification.
