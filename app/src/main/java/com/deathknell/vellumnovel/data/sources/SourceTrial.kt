package com.deathknell.vellumnovel.data.sources

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.OfflineException
import com.deathknell.vellumnovel.data.network.PlainError
import kotlinx.coroutines.CancellationException
import org.jsoup.Jsoup

/**
 * Tries a source the way a reader uses it: the list, a book page, its chapter list and one real chapter.
 * Only when all four work does the app say that a source works.
 */
data class SourceTrial(
    /** The first part that failed, or null when everything worked. */
    val failedAt: Step? = null,
    val error: Exception? = null,
    /** The site lists chapters for keeping track only, and has none to read. */
    val trackingOnly: Boolean = false,
    val novels: Int = 0,
    val chapters: Int = 0
) {
    enum class Step { LIST, BOOK, CHAPTERS, TEXT }

    val works: Boolean get() = failedAt == null && !trackingOnly

    /** What the health table keeps. Starts with [MARK], unless the site only wants its human check. */
    fun healthError(siteCheck: String): String? = when {
        works -> null
        trackingOnly -> TRACKING
        PlainError.siteCheck(error)?.adultQuestion == false -> siteCheck
        failedAt == Step.LIST && error != null -> PlainError.kind(error).name
        failedAt == Step.LIST -> PlainError.Kind.SITE_CHANGED.name
        else -> "$MARK$failedAt"
    }

    /** Which part failed, in plain words. */
    fun inWords(): String = when {
        trackingOnly -> "This site only keeps track of chapters. It has none to read."
        failedAt == null -> "The list, a novel's page, its chapters and a chapter's text all work."
        // The site's own answer says it all when not even the list came.
        failedAt == Step.LIST && error != null -> PlainError.of(error)
        else -> listOf(partWords(failedAt), error?.let(PlainError::of).orEmpty()).filter { it.isNotEmpty() }.joinToString(" ")
    }

    companion object {
        const val MARK = "TRIAL:"
        const val TRACKING = "${MARK}TRACKING"

        fun partWords(step: Step): String = when (step) {
            Step.LIST -> "The app can't find any novels on that page."
            Step.BOOK -> "The list of novels works, but a novel's own page doesn't open."
            Step.CHAPTERS -> "The novels show up, but the app can't find their chapters."
            Step.TEXT -> "The chapter list works, but a chapter doesn't open with its text."
        }

        private const val BOOKS_TO_TRY = 3
        private const val ENOUGH_WORDS = 40
        private val ONLY_TRACKS = Regex(
            "for tracking (?:purposes )?only|(?:does not|doesn't|do not|don't) host (?:any )?(?:novel )?(?:chapters|novels)|cannot be used to read novels",
            RegexOption.IGNORE_CASE
        )

        fun saysItOnlyTracks(pageText: String): Boolean = ONLY_TRACKS.containsMatchIn(pageText)

        suspend fun run(source: NovelSource): SourceTrial {
            val novels = try {
                source.browse(1)
            } catch (e: Exception) {
                return failed(Step.LIST, e)
            }
            if (novels.isEmpty()) return SourceTrial(Step.LIST)
            // One odd entry, such as a novel without free chapters, says nothing about the site.
            var best: SourceTrial? = null
            // An adult work may bring up a question that only the reader can answer, so those go last.
            for (novel in novels.sortedBy { source.isMature(it) == true }.take(BOOKS_TO_TRY)) {
                val got = tryBook(source, novel).copy(novels = novels.size)
                if (got.works || got.trackingOnly || PlainError.siteCheck(got.error)?.adultQuestion == false) return got
                if (best == null || got.failedAt!! > best.failedAt!!) best = got
            }
            return best!!
        }

        private suspend fun tryBook(source: NovelSource, novel: NovelEntity): SourceTrial {
            val details = try {
                source.loadDetails(novel)
            } catch (e: Exception) {
                return failed(Step.BOOK, e)
            }
            if (details.trackingOnly) return SourceTrial(Step.CHAPTERS, trackingOnly = true)
            val first = details.chapters.firstOrNull() ?: return SourceTrial(Step.CHAPTERS)
            val count = details.chapters.size
            if (!details.novel.epubUrl.isNullOrBlank()) {
                // A whole book: the file is what a reader would get.
                val file = try {
                    source.downloadFullEpub(details.novel)
                } catch (e: Exception) {
                    return failed(Step.TEXT, e).copy(chapters = count)
                }
                return if (file != null) SourceTrial(chapters = count) else SourceTrial(Step.TEXT, chapters = count)
            }
            val raw = try {
                source.fetchChapterRaw(
                    details.novel,
                    ChapterEntity("trial", details.novel.id, first.index, title = first.title, sourceUrl = first.sourceUrl)
                )
            } catch (e: Exception) {
                return failed(Step.TEXT, e).copy(chapters = count)
            }
            val words = Jsoup.parse(raw).text().split(' ').count { w -> w.any(Char::isLetter) }
            // Some first chapters are a picture or a short note, so a second one may speak for the site too.
            val enough = words >= ENOUGH_WORDS || details.chapters.getOrNull(1)?.let { next ->
                val again = try {
                    source.fetchChapterRaw(
                        details.novel,
                        ChapterEntity("trial", details.novel.id, next.index, title = next.title, sourceUrl = next.sourceUrl)
                    )
                } catch (e: Exception) {
                    return failed(Step.TEXT, e).copy(chapters = count)
                }
                Jsoup.parse(again).text().split(' ').count { w -> w.any(Char::isLetter) } >= ENOUGH_WORDS
            } == true
            return if (enough) SourceTrial(chapters = count) else SourceTrial(Step.TEXT, chapters = count)
        }

        private fun failed(step: Step, e: Exception): SourceTrial {
            if (e is CancellationException || e is OfflineException) throw e
            return SourceTrial(step, e)
        }
    }
}
