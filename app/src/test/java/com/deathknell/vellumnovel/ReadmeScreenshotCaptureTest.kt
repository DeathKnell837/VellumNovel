package com.deathknell.vellumnovel

import android.graphics.Bitmap
import android.os.Environment
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.core.view.drawToBitmap
import androidx.test.core.app.ApplicationProvider
import com.deathknell.vellumnovel.data.engine.SampleLibrarySeeder
import com.deathknell.vellumnovel.data.extensions.ExtensionRepoParser
import com.deathknell.vellumnovel.data.extensions.VellumExtensionSpec
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.ExtensionRepoEntity
import com.deathknell.vellumnovel.data.local.InstalledExtensionEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.ReadingSessionEntity
import com.deathknell.vellumnovel.data.local.SourceHealthEntity
import com.deathknell.vellumnovel.data.migration.DetectedBackupFile
import com.deathknell.vellumnovel.data.migration.DetectedBookFolder
import com.deathknell.vellumnovel.data.migration.DetectedFileKind
import com.deathknell.vellumnovel.data.migration.StorageScanResult
import com.deathknell.vellumnovel.data.sources.NovelRichStats
import com.deathknell.vellumnovel.ui.components.BulkImportSheetContent
import com.deathknell.vellumnovel.ui.navigation.VellumFloatingBottomBar
import com.deathknell.vellumnovel.ui.screens.AutoFixLabScreen
import com.deathknell.vellumnovel.ui.screens.DiscoverScreen
import com.deathknell.vellumnovel.ui.screens.LibraryScreen
import com.deathknell.vellumnovel.ui.screens.NovelDetailScreen
import com.deathknell.vellumnovel.ui.screens.ReaderScreen
import com.deathknell.vellumnovel.ui.screens.UpdatesScreen
import com.deathknell.vellumnovel.ui.theme.VellumNovelTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class ReadmeScreenshotCaptureTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun captureAllReadmeScreenshots() {
        Assume.assumeTrue(
            "Run with -Dvellum.captureScreenshots=true to regenerate README screenshots",
            System.getProperty("vellum.captureScreenshots") == "true"
        )

        val app = ApplicationProvider.getApplicationContext<VellumApplication>()
        val container = app.container
        val db = container.database
        val now = System.currentTimeMillis()

        val heroNovel = NovelEntity(
            id = "rr_aether_chronicles",
            sourceId = "royalroad",
            externalId = "88412",
            title = "Chronicles of the Aether Archivist",
            author = "M. K. Halvorsen",
            synopsis = "When junior archivist Rowan Vance binds a fractured dungeon ledger to his soul, every forgotten skill he transcribes grants a forbidden class tier. Armed with ink, math, and questionable judgment, he must rebuild a fallen sky-city before the next tide of eclipses arrives.",
            tagsCsv = "LitRPG,Progression Fantasy,Magic,Crafting,Weak to Strong,Portal Fantasy",
            status = "Ongoing",
            categoryId = 1L,
            inLibrary = true,
            totalChapters = 186,
            downloadedChapters = 12,
            lastReadChapterIndex = 47,
            lastReadParagraphIndex = 0,
            lastReadAt = now - 600_000L,
            addedAt = now - 86_400_000L * 14,
            updatedAt = now - 3_600_000L,
            sourceUrl = "https://www.royalroad.com/fiction/88412/chronicles-of-the-aether-archivist",
            rating = 4.86f
        )

        val shNovel1 = NovelEntity(
            id = "sh_lantern_inn",
            sourceId = "scribblehub",
            externalId = "410221",
            title = "The Lantern Inn at World's Edge",
            author = "Soraia Lin",
            synopsis = "After retiring from the Imperial Vanguard, Clara opens a quiet tea house where wandering spirits, tired dungeon delvers, and runaway dragons trade stories for warm dumplings.",
            tagsCsv = "Slice of Life,Fantasy,Cozy,Cooking,Adventure,Female Lead",
            status = "Ongoing",
            categoryId = 1L,
            inLibrary = true,
            totalChapters = 142,
            downloadedChapters = 142,
            lastReadChapterIndex = 63,
            lastReadAt = now - 7_200_000L,
            addedAt = now - 86_400_000L * 21,
            updatedAt = now - 5_400_000L,
            sourceUrl = "https://www.scribblehub.com/series/410221/the-lantern-inn/",
            rating = 4.91f
        )

        val shNovel2 = NovelEntity(
            id = "sh_ash_sovereign",
            sourceId = "scribblehub",
            externalId = "529104",
            title = "Ashes of the Ninth Sect",
            author = "K. Takeda",
            synopsis = "Betrayed at the summit of the Jade Spire, an alchemy disciple wakes ten years in the past with only his cracked furnace and every forbidden pill recipe memorized.",
            tagsCsv = "Cultivation,Martial Arts,Action,Regression,Progression",
            status = "Ongoing",
            categoryId = 1L,
            inLibrary = true,
            totalChapters = 310,
            downloadedChapters = 180,
            lastReadChapterIndex = 112,
            lastReadAt = now - 18_000_000L,
            addedAt = now - 86_400_000L * 35,
            updatedAt = now - 14_400_000L,
            sourceUrl = "https://www.scribblehub.com/series/529104/ashes-of-the-ninth-sect/",
            rating = 4.74f
        )

        val inkittNovel = NovelEntity(
            id = "ink_starlight_debt",
            sourceId = "inkitt",
            externalId = "99310",
            title = "Debt of the Clockwork Tide",
            author = "Elena Maris",
            synopsis = "A salvage diver recovering drowned brass memories discovers her missing brother's voice locked inside the city's oldest storm regulator.",
            tagsCsv = "Steampunk,Mystery,Adventure,Sci-Fi",
            status = "Completed",
            categoryId = 3L,
            inLibrary = true,
            totalChapters = 68,
            downloadedChapters = 68,
            lastReadChapterIndex = 67,
            lastReadAt = now - 86_400_000L * 2,
            addedAt = now - 86_400_000L * 40,
            updatedAt = now - 86_400_000L * 2,
            sourceUrl = "https://www.inkitt.com/stories/99310",
            rating = 4.65f
        )

        val localNovel = NovelEntity(
            id = "local_citadel_glass",
            sourceId = "local",
            externalId = "citadel_of_glass.epub",
            title = "Citadel of Glass & Salt",
            author = "D. O. Calder",
            synopsis = "Imported local EPUB volume preserved with Auto-Fix typography repair, chapter TOC reconstruction, and reading progress.",
            tagsCsv = "EPUB,Fantasy,Political Intrigue,Mystery",
            status = "Completed",
            categoryId = 3L,
            inLibrary = true,
            totalChapters = 94,
            downloadedChapters = 94,
            lastReadChapterIndex = 93,
            lastReadAt = now - 86_400_000L * 3,
            addedAt = now - 86_400_000L * 50,
            updatedAt = now - 86_400_000L * 3,
            rating = 4.78f
        )

        // Intentional duplicate entry so Auto-Fix Hub scan detects real library duplicates
        val dupEntry = shNovel2.copy(
            id = "local_ash_sovereign_dup",
            sourceId = "local",
            externalId = "ashes_ninth_sect_old.epub",
            totalChapters = 180,
            downloadedChapters = 180,
            lastReadChapterIndex = 41,
            lastReadAt = now - 86_400_000L * 18,
            addedAt = now - 86_400_000L * 60
        )

        val scribbleHubCatalog = listOf(
            shNovel1,
            shNovel2,
            NovelEntity(
                id = "sh_dungeon_librarian",
                sourceId = "scribblehub",
                externalId = "611092",
                title = "Dungeon Librarian's Survival Log",
                author = "N. Bellweather",
                synopsis = "Summoned as a Tier-0 Archivist inside a living labyrinth, Milo discovers monsters will politely leave if you lend them the right paperback.",
                tagsCsv = "LitRPG,Comedy,Fantasy,Dungeon,Slice of Life",
                status = "Ongoing",
                totalChapters = 218,
                rating = 4.88f,
                sourceUrl = "https://www.scribblehub.com/series/611092/"
            ),
            NovelEntity(
                id = "sh_iron_courier",
                sourceId = "scribblehub",
                externalId = "704511",
                title = "The Iron-Wing Courier",
                author = "V. Ardent",
                synopsis = "Across storm-split floating archipelagos, one unlicensed glider pilot delivers contraband runes, royal pardons, and letters from lost towns.",
                tagsCsv = "Action,Sci-Fi,Adventure,Progression,Skyships",
                status = "Completed",
                totalChapters = 154,
                rating = 4.69f,
                sourceUrl = "https://www.scribblehub.com/series/704511/"
            ),
            NovelEntity(
                id = "sh_moon_apothecary",
                sourceId = "scribblehub",
                externalId = "815923",
                title = "Silverleaf Night Apothecary",
                author = "A. Sato",
                synopsis = "Only open between midnight and the third bell, Iris brews lucidity draughts for cursed knights and sleepless star-mages.",
                tagsCsv = "Mystery,Fantasy,Psychological,Supernatural",
                status = "Ongoing",
                totalChapters = 97,
                rating = 4.82f,
                sourceUrl = "https://www.scribblehub.com/series/815923/"
            )
        )

        val ch1Body = """
            Rain ticked softly against the tall arched windows of the Third Archive, turning the courtyard lanterns below into blurred puddles of amber gold. Rowan steadied the cracked brass nib between his fingers and listened to the cellar clock strike midnight.

            The ledger on his lectern was never meant to open for an apprentice. Its linen spine smelled faintly of ozone, cedar smoke, and wet river stone—yet the moment his sleeve brushed the clasp, the iron latch clicked open on its own.

            [System Notice — Bound Artifact Detected: Ledger of Unwritten Paths (Tier I)]
            [New Skill Acquired: Margin Recall Lv. 1 — Transcribe one fading memory per chapter without losing your place.]

            Rowan blinked twice at the faint silver script hovering above the parchment. Half a dozen scholars had sworn those old guild rumors were fairy tales invented to keep juniors from napping in the stacks.

            "Well," he murmured, dipping his pen into the soot-black inkwell before the lantern oil could sputter out, "let's see what chapter one actually costs."

            A warm pulse raced down his wrist as the first sentence steadied itself across the ruled margin. Somewhere beneath the floorboards of the silent library, a stone staircase that had not existed at dusk groaned softly into place.
        """.trimIndent()

        val heroChapters = (0 until 12).map { i ->
            ChapterEntity(
                id = "${heroNovel.id}_ch_$i",
                novelId = heroNovel.id,
                chapterIndex = i,
                title = when (i) {
                    0 -> "Chapter 1: The Ledger in the Rain"
                    1 -> "Chapter 2: Margin Recall"
                    2 -> "Chapter 3: Beneath the Third Archive"
                    3 -> "Chapter 4: Ink, Ash, and Arithmetic"
                    4 -> "Chapter 5: The Quiet Lantern"
                    5 -> "Chapter 6: First Floor Audit"
                    6 -> "Chapter 7: Borrowed Fire"
                    7 -> "Chapter 8: Brass Keys & Loose Threads"
                    8 -> "Chapter 9: Eclipse Tide"
                    9 -> "Chapter 10: A Debt in Silver"
                    10 -> "Chapter 11: Unwritten Floors"
                    else -> "Chapter 12: The Archivist's Bell"
                },
                sourceUrl = "https://www.royalroad.com/fiction/88412/chapter/${1000 + i}",
                cleanedContent = if (i == 0) ch1Body else "Sample chapter text for chapter ${i + 1}.",
                rawContent = if (i == 0) ch1Body else "Sample chapter text for chapter ${i + 1}.",
                isDownloaded = true,
                isRead = i == 0,
                wordCount = if (i == 0) 215 else 2400,
                autoFixCount = if (i == 0) 6 else 0,
                updatedAt = now - (12 - i) * 3_600_000L
            )
        }

        val shUpdatesChapters = listOf(
            ChapterEntity(
                id = "${shNovel1.id}_ch_141",
                novelId = shNovel1.id,
                chapterIndex = 141,
                title = "Ch. 142 — Dumplings After the Frost",
                isDownloaded = false,
                isRead = false,
                updatedAt = now - 1_200_000L
            ),
            ChapterEntity(
                id = "${shNovel1.id}_ch_140",
                novelId = shNovel1.id,
                chapterIndex = 140,
                title = "Ch. 141 — The Dragon Who Lost a Recipe",
                isDownloaded = true,
                isRead = false,
                updatedAt = now - 9_600_000L
            ),
            ChapterEntity(
                id = "${shNovel2.id}_ch_309",
                novelId = shNovel2.id,
                chapterIndex = 309,
                title = "Ch. 310 — Refining the Ninth Furnace",
                isDownloaded = false,
                isRead = false,
                updatedAt = now - 14_400_000L
            ),
            ChapterEntity(
                id = "${shNovel2.id}_ch_308",
                novelId = shNovel2.id,
                chapterIndex = 308,
                title = "Ch. 309 — Summit of the Jade Spire",
                isDownloaded = true,
                isRead = true,
                updatedAt = now - 28_800_000L
            )
        )

        val healthRows = listOf(
            SourceHealthEntity("scribblehub", "Scribble Hub", "HEALTHY", 184L, 12, 0, null, now),
            SourceHealthEntity("royalroad", "Royal Road", "HEALTHY", 142L, 18, 0, null, now),
            SourceHealthEntity("webnovel", "WebNovel (Free)", "HEALTHY", 215L, 10, 0, null, now),
            SourceHealthEntity("tapas", "Tapas (Free)", "HEALTHY", 164L, 14, 0, null, now),
            SourceHealthEntity("ao3", "AO3 Originals", "HEALTHY", 288L, 6, 0, null, now),
            SourceHealthEntity("spacebattles", "SpaceBattles", "HEALTHY", 240L, 8, 0, null, now),
            SourceHealthEntity("inkitt", "Inkitt", "HEALTHY", 229L, 7, 0, null, now),
            SourceHealthEntity("wattpad", "Wattpad (Free)", "HEALTHY", 268L, 9, 0, null, now),
            SourceHealthEntity("rss_serial", "Web Serial RSS", "HEALTHY", 118L, 15, 0, null, now),
            SourceHealthEntity("opds", "OPDS Catalog", "HEALTHY", 304L, 4, 0, null, now)
        )

        val today = LocalDate.now()
        val sessions = (0 until 6).map { offset ->
            ReadingSessionEntity(
                novelId = heroNovel.id,
                dateIso = today.minusDays(offset.toLong()).toString(),
                durationSeconds = (24 + offset * 6) * 60L,
                wordsRead = 5400 + offset * 850,
                chaptersCompleted = 2 + (offset % 2),
                timestamp = now - offset * 86_400_000L
            )
        }

        // Create realistic Download/Epub files so Auto-Fix Hub scan detects read & duplicate files
        val extRoot = Environment.getExternalStorageDirectory()
        val epubDir = File(extRoot, "Download/Epub").apply { mkdirs() }
        val readFile = File(epubDir, "Citadel of Glass & Salt.epub")
        val payload = ByteArray(1024 * 120) { (it % 127).toByte() }
        readFile.writeBytes(payload)
        File(epubDir, "Citadel of Glass & Salt (1).epub").writeBytes(payload)
        val backupFile = File(extRoot, "Download/QN_Backup_20261229.txt")
        backupFile.writeText("{}")

        val mockScanResult = StorageScanResult(
            folders = listOf(
                DetectedBookFolder(
                    dirPath = epubDir.absolutePath,
                    displayPath = "Download/Epub",
                    files = List(250) { File(epubDir, "novel_$it.epub") },
                    totalBytes = 148L * 1024 * 1024
                ),
                DetectedBookFolder(
                    dirPath = File(extRoot, "Documents/Books").absolutePath,
                    displayPath = "Documents/Books",
                    files = List(14) { File(extRoot, "Documents/Books/book_$it.epub") },
                    totalBytes = 19L * 1024 * 1024
                )
            ),
            backups = listOf(
                DetectedBackupFile(
                    file = backupFile,
                    displayPath = "Download/QN_Backup_20261229.txt",
                    kind = DetectedFileKind.QUICKNOVEL_BACKUP,
                    sizeBytes = 642L * 1024
                )
            ),
            totalBooks = 264,
            scanTimeMs = 148L
        )

        runBlocking {
            SampleLibrarySeeder.seedIfNeeded(db)
            db.novelDao().upsertAll(listOf(heroNovel, shNovel1, shNovel2, inkittNovel, localNovel))
            db.chapterDao().upsertAll(heroChapters + shUpdatesChapters)
            healthRows.forEach { db.sourceHealthDao().upsert(it) }
            sessions.forEach { db.readingSessionDao().insert(it) }
            container.libraryRepository.seedRichStatsForPreview(
                heroNovel.id,
                NovelRichStats(
                    views = 1_840_000L,
                    followers = 42_500L,
                    favorites = 18_200L,
                    ratingCount = 3_412,
                    pageCount = 1_480L,
                    contentWarnings = listOf("Graphic Violence", "Profanity"),
                    advancedScores = listOf(
                        "Story" to 4.85f,
                        "Style" to 4.72f,
                        "Grammar" to 4.91f,
                        "Character" to 4.80f
                    ),
                    similarNovels = listOf(shNovel1, shNovel2)
                )
            )
        }

        val outDir = resolveScreenshotsDir()
        outDir.mkdirs()

        var screenIndex by mutableIntStateOf(0)

        composeRule.mainClock.autoAdvance = false

        composeRule.setContent {
            VellumNovelTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground
                ) {
                when (screenIndex) {
                    0 -> Box(Modifier.fillMaxSize()) {
                        LibraryScreen(
                            container = container,
                            onOpenNovel = {},
                            onResumeReading = { _, _ -> },
                            onGoDiscover = {},
                            onOpenImportHub = {},
                            onMessage = {}
                        )
                        VellumFloatingBottomBar(
                            currentRoute = "library",
                            onSelectRoute = {},
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                    1 -> Box(Modifier.fillMaxSize()) {
                        DiscoverScreen(
                            container = container,
                            onOpenNovel = {},
                            onOpenImportHub = {},
                            onMessage = {}
                        )
                        VellumFloatingBottomBar(
                            currentRoute = "discover",
                            onSelectRoute = {},
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                    2 -> Box(Modifier.fillMaxSize()) {
                        DiscoverScreen(
                            container = container,
                            onOpenNovel = {},
                            onOpenImportHub = {},
                            onMessage = {}
                        )
                        VellumFloatingBottomBar(
                            currentRoute = "discover",
                            onSelectRoute = {},
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                    3 -> NovelDetailScreen(
                        container = container,
                        novelId = heroNovel.id,
                        onBack = {},
                        onReadChapter = {},
                        onLinkLocalEpub = {},
                        onSearchOpenSources = {},
                        onSearchTag = { _, _ -> },
                        onOpenSimilarNovel = {},
                        onMessage = {}
                    )
                    4 -> ReaderScreen(
                        container = container,
                        novelId = heroNovel.id,
                        initialChapterIndex = 0,
                        onBack = {},
                        onMessage = {}
                    )
                    5 -> Box(Modifier.fillMaxSize()) {
                        AutoFixLabScreen(
                            container = container,
                            hasAllFilesAccess = true,
                            onRequestAllFilesAccess = {},
                            onMessage = {}
                        )
                        VellumFloatingBottomBar(
                            currentRoute = "autofix",
                            onSelectRoute = {},
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                    6 -> Box(Modifier.fillMaxSize()) {
                        LibraryScreen(
                            container = container,
                            onOpenNovel = {},
                            onResumeReading = { _, _ -> },
                            onGoDiscover = {},
                            onOpenImportHub = {},
                            onMessage = {}
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.56f))
                                .clickable {}
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                            shadowElevation = 16.dp,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .heightIn(max = 680.dp)
                        ) {
                            BulkImportSheetContent(
                                hasAllFilesAccess = true,
                                autoFixConfig = com.deathknell.vellumnovel.data.local.AutoFixConfig(),
                                coordinator = container.bulkImportCoordinator,
                                onRequestAllFilesAccess = {},
                                onPickSafFolder = {},
                                onPickMultiFiles = {},
                                onPickBackupFile = {},
                                onDismiss = {},
                                onMessage = {},
                                initialScanResult = mockScanResult
                            )
                        }
                    }
                    7 -> Box(Modifier.fillMaxSize()) {
                        UpdatesScreen(
                            container = container,
                            onReadChapter = { _, _ -> },
                            onOpenNovel = {},
                            onMessage = {}
                        )
                        VellumFloatingBottomBar(
                            currentRoute = "updates",
                            onSelectRoute = {},
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }
                }
            }
        }

        // 1. Library & Shelves
        settle(600L)
        waitForAnyText("Chronicles of the Aether Archivist")
        capture(outDir, "01_library.png")

        // 2. Discover Source Hub Grid (with 1 installed custom extension)
        val demoSpecInstalled = VellumExtensionSpec(
            id = "standard_ebooks",
            name = "Standard Ebooks",
            shortName = "Std Ebooks",
            iconLabel = "SE",
            accentColor = "#5E9B8A",
            version = 1,
            lang = "en",
            description = "Carefully formatted public-domain classics & fiction.",
            baseUrl = "https://standardebooks.org"
        )
        val demoSpecUpdate = demoSpecInstalled.copy(version = 2)
        val demoSpecAvailable = VellumExtensionSpec(
            id = "standard_ebooks_sff",
            name = "SE Fantasy & Sci-Fi",
            shortName = "SE Sci-Fi",
            iconLabel = "SF",
            accentColor = "#6366F1",
            version = 1,
            lang = "en",
            description = "Public-domain science fiction & fantasy editions.",
            baseUrl = "https://standardebooks.org"
        )
        runBlocking {
            val repoId = db.extensionRepoDao().upsert(
                ExtensionRepoEntity(
                    name = "VellumNovel Examples",
                    url = "https://raw.githubusercontent.com/DeathKnell837/VellumNovel/main/docs/extensions/index.json",
                    description = "Free public-domain JSON example sources",
                    sourceCount = 2,
                    lastSyncedAt = now
                )
            )
            db.installedExtensionDao().upsert(
                InstalledExtensionEntity(
                    id = demoSpecInstalled.normalizedId(),
                    name = demoSpecInstalled.name,
                    version = 1,
                    lang = "en",
                    baseUrl = demoSpecInstalled.baseUrl,
                    specJson = ExtensionRepoParser.encodeSpec(demoSpecInstalled)
                )
            )
            container.extensionManager.seedCatalogForPreview(repoId, listOf(demoSpecUpdate, demoSpecAvailable))
            container.sourceRegistry.refreshDynamicSources()
        }

        composeRule.runOnUiThread {
            container.sessionState.discoverSourceId = ""
            container.sessionState.discoverFederated = false
            container.sessionState.discoverShowExtensions = false
            container.sessionState.discoverResults = emptyList()
            screenIndex = 1
        }
        settle(500L)
        waitForAnyText("ScribbleHub")
        capture(outDir, "02_discover_hub.png")

        // 9. Tachiyomi-style Extensions Hub Tab
        composeRule.onNodeWithText("Extensions", substring = true).performClick()
        settle(500L)
        waitForAnyText("VellumNovel Examples")
        capture(outDir, "09_extensions_hub.png")

        // 3. Scribble Hub Rich Catalog Cards (Tags, Ratings, Synopses)
        composeRule.runOnUiThread {
            container.sessionState.discoverSourceId = "scribblehub"
            container.sessionState.discoverFederated = false
            container.sessionState.discoverResults = scribbleHubCatalog
            screenIndex = 2
        }
        settle(500L)
        waitForAnyText("Dungeon Librarian")
        capture(outDir, "03_discover_scribblehub.png")

        // 4. Novel Detail with Stats Strip, 4-Axis Scores, Warnings & Tabs
        composeRule.runOnUiThread { screenIndex = 3 }
        settle(600L)
        waitForAnyText("Chronicles of the Aether Archivist")
        capture(outDir, "04_novel_detail.png")

        // 5. Reader with Live Non-Scrimmed Appearance Panel (14sp Sans Scroll Mode)
        composeRule.runOnUiThread { screenIndex = 4 }
        waitForAnyText("The Ledger in the Rain", 10_000L)
        settle(500L)
        // Single-tap reader center to reveal HUD, then open live appearance settings panel
        composeRule.onAllNodes(hasText("Rain ticked softly", substring = true))[0].performClick()
        settle(400L)
        waitForContentDesc("Live appearance settings", 6_000L)
        composeRule.onNodeWithContentDescription("Live appearance settings").performClick()
        settle(1600L)
        capture(outDir, "05_reader_live_preview.png")

        // 6. Auto-Fix Everything Hub (with active duplicate & read-downloads scan results)
        runBlocking { db.novelDao().upsert(dupEntry) }
        composeRule.runOnUiThread { screenIndex = 5 }
        settle(400L)
        composeRule.onNodeWithText("Scan Library & Download Folder").performClick()
        waitForAnyText("Lib Dupes", 10_000L)
        settle(500L)
        capture(outDir, "06_autofix_hub.png")

        // 7. Bulk Import Sheet (250 EPUBs + QuickNovel Backup pre-checked)
        composeRule.runOnUiThread { screenIndex = 6 }
        settle(500L)
        waitForAnyText("Bulk Import")
        capture(outDir, "07_bulk_import.png")

        // 8. Updates & Reading Stats Strip
        composeRule.runOnUiThread { screenIndex = 7 }
        settle(500L)
        waitForAnyText("Dumplings After the Frost", 8_000L)
        capture(outDir, "08_updates_history.png")
    }

    private fun waitForAnyText(text: String, timeoutMs: Long = 6_000L) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            composeRule.mainClock.advanceTimeBy(80L)
            shadowOf(Looper.getMainLooper()).idle()
            val found = runCatching {
                composeRule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
            if (found) return
            Thread.sleep(30L)
        }
        val texts = mutableListOf<String>()
        fun collect(node: androidx.compose.ui.semantics.SemanticsNode) {
            node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }
                ?.joinToString("")?.takeIf { it.isNotBlank() }?.let { texts.add(it) }
            node.children.forEach { collect(it) }
        }
        runCatching {
            composeRule.onAllNodes(androidx.compose.ui.test.isRoot(), useUnmergedTree = true)
                .fetchSemanticsNodes().forEach { collect(it) }
        }
        error("Timed out waiting for text '$text'. Visible texts: ${texts.take(30)}")
    }

    private fun waitForContentDesc(desc: String, timeoutMs: Long = 6_000L) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            composeRule.mainClock.advanceTimeBy(80L)
            shadowOf(Looper.getMainLooper()).idle()
            val found = runCatching {
                composeRule.onAllNodes(hasContentDescription(desc), useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
            if (found) return
            Thread.sleep(30L)
        }
        error("Timed out waiting for contentDescription '$desc'")
    }

    private fun settle(advanceMs: Long) {
        val steps = (advanceMs / 80L).coerceAtLeast(1L).toInt()
        repeat(steps) {
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.mainClock.advanceTimeBy(80L)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun capture(outDir: File, fileName: String) {
        val outFile = File(outDir, fileName)
        settle(240L)
        composeRule.runOnUiThread {
            shadowOf(Looper.getMainLooper()).idle()
            val bmp = composeRule.activity.window.decorView.drawToBitmap(Bitmap.Config.ARGB_8888)
            FileOutputStream(outFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
        }
    }

    private fun resolveScreenshotsDir(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (cwd.name == "app") File(cwd.parentFile, "docs/screenshots")
        else File(cwd, "docs/screenshots")
    }
}
