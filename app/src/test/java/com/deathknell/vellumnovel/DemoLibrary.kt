package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase

/** Made-up books for tests and pictures. No real title, author or text. */
object DemoLibrary {
    private val first = listOf("Ashen", "Hollow", "Iron", "Silent", "Crimson", "Ninth", "Last", "Drowned", "Glass", "Pale", "Clockwork", "Buried", "Endless", "Broken", "Midnight")
    private val second = listOf("Archivist", "Tower", "Sovereign", "Lantern", "Dungeon", "Regressor", "Warden", "Apothecary", "Hunter", "Garden", "Protocol", "Cultivator", "Station", "Contract", "Labyrinth")
    private val authors = listOf("M. K. Halvorsen", "Soraia Lin", "K. Takeda", "V. Ardent", "N. Bellweather", "A. Sato", "R. Okafor")

    fun title(i: Int): String = "The ${first[i % first.size]} ${second[(i / first.size + i) % second.size]}"

    fun novel(i: Int, now: Long = 1_798_540_800_000L): NovelEntity {
        val total = 40 + (i * 137) % 1500
        val started = i % 9 == 0
        return NovelEntity(
            id = "local_demo_$i",
            sourceId = "local",
            externalId = "demo_$i",
            title = title(i),
            author = authors[i % authors.size],
            synopsis = "A quiet clerk finds a door that was never on the plans, and every night it opens one floor lower.",
            tagsCsv = "Local,EPUB",
            status = "Local",
            categoryId = 1L,
            inLibrary = true,
            totalChapters = total,
            downloadedChapters = total,
            lastReadChapterIndex = if (started) total / 3 else 0,
            lastReadAt = if (started) now - i * 3_600_000L else 0L,
            addedAt = now - i * 60_000L,
            updatedAt = now - i * 60_000L,
            contentHash = "hash$i"
        )
    }

    /** [count] books, a few chapters each, and NSFW ratings on every fourth one. Returns the ids. */
    suspend fun seed(db: VellumDatabase, count: Int, chaptersEach: Int = 3, rate: Boolean = true): List<String> {
        val books = (0 until count).map { novel(it) }
        db.novelDao().upsertAll(books)
        for (b in books) {
            db.chapterDao().upsertAll((0 until chaptersEach).map { c ->
                ChapterEntity(
                    id = "${b.id}_ch_$c",
                    novelId = b.id,
                    chapterIndex = c,
                    title = "Chapter ${c + 1}: ${second[c % second.size]}",
                    cleanedContent = "Rain ticked against the tall windows.\n\nThe ledger on the desk was open at a page nobody had written.\n\n\"Well,\" he said, \"that is new.\"",
                    isDownloaded = true,
                    wordCount = 24
                )
            })
        }
        if (rate) for ((i, b) in books.withIndex()) {
            val r = when {
                i % 4 == 1 -> ContentRating.NSFW
                i % 23 == 7 -> ContentRating.UNSURE
                else -> ContentRating.SAFE
            }
            db.contentRatingDao().saveDetected(b.id, r.name, if (r == ContentRating.UNSURE) 45 else 90, "Made-up reason for a picture.", 1, 1L)
        }
        return books.map { it.id }
    }
}
