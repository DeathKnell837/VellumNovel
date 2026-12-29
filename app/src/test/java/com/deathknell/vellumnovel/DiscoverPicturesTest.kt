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
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Density
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.data.local.LeadWish
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.TastePrefs
import com.deathknell.vellumnovel.data.taste.DiscoverPicker
import com.deathknell.vellumnovel.data.taste.DiscoverRepository.Touch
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
import com.deathknell.vellumnovel.ui.screens.discover.TagPicker
import com.deathknell.vellumnovel.ui.screens.more.AddWaysBody
import com.deathknell.vellumnovel.ui.screens.more.AlreadyReadScreen
import com.deathknell.vellumnovel.ui.screens.more.PasteBody
import com.deathknell.vellumnovel.ui.screens.more.TasteScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
            Scaled(fontScale) { DiscoverView(ui.copy(names = names, sites = ui.sites.ifEmpty { names.toList() }), DiscoverActions()) }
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
        compose.onNode(hasScrollToIndexAction() and !hasText("For you")).performScrollToIndex(home.list.novels.size)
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
        draw(searching("the", twoSites, known).copy(problems = listOf(SiteProblem("webnovel", "WebNovel", ProblemKind.CHECK, "https://site.example")), hasMore = true))
        capture("discover-search")
    }

    @Test fun searchStillLooking() {
        draw(searching("ashen", found("royalroad", 0..1)).copy(loading = setOf("scribblehub"), problems = listOf(SiteProblem("webnovel", "WebNovel", ProblemKind.OTHER))))
        capture("discover-search-looking")
    }

    @Test fun nothingFound() { draw(searching("glas towr", emptyList())); capture("discover-search-none") }

    @Test fun oneTag() {
        val list = DiscoverPicker.arrange(twoSites, ResultsRequest(Way.TAG, "magic"), wishes.copy(minChapters = 100), KnownNovels())
        draw(DiscoverUi(Way.TAG, "magic", list, touched = mapOf(list.novels[1].novel.id to Touch.HIDDEN, list.novels[0].novel.id to Touch.SAVED)))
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
        assertEquals("one tap is saved at once", listOf("mystery"), runBlocking { container.preferencesStore.preferencesFlow.first().taste.likedTags })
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

    /** The page is open already when a link is shared: it has to notice. */
    @Test fun aLinkSharedWhileDiscoverIsOpenIsAnswered() {
        show(Routes.DISCOVER) { DiscoverScreen(container, {}, {}, {}, {}) }
        settle()
        compose.runOnUiThread { container.sessionState.pendingSharedText = "Look at this! https://books.example/novel/12." }
        waitForText("This site isn't supported")
        assertNull(container.sessionState.pendingSharedText)
    }
}
