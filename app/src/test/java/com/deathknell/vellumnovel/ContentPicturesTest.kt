package com.deathknell.vellumnovel

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.deathknell.vellumnovel.data.content.ContentClassifier
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.ui.navigation.Routes
import com.deathknell.vellumnovel.ui.screens.more.ContentReviewScreen
import com.deathknell.vellumnovel.ui.screens.more.ContentScreen
import com.deathknell.vellumnovel.ui.screens.more.NsfwKindsScreen
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class ContentPicturesTest : PictureTestBase() {
    private val reasons = listOf(
        "Only one of 1480 chapters looks explicit.",
        "Many chapters are suggestive, none is plainly explicit.",
        "Its tags hint at mature content.\nThe chapters are suggestive but not plainly explicit.",
        "It is not in English, so the app cannot judge the text."
    )

    private fun seed(rated: Boolean = true) = runBlocking {
        val ids = DemoLibrary.seed(container.database, 195, rate = false)
        val long = container.database.novelDao().getById(ids[7])!!
        container.database.novelDao().upsert(long.copy(title = "I Opened a Quiet Tea House at the End of the Endless Tower and Now Every Floor Boss Wants a Table by the Window"))
        if (rated) ids.forEachIndexed { i, id ->
            val r = if (i % 16 == 7) ContentRating.UNSURE else if (i % 5 == 1) ContentRating.NSFW else ContentRating.SAFE
            val why = when (r) {
                ContentRating.UNSURE -> reasons[i / 16 % reasons.size]
                ContentRating.NSFW -> if (i % 3 == 0) "Its tags say it is for adults." else "Explicit scenes in ${3 + i % 40} of ${200 + i} chapters."
                else -> "No explicit scenes in any of its ${200 + i} chapters."
            }
            val sure = when (r) {
                ContentRating.UNSURE -> if (why == reasons[3]) 0 else 45
                ContentRating.NSFW -> 68 + i % 30
                else -> 97
            }
            container.database.contentRatingDao().saveDetected(id, r.name, sure, why, ContentClassifier.RULES_VERSION, i.toLong())
        }
        ids
    }

    private fun screen(theme: AppThemeMode = AppThemeMode.OBSIDIAN_INK) =
        show(Routes.MORE, themeMode = theme) { ContentScreen(container, {}, {}, {}, {}, {}) }

    private fun review(theme: AppThemeMode = AppThemeMode.OBSIDIAN_INK, start: ContentRating = ContentRating.UNSURE) {
        container.contentRatings.reviewStart = start
        show(Routes.MORE, themeMode = theme) { ContentReviewScreen(container, {}, {}, {}) }
    }

    private fun tap(text: String) {
        compose.onAllNodes(hasText(text)).onFirst().performClick()
        settle()
    }

    @Test fun notStarted() {
        seed(rated = false)
        screen()
        waitForText("Sort my books")
        capture("content_new")
    }

    @Test fun finished() {
        seed()
        screen()
        waitForText("Check these")
        capture("content_done")
        compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        capture("content_done_lower")
        screen(AppThemeMode.VELLUM_PAPER)
        waitForText("Check these")
        capture("content_done_light")
    }

    @Test fun scanning() {
        val ids = seed()
        runBlocking {
            // Books that need the longer look, so the page can be drawn while it runs.
            for (id in ids.take(60)) {
                val text = List(400) { "The rain had stopped and he walked to the old gate with a lamp in his hand." }.joinToString("\n")
                val rows = container.database.chapterDao().getChaptersOnce(id)
                container.database.chapterDao().upsertAll(rows.map { it.copy(cleanedContent = text) })
                container.database.contentRatingDao().saveDetected(id, "UNCHECKED", 0, "", 0, 0L)
            }
        }
        screen()
        waitForText("Go on sorting")
        capture("content_waiting")
        container.contentRatings.startScan()
        waitForText("Book ")
        capture("content_scanning")
        container.contentRatings.cancelScan()
    }

    @Test fun categories() {
        val ids = seed()
        runBlocking { container.nsfwKinds.put(ids.filterIndexed { i, _ -> i % 5 == 1 && i % 3 == 0 }, 1L, true) }
        show(Routes.MORE) { NsfwKindsScreen(container, {}, {}) }
        waitForText("reverse harem")
        capture("content_categories")
        tap("New category")
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("Vampires")
        settle()
        capture("content_category_new")
        tap("Make it")
        waitForText("Vampires")
    }

    @Test fun reviewPages() {
        seed()
        review()
        waitForText("could not decide")
        capture("content_review")
        compose.onAllNodes(hasText("NSFW", substring = false)).onFirst().performClick()
        settle()
        tap("Select")
        capture("content_review_nsfw_select")
        review(AppThemeMode.VELLUM_PAPER, ContentRating.NSFW)
        waitForText("least sure")
        capture("content_review_light")
        review()
        waitForText("could not decide")
        compose.onAllNodes(hasText("No tag"))[0].performClick()
        waitForText("Undo")
        capture("content_review_answered")
    }
}
