package com.deathknell.vellumnovel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.data.local.LeadWish
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.TastePrefs
import com.deathknell.vellumnovel.data.taste.DiscoverAsk
import com.deathknell.vellumnovel.data.taste.DiscoverPicker
import com.deathknell.vellumnovel.data.taste.DiscoverRepository.Touch
import com.deathknell.vellumnovel.data.taste.DropReason
import com.deathknell.vellumnovel.data.taste.FoundNovel
import com.deathknell.vellumnovel.data.taste.KnownNovels
import com.deathknell.vellumnovel.data.taste.ListedTitle
import com.deathknell.vellumnovel.data.taste.ProblemKind
import com.deathknell.vellumnovel.data.taste.ResultsRequest
import com.deathknell.vellumnovel.data.taste.SiteProblem
import com.deathknell.vellumnovel.data.taste.TitleIndex
import com.deathknell.vellumnovel.data.taste.Way
import com.deathknell.vellumnovel.ui.components.ContentLook
import com.deathknell.vellumnovel.ui.components.SheetBody
import com.deathknell.vellumnovel.ui.navigation.Routes
import com.deathknell.vellumnovel.ui.screens.DiscoverScreen
import com.deathknell.vellumnovel.ui.screens.discover.DiscoverActions
import com.deathknell.vellumnovel.ui.screens.discover.DiscoverUi
import com.deathknell.vellumnovel.ui.screens.discover.DiscoverView
import com.deathknell.vellumnovel.ui.screens.discover.LinkNote
import com.deathknell.vellumnovel.ui.screens.discover.NovelMenuBody
import com.deathknell.vellumnovel.ui.screens.discover.SitesBody
import com.deathknell.vellumnovel.ui.screens.discover.TagPicker
import com.deathknell.vellumnovel.ui.screens.more.AddWaysBody
import com.deathknell.vellumnovel.ui.screens.more.AlreadyReadScreen
import com.deathknell.vellumnovel.ui.screens.more.PasteBody
import com.deathknell.vellumnovel.ui.screens.more.TasteScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Every state of Discover, My taste and the already-read list, with made-up novels and no network. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class DiscoverPicturesTest : PictureTestBase() {

    private val names = mapOf("royalroad" to "Royal Road", "scribblehub" to "Scribble Hub", "webnovel" to "WebNovel")
    private val wishes = TastePrefs(completedOnly = true, lead = LeadWish.FEMALE, likedTags = listOf("mystery", "magic", "slice of life"))
    private val tags = listOf("Mystery,Magic,Female Lead", "Slice of Life,Comedy,Female Lead", "Magic,Adventure,School Life", "Mystery,Drama,Female Lead", "Fantasy,Magic,Slice of Life")

    private fun novel(site: String, i: Int, title: String = DemoLibrary.title(i)) = NovelEntity(
        id = "${site}_$i", sourceId = site, externalId = "$i", title = title, tagsCsv = tags[i % tags.size],
        synopsis = "A quiet clerk finds a door that was never on the plans.", status = if (i % 4 == 3) "Ongoing" else "Completed",
        totalChapters = 60 + (i * 137) % 1500, rating = 4.9f - i * 0.05f,
        localCoverPath = if (i % 7 == 6) null else DemoCovers.file(File(app.cacheDir, "covers"), i, title)
    )

    private fun found(site: String, ids: IntRange) = ids.map { i ->
        val title = if (i % 5 == 3) "${DemoLibrary.title(i)} and the Unreasonably Long Road Back to the City Under the Lake" else DemoLibrary.title(i)
        FoundNovel(novel(site, i, title), rank = i + 1, mature = i == 7)
    }

    private val twoSites get() = found("royalroad", 0..5) + found("scribblehub", 6..10)

    private fun draw(ui: DiscoverUi, theme: AppThemeMode = AppThemeMode.OBSIDIAN_INK, fontScale: Float = 1f) {
        DemoCovers.loadAtOnce(app)
        show(Routes.DISCOVER, ContentLook(nsfwIds = ui.list.novels.filter { it.nsfw }.map { it.novel.id }.toSet()), theme) {
            Scaled(fontScale) { DiscoverView(ui.copy(names = names, sites = ui.sites.ifEmpty { names.toList() }), DiscoverActions(onLibrary = {})) }
        }
    }

    @Composable
    private fun Scaled(scale: Float, content: @Composable () -> Unit) =
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale), content = content)

    private fun sheet(title: String, fontScale: Float = 1f, body: @Composable ColumnScope.() -> Unit) = show {
        Scaled(fontScale) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Bottom) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, contentColor = MaterialTheme.colorScheme.onSurface) { SheetBody(title, body) }
            }
        }
    }

    private val home get() = DiscoverUi(
        list = DiscoverPicker.forYou(twoSites, wishes, KnownNovels(library = TitleIndex(listOf(DemoLibrary.title(4))))),
        savedAt = 1_800_000_000_000L - 7_300_000L, now = 1_800_000_000_000L
    )

    private fun searching(words: String, found: List<FoundNovel>, known: KnownNovels = KnownNovels()) =
        DiscoverUi(Way.SEARCH, words, DiscoverPicker.arrange(found, ResultsRequest(Way.SEARCH, words), wishes, known))

    @Test fun home() { draw(home); capture("discover-home") }
    @Test fun homeLight() { draw(home, AppThemeMode.VELLUM_PAPER); capture("discover-home-light") }
    @Test fun homeLargeText() { draw(home, fontScale = 1.3f); capture("discover-home-large") }

    @Test fun homeEnd() {
        draw(home)
        compose.onAllNodes(hasScrollToIndexAction())[1].performScrollToIndex(home.list.novels.size)
        capture("discover-home-end")
    }

    @Test fun firstVisit() {
        draw(home.copy(list = DiscoverPicker.forYou(twoSites, TastePrefs(), KnownNovels()), tasteIsSet = false))
        capture("discover-first-visit")
    }

    @Test fun waiting() { draw(DiscoverUi(loading = names.keys)); capture("discover-waiting") }

    @Test fun offline() {
        draw(DiscoverUi(problems = names.map { SiteProblem(it.key, it.value, ProblemKind.OFFLINE) }))
        capture("discover-offline")
    }

    @Test fun searchWithOneSiteFailing() {
        val known = KnownNovels(read = TitleIndex(listOf(DemoLibrary.title(1))), libraryIds = setOf("scribblehub_7"))
        draw(searching("the", twoSites, known).copy(problems = listOf(SiteProblem("webnovel", "WebNovel", ProblemKind.CHECK, "https://site.example")), hasMore = true, round = names.keys))
        capture("discover-search")
    }

    @Test fun searchStillLooking() {
        draw(manySites())
        compose.onNode(hasText("34 of 120 sites checked")).assertExists()
        compose.onNode(hasText("Show 1 closer title")).assertExists()
        capture("discover-search-looking")
        draw(manySites(), AppThemeMode.VELLUM_PAPER, fontScale = 1.3f)
        capture("discover-search-looking-large")
    }

    private val many = (1..120).map { "ext_$it" to "Novel Site $it" }

    /** A search on 120 sites, 34 of them done and 3 of those without an answer. */
    private fun manySites(): DiscoverUi {
        val found = found("ext_1", 0..3) + found("ext_9", 4..5)
        val ui = searching(DemoLibrary.title(5), found)
        val list = DiscoverPicker.arrange(found, ResultsRequest(Way.SEARCH, DemoLibrary.title(5)), wishes, KnownNovels(), seen = found.take(5).map { it.novel.id })
        val out = many.drop(34).mapTo(HashSet()) { it.first }
        return ui.copy(
            list = list, sites = many, loading = out, stillOut = out, round = many.mapTo(HashSet()) { it.first }, asking = many.drop(34).take(5).mapTo(HashSet()) { it.first },
            problems = listOf(SiteProblem("ext_4", "Novel Site 4", ProblemKind.OTHER), SiteProblem("ext_6", "Novel Site 6", ProblemKind.CHECK, "https://site.example"), SiteProblem("ext_7", "Novel Site 7", ProblemKind.OTHER))
        )
    }

    @Test fun everySite() {
        sheet("Sites") { SitesBody(manySites(), {}, {}, {}, {}, {}) }
        compose.onNode(hasText("Checking now (5)")).assertExists()
        capture("discover-sites")
        sheet("Sites") { SitesBody(manySites().let { it.copy(loading = emptySet(), stillOut = emptySet(), asking = emptySet(), list = it.list.copy(leftOut = mapOf(DropReason.AVOIDED_TAG to 2))) }, {}, {}, {}, {}, {}) }
        compose.onNode(hasText("Ask those 3 again")).assertExists()
        capture("discover-sites-done")
    }

    @Test fun aPastedTitleShowsTheSearchButton() {
        var asked = ""
        DemoCovers.loadAtOnce(app)
        show(Routes.DISCOVER) { DiscoverView(home.copy(names = names, sites = names.toList()), DiscoverActions(onSubmit = { asked = it })) }
        compose.onNode(hasSetTextAction()).performTextReplacement("The BL System")
        settle()
        capture("discover-search-button")
        compose.onNode(hasContentDescription("Search") and hasClickAction()).performClick()
        assertEquals("The BL System", asked)
    }

    @Test fun nothingFound() { draw(searching("glas towr", emptyList())); capture("discover-search-none") }

    @Test fun oneTag() {
        val list = DiscoverPicker.arrange(twoSites, ResultsRequest(Way.TAG, "magic"), wishes.copy(minChapters = 100), KnownNovels())
        draw(DiscoverUi(Way.TAG, "magic", list, round = names.keys, touched = mapOf(list.novels[1].novel.id to Touch.HIDDEN, list.novels[0].novel.id to Touch.SAVED)))
        capture("discover-tag")
    }

    @Test fun nothingFits() { draw(DiscoverUi(Way.NEW, list = DiscoverPicker.arrange(twoSites, ResultsRequest(Way.NEW), wishes.copy(minChapters = 5000), KnownNovels()))); capture("discover-nothing-fits") }

    @Test fun unknownLink() { draw(home.copy(link = LinkNote.UnknownSite)); capture("discover-link-unknown") }

    @Test fun tagSheet() { sheet("Pick a tag") { TagPicker(wishes.likedTags, setOf("magic")) {} }; capture("discover-pick-tag") }

    @Test fun novelMenu() {
        val j = home.list.novels.first()
        sheet(j.novel.title) { NovelMenuBody(j, {}, {}, {}) }
        capture("discover-novel-menu")
    }

    private fun setTaste(t: TastePrefs) = runBlocking { container.preferencesStore.updateTaste { t } }

    private fun addRead(count: Int) = runBlocking {
        container.database.readTitleDao().clearAll()
        container.readTitles.add((0 until count).map { ListedTitle(DemoLibrary.title(it), if (it % 3 == 0) "" else "K. Takeda") })
    }

    private fun taste(theme: AppThemeMode = AppThemeMode.OBSIDIAN_INK, fontScale: Float = 1f) {
        show(themeMode = theme) { Scaled(fontScale) { TasteScreen(container, {}, {}, {}) } }
        waitForText("Tags you like")
    }

    @Test fun tasteFirstTime() {
        setTaste(TastePrefs())
        taste()
        capture("taste-first-time")
        compose.onNode(hasText("Mystery")).performClick()
        settle()
        val saved = { runBlocking { container.preferencesStore.preferencesFlow.first().taste.likedTags } }
        val end = System.currentTimeMillis() + 5_000 // it is written on another thread
        while (saved().isEmpty() && System.currentTimeMillis() < end) Thread.sleep(20)
        assertEquals("one tap is saved", listOf("mystery"), saved())
        compose.onNode(hasText("Fantasy")).assertExists("the other tags stay for the next tap")
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(7)
        capture("taste-first-time-end")
        setTaste(TastePrefs())
    }

    @Test fun tasteFilledIn() {
        setTaste(wishes.copy(minChapters = 100, avoidedTags = listOf("harem", "tragedy")))
        addRead(43)
        taste(AppThemeMode.VELLUM_PAPER)
        capture("taste-light")
        taste(fontScale = 1.3f)
        capture("taste-large")
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(6)
        capture("taste-large-end")
        setTaste(TastePrefs())
    }

    @Test fun alreadyRead() {
        addRead(24)
        show { AlreadyReadScreen(container, {}, {}) }
        waitForText("Search 24 titles")
        compose.onAllNodes(hasContentDescription("Take ", substring = true))[1].performClick()
        waitForText("Taken off the list")
        capture("already-read")
        waitForText("Search 23 titles")
        compose.onNode(hasText("Undo")).performClick()
        waitForText("Search 24 titles")
    }

    @Test fun alreadyReadEmpty() {
        addRead(0)
        show { AlreadyReadScreen(container, {}, {}) }
        waitForText("No titles yet")
        capture("already-read-empty")
    }

    @Test fun addTitles() { sheet("Add titles") { AddWaysBody(12, 195, {}, {}, {}, {}) }; capture("already-read-add") }

    @Test fun pasteAList() {
        val text = "1. The Ashen Archivist by M. K. Halvorsen\n2. The Hollow Lantern\n- The Iron Dungeon (Web Novel)\n- Clockwork Garden\n- The Pale Warden"
        sheet("Paste a list") { PasteBody(text, {}, TitleIndex(listOf("Clockwork Garden"))) {} }
        waitForText("Add 4 titles")
        capture("already-read-paste")
    }

    /** Every site's answer to a search, as the app keeps it, so nothing goes online. */
    private fun remembered(words: String, found: List<FoundNovel>) {
        val sites = container.sourceRegistry.allSources.map { it.meta.id }
        val key = "SEARCH|$words|all"
        val saved = buildJsonObject {
            put("key", key)
            put("savedAt", System.currentTimeMillis() - 2 * 3_600_000L)
            put("found", Json.encodeToJsonElement(found))
            put("pages", Json.encodeToJsonElement(sites.associateWith { 1 }))
            put("finished", Json.encodeToJsonElement(sites))
        }
        File(app.cacheDir, "discover").apply { mkdirs() }.resolve("list_" + Integer.toHexString(key.hashCode()) + ".json").writeText(saved.toString())
    }

    /** The real page with the real database. The sites' answers are remembered ones, so nothing goes online. */
    @Test fun aNovelLeavesTheSearchOnceItsPageShowedAnUnwantedTag() {
        setTaste(TastePrefs(avoidedTags = listOf("yaoi")))
        val found = listOf("Garden", "Quiet Rain and Snow", "Quiet Rain").mapIndexed { i, t ->
            FoundNovel(NovelEntity(id = "royalroad_9$i", sourceId = "royalroad", externalId = "9$i", title = t), rank = i + 1)
        }
        remembered("quiet rain", found)
        show(Routes.DISCOVER) { DiscoverScreen(container, {}, {}, {}, {}) }
        settle()
        compose.runOnUiThread { container.sessionState.discoverAsk = DiscoverAsk.Search("quiet rain") }
        waitForText("Quiet Rain and Snow")
        assertEquals(
            "the closest title first", listOf("Quiet Rain", "Quiet Rain and Snow", "Garden"),
            container.discover.shownResults!!.list.novels.map { it.novel.title }
        )
        compose.onNode(hasText("sites checked, 2 hours ago", substring = true)).assertExists()

        runBlocking { container.database.novelDao().upsert(found[2].novel.copy(tagsCsv = "Yaoi,Romance")) }
        waitForText("1 hidden by Never show")
        assertEquals(listOf("Quiet Rain and Snow", "Garden"), container.discover.shownResults!!.list.novels.map { it.novel.title })
        runBlocking { container.database.novelDao().deleteById(found[2].novel.id) }
        compose.runOnUiThread { container.discover.close() }
        setTaste(TastePrefs())
    }

    /** The page is open already when a link is shared: it has to notice. */
    @Test fun aLinkSharedWhileDiscoverIsOpenIsAnswered() {
        show(Routes.DISCOVER) { DiscoverScreen(container, {}, {}, {}, {}) }
        settle()
        compose.runOnUiThread { container.sessionState.pendingSharedText = "Look at this! https://books.example/novel/12." }
        waitForText("This site isn't supported")
        assertNull(container.sessionState.pendingSharedText)
    }

    /** What happens with the link is told at the top of the page, so the page has to go there. */
    @Test fun aLinkSharedOverALongListIsAnsweredInSight() {
        remembered("lantern", (1..20).map { FoundNovel(NovelEntity(id = "royalroad_8$it", sourceId = "royalroad", externalId = "8$it", title = "Lantern $it"), rank = it) })
        show(Routes.DISCOVER) { DiscoverScreen(container, {}, {}, {}, {}) }
        settle()
        compose.runOnUiThread { container.sessionState.discoverAsk = DiscoverAsk.Search("lantern") }
        waitForText("Lantern 1")
        compose.runOnUiThread { container.sessionState.pendingSharedText = "https://books.example/novel/12" }
        waitForText("This site isn't supported")
        compose.onNodeWithText("This site isn't supported").assertIsDisplayed()
        compose.runOnUiThread { container.discover.close() }
    }
}
