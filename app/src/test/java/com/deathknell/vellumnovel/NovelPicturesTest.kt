package com.deathknell.vellumnovel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.ChapterRow
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.ContentRatingEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.migration.MigrationEligibility
import com.deathknell.vellumnovel.data.migration.MoveSearch
import com.deathknell.vellumnovel.data.migration.SiteCheckNeeded
import com.deathknell.vellumnovel.data.migration.SourceMigrationCandidate
import com.deathknell.vellumnovel.data.repository.DownloadProgress
import com.deathknell.vellumnovel.data.sources.NovelReview
import com.deathknell.vellumnovel.data.sources.NovelRichStats
import com.deathknell.vellumnovel.ui.components.ContentLook
import com.deathknell.vellumnovel.ui.components.MoveConfirmContent
import com.deathknell.vellumnovel.ui.components.MoveSearchContent
import com.deathknell.vellumnovel.ui.components.SheetBody
import com.deathknell.vellumnovel.ui.screens.NovelDetailScreen
import com.deathknell.vellumnovel.ui.screens.novel.ChapterList
import com.deathknell.vellumnovel.ui.screens.novel.EditDetailsPage
import com.deathknell.vellumnovel.ui.screens.novel.LinkFileContent
import com.deathknell.vellumnovel.ui.screens.novel.LinkStep
import com.deathknell.vellumnovel.ui.screens.novel.NovelMenu
import com.deathknell.vellumnovel.ui.screens.novel.NovelPage
import com.deathknell.vellumnovel.ui.screens.novel.NovelPageActions
import com.deathknell.vellumnovel.ui.screens.novel.NovelPageUi
import com.deathknell.vellumnovel.ui.screens.novel.NovelTab
import com.deathknell.vellumnovel.ui.screens.novel.OfflineChoices
import com.deathknell.vellumnovel.ui.screens.novel.ReviewsUi
import com.deathknell.vellumnovel.ui.screens.novel.SiteInfo
import com.deathknell.vellumnovel.ui.screens.novel.SiteState
import com.deathknell.vellumnovel.ui.screens.novel.linkTitle
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class NovelPicturesTest : PictureTestBase() {
    private val on = NovelPageActions()
    private val names = listOf("The Lamp", "A Door Below", "Rain", "The Clerk", "Salt and Iron", "What the River Kept", "Quiet Hours")
    private val synopsis = "A quiet clerk finds a door that was never on the plans, and every night it opens one floor lower. The city says the " +
        "building has no cellar. The rent book says it has nine, and someone has been paying for all of them since the flood. Now the last key is on her desk."

    private fun cover(i: Int): String {
        DemoCovers.loadAtOnce(app)
        return DemoCovers.file(File(app.cacheDir, "covers"), i, DemoLibrary.title(i))
    }

    private fun book(i: Int, source: String = "local", total: Int = 420) = DemoLibrary.novel(i, System.currentTimeMillis()).copy(
        id = "demo_page_$i", sourceId = source, synopsis = synopsis, tagsCsv = "Fantasy,Mystery,Slow Burn,Female Lead,Dungeon,Magic,Strong Lead,Horror",
        totalChapters = total, downloadedChapters = total, lastReadChapterIndex = 0, lastReadAt = 0L, localCoverPath = cover(i)
    )

    private fun rows(total: Int, read: Int = 0, saved: Int = total) =
        (0 until total).map { ChapterRow("r$it", "n", it, "Chapter ${it + 1}: ${names[it % names.size]}", "", it < saved, it < read, 2_100, 0L) }

    private fun rating(r: ContentRating, why: String, own: ContentRating? = null) = ContentRatingEntity("n", r.name, 80, why, own?.name, 1, 1L)

    /** The page as the app builds it, from the database. */
    private fun open(novel: NovelEntity, chapters: Int, read: Int = 0, saved: Int = chapters, fontScale: Float = 1f, theme: AppThemeMode = AppThemeMode.OBSIDIAN_INK, look: ContentLook = ContentLook()) {
        runBlocking {
            container.database.novelDao().upsert(novel)
            container.database.chapterDao().upsertAll(rows(chapters).map {
                ChapterEntity(
                    id = "${novel.id}_${it.chapterIndex}", novelId = novel.id, chapterIndex = it.chapterIndex, title = it.title,
                    cleanedContent = if (it.chapterIndex < saved) "Text." else "", isDownloaded = it.chapterIndex < saved, isRead = it.chapterIndex < read, wordCount = 2_100
                )
            })
        }
        show(contentLook = look, themeMode = theme) {
            Scaled(fontScale) { NovelDetailScreen(container, novel.id, {}, {}, {}, {}, { _, _ -> }, {}, {}) }
        }
        waitForText(novel.title)
        settle()
    }

    private fun page(ui: NovelPageUi, theme: AppThemeMode = AppThemeMode.OBSIDIAN_INK, tab: NovelTab = NovelTab.CHAPTERS, fontScale: Float = 1f, look: ContentLook = ContentLook()) =
        show(themeMode = theme, contentLook = look) { Scaled(fontScale) { NovelPage(ui, on, rememberLazyListState(), startTab = tab) } }

    private fun sheet(title: String, fontScale: Float = 1f, body: @Composable ColumnScope.() -> Unit) = show {
        Scaled(fontScale) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Bottom) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, contentColor = MaterialTheme.colorScheme.onSurface) { SheetBody(title, body) }
            }
        }
    }

    @Composable
    private fun Scaled(scale: Float, content: @Composable () -> Unit) {
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density, scale), content = content)
    }

    private val site = SiteInfo("Royal Road", online = true, hasReviews = true)

    private fun online(chapters: Int = 312, read: Int = 40, saved: Int = 90, inLibrary: Boolean = true) = NovelPageUi(
        novel = book(5, "royalroad", chapters).copy(status = "Ongoing", rating = 4.6f, inLibrary = inLibrary, lastReadChapterIndex = read, lastReadAt = if (read > 0) System.currentTimeMillis() else 0L, sourceUrl = "https://example.org/1"),
        chapters = ChapterList.of(rows(chapters, read, saved)),
        site = site,
        shelfName = "Reading",
        rating = rating(ContentRating.SAFE, "The site does not mark it as mature.")
    )

    @Test
    fun importedBooks() {
        open(book(2), chapters = 420)
        capture("novel-imported")
        compose.onAllNodes(hasScrollToIndexAction())[0].performScrollToIndex(3)
        capture("novel-imported-chapters")

        val half = book(4).copy(id = "demo_page_half", lastReadChapterIndex = 187, lastReadAt = System.currentTimeMillis())
        open(half, chapters = 420, read = 187, look = ContentLook(nsfwIds = setOf(half.id)))
        capture("novel-half-read")
        compose.onAllNodes(hasScrollToIndexAction())[0].performScrollToIndex(2)
        settle()
        compose.onAllNodes(hasContentDescription("My place"))[0].performClick()
        capture("novel-my-place")

        open(book(3).copy(id = "demo_page_light"), chapters = 420, theme = AppThemeMode.VELLUM_PAPER)
        capture("novel-light")
    }

    @Test
    fun longTitleAndRetiredSource() {
        open(
            book(6).copy(id = "demo_page_long", title = "The Ninth Station and the Unreasonably Long Road Back to the City Under the Lake", lastReadChapterIndex = 9, lastReadAt = 5L),
            chapters = 60, read = 9, fontScale = 1.3f
        )
        capture("novel-long-title-big-letters")
        open(book(7, "wattpad", 80).copy(id = "demo_page_gone", lastReadChapterIndex = 20, lastReadAt = 5L), chapters = 80, read = 20, saved = 24)
        capture("novel-retired")
        compose.onAllNodes(hasScrollToIndexAction())[0].performScrollToIndex(24)
        capture("novel-retired-chapters")
    }

    @Test
    fun onlineNovels() {
        page(online().let { it.copy(download = DownloadProgress(it.novel.id, "Saving", 34, 100, isActive = true), rating = rating(ContentRating.UNSURE, "A few lines look explicit, the rest does not.")) })
        capture("novel-online-saving")
        page(online(read = 0, saved = 0, inLibrary = false))
        capture("novel-online-new")
        page(NovelPageUi(online(read = 0).novel, ChapterList.of(emptyList()), site, SiteState.NeedsCheck("https://example.org", "Royal Road")))
        capture("novel-site-check")
        page(NovelPageUi(online(read = 0).novel, ChapterList.of(emptyList()), SiteInfo("AO3", online = true), SiteState.NeedsCheck("https://example.org", "AO3", adultQuestion = true)))
        capture("novel-adult-question")
        page(NovelPageUi(online(read = 0).novel, ChapterList.of(emptyList()), site, SiteState.NoAnswer))
        capture("novel-offline")
        page(NovelPageUi(book(8, "tracked", 0).copy(tagsCsv = "", synopsis = "", lastReadChapterIndex = 122, lastReadAt = 5L, downloadedChapters = 0), ChapterList.of(emptyList()), SiteInfo("Needs its file", online = false), shelfName = "Reading"))
        capture("novel-needs-file")
        page(
            online().copy(
                stats = NovelRichStats(views = 1_204_000, followers = 5_120, favorites = 1_900, ratingCount = 880, contentWarnings = listOf("Graphic violence"), advancedScores = listOf("Style" to 4.5f, "Story" to 4.7f)),
                rating = rating(ContentRating.NSFW, "Several chapters are explicit.", own = ContentRating.SAFE)
            ),
            tab = NovelTab.ABOUT
        )
        compose.onAllNodes(hasScrollToIndexAction())[0].performScrollToIndex(1)
        capture("novel-about")
        page(
            online().copy(
                reviews = ReviewsUi(
                    listOf(
                        NovelReview("1", "inkwright", 4.5f, "Slow, then not", "The first arc takes its time. Once the door opens for the third time it does not let go, and the clerk is a joy to follow.", "3 weeks ago"),
                        NovelReview("2", "paperlamp", 5f, "", "Hidden.", "2 months ago", containsSpoilers = true),
                        NovelReview("3", "a_reader", 3f, "Good but wordy", "I liked the city more than the people in it.", "1 year ago")
                    ), loadedOnce = true, mayHaveMore = true
                )
            ),
            tab = NovelTab.REVIEWS
        )
        compose.onAllNodes(hasScrollToIndexAction())[0].performScrollToIndex(1)
        capture("novel-reviews")
    }

    @Test
    fun choosingChapters() {
        page(online())
        compose.onAllNodes(hasScrollToIndexAction())[0].performScrollToIndex(44)
        settle()
        compose.onAllNodes(hasText("Chapter 45", substring = true) and hasClickAction())[0].performTouchInput { longClick(durationMillis = 800) }
        settle()
        compose.onAllNodes(hasText("Chapter 47", substring = true) and hasClickAction())[0].performClick()
        capture("novel-selecting")
    }

    @Test
    fun sheetsAndForms() {
        val ui = online()
        sheet("The Glass Sovereign") { NovelMenu(ui, alreadyRead = false, ask = {}, on = on) }
        capture("novel-menu")
        sheet("Save offline") { OfflineChoices(ui, on, onRemoveAll = {}) }
        capture("novel-save-offline")
        show { EditDetailsPage(ui.novel, null, wasEdited = true, onClose = {}, on = on) }
        capture("novel-edit")

        val now = book(4)
        fun candidate(name: String, count: Int, author: Boolean?) = SourceMigrationCandidate(
            book(if (count > 400) 4 else 9).copy(id = name, author = if (author == false) "Someone Else" else now.author, totalChapters = count), name, 1f, count, 420,
            if (count >= 420) MigrationEligibility.RECOMMENDED else MigrationEligibility.FEWER_CHAPTERS, author
        )
        val result = MoveSearch(listOf(candidate("Royal Road", 512, true), candidate("Scribble Hub", 96, false)), checks = listOf(SiteCheckNeeded("WebNovel", "https://example.org")))
        sheet("Move to another source") { MoveSearchContent(now, now.title, {}, {}, result, {}, {}) }
        capture("novel-move")
        sheet("Move to Scribble Hub?") { MoveConfirmContent(now, result.candidates[1], 420, true, {}, false, {}, {}) }
        capture("novel-move-confirm")

        val waiting = book(8, "tracked", 0).copy(lastReadChapterIndex = 122, author = "Unknown Author")
        val pick = LinkStep.Pick(listOf(book(8), book(9)))
        sheet(linkTitle(pick)) { LinkFileContent(waiting, pick, {}, {}, {}, {}) }
        capture("novel-link-pick")
        val confirm = LinkStep.Confirm(book(8), cameFromFile = true)
        sheet(linkTitle(confirm), fontScale = 1.3f) { LinkFileContent(waiting, confirm, {}, {}, {}, {}) }
        capture("novel-link-confirm-big-letters")
    }
}
