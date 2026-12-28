package com.deathknell.vellumnovel.data.engine

import com.deathknell.vellumnovel.data.local.CategoryEntity
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase

object SampleLibrarySeeder {

    suspend fun seedIfNeeded(db: VellumDatabase) {
        if (db.categoryDao().count() == 0) {
            db.categoryDao().insertAll(
                listOf(
                    CategoryEntity(id = 1L, name = "Reading", sortOrder = 0, isSystem = true),
                    CategoryEntity(id = 2L, name = "Plan to Read", sortOrder = 1, isSystem = true),
                    CategoryEntity(id = 3L, name = "Completed", sortOrder = 2, isSystem = true),
                    CategoryEntity(id = 4L, name = "On Hold", sortOrder = 3, isSystem = true),
                    CategoryEntity(id = 5L, name = "Dropped", sortOrder = 4, isSystem = true)
                )
            )
        }

        if (db.replaceRuleDao().count() == 0) {
            db.replaceRuleDao().insertAll(
                listOf(
                    ReplaceRuleEntity(
                        label = "Expand 'ch.' shorthand",
                        pattern = "\\bch\\.\\s*(\\d+)",
                        replacement = "Chapter $1",
                        isRegex = true,
                        ignoreCase = true,
                        enabled = false
                    ),
                    ReplaceRuleEntity(
                        label = "Normalize smart apostrophe",
                        pattern = "`",
                        replacement = "’",
                        isRegex = false,
                        ignoreCase = false,
                        enabled = false
                    ),
                    ReplaceRuleEntity(
                        label = "Strip bracketed Translator Notes",
                        pattern = "\\[(?:TL|TN):[^\\]]*\\]",
                        replacement = "",
                        isRegex = true,
                        ignoreCase = true,
                        enabled = false
                    )
                )
            )
        }

        if (db.customFeedDao().count() == 0) {
            db.customFeedDao().insertAll(
                listOf(
                    CustomFeedEntity(
                        name = "Royal Road: Mother of Learning",
                        url = "https://www.royalroad.com/fiction/syndication/21220",
                        feedType = "RSS",
                        enabled = true
                    ),
                    CustomFeedEntity(
                        name = "Project Gutenberg OPDS",
                        url = "https://www.gutenberg.org/ebooks/search.opds/?sort_order=downloads",
                        feedType = "OPDS",
                        enabled = true
                    )
                )
            )
        }

        if (db.novelDao().countAll() == 0) {
            val now = System.currentTimeMillis()
            val sampleNovelId = "seed_gift_of_magi"
            val ch1Raw = """One dollar and eighty-seven cents. That was all. And sixty cents of it was in pennies. Pennies saved one and two at a time by bulldozing the grocer and the vegetable man and the butcher until one's cheeks burned with the silent imputation of parsimony that such close dealing implied. Three times Della counted it. One dollar and eighty-seven cents. And the next day would be Christmas.

There was clearly nothing to do but flop down on the shabby little couch and howl. So Della did it. Which instigates the moral reflection that life is made up of sobs, sniffles, and smiles, with sniffles predominating.

While the mistress of the home is gradually subsiding from the first stage to the second, take a look at the home. A furnished flat at $8 per week. It did not exactly beggar description, but it certainly had that word on the lookout for the mendicancy squad.

Della finished her cry and attended to her cheeks with the powder rag. She stood by the window and looked out dully at a gray cat walking a gray fence in a gray backyard. Tomorrow would be Christmas Day, and she had only $1.87 with which to buy Jim a present. She had been saving every penny she could for months, with this result. Twenty dollars a week doesn't go far. Expenses had been greater than she had calculated. They always are.

Suddenly she whirled from the window and stood before the glass. Her eyes were shining brilliantly, but her face had lost its color within twenty seconds. Rapidly she pulled down her hair and let it fall to its full length.

Now, there were two possessions of the James Dillingham Youngs in which they both took a mighty pride. One was Jim's gold watch that had been his father's and his grandfather's. The other was Della's hair. So now Della's beautiful hair fell about her rippling and shining like a cascade of brown waters. It reached below her knee and made itself almost a garment for her."""

            val ch2Raw = """The door opened and Jim stepped in and closed it. He looked thin and very serious. Poor fellow, he was only twenty-two—and to be burdened with a family! He needed a new overcoat and he was without gloves.

Jim stopped inside the door, as immovable as a setter at the scent of quail. His eyes were fixed upon Della, and there was an expression in them that she could not read, and it terrified her. It was not anger, nor surprise, nor disapproval, nor horror, nor any of the sentiments that she had been prepared for. He simply stared at her fixedly with that peculiar expression on his face.

"Jim, darling," she cried, "don't look at me that way. I had my hair cut off and sold because I couldn't have lived through Christmas without giving you a present. It'll grow out again—you won't mind, will you? My hair grows awfully fast. Say 'Merry Christmas!' Jim, and let's be happy."

Jim drew a package from his overcoat pocket and threw it upon the table. White fingers and nimble tore at the string and paper. And then an ecstatic scream of joy; and then, alas! a quick feminine change to hysterical tears and wails, necessitating the immediate employment of all the comforting powers of the lord of the flat. For there lay The Combs—the set of combs, side and back, that Della had worshipped long in a Broadway window.

"I sold the watch to get the money to buy your combs," Jim said softly, smiling at last.

And here I have lamely related to you the uneventful chronicle of two foolish children in a flat who most unwisely sacrificed for each other the greatest treasures of their house. But in a last word to the wise of these days let it be said that of all who give gifts these two were the wisest. Everywhere they are wisest. They are the magi."""

            val ch3Result = AutoFixEngine.cleanChapter(AutoFixEngine.DEMO_BROKEN_SAMPLE, "Chapter 3: Auto-Fix Showcase")
            val ch1Result = AutoFixEngine.cleanChapter(ch1Raw, "Chapter 1: One Dollar and Eighty-Seven Cents")
            val ch2Result = AutoFixEngine.cleanChapter(ch2Raw, "Chapter 2: The Combs & The Watch")

            val novel = NovelEntity(
                id = sampleNovelId,
                sourceId = "gutenberg",
                externalId = "7256",
                title = "The Gift of the Magi",
                author = "O. Henry",
                synopsis = "Included offline starter classic. A tender Christmas story of Della and Jim, paired with an interactive Chapter 3 demonstrating VellumNovel's live Auto-Fix Engine.",
                coverUrl = "https://www.gutenberg.org/cache/epub/7256/pg7256.cover.medium.jpg",
                tagsCsv = "Classic,Short Story,Public Domain,Starter",
                status = "Completed",
                categoryId = 1L,
                inLibrary = true,
                totalChapters = 3,
                downloadedChapters = 3,
                lastReadChapterIndex = 0,
                lastReadParagraphIndex = 0,
                lastReadAt = now,
                addedAt = now,
                updatedAt = now,
                sourceUrl = "https://www.gutenberg.org/ebooks/7256",
                autoFixApplied = true,
                rating = 4.9f,
                language = "en"
            )

            db.novelDao().upsert(novel)
            db.chapterDao().upsertAll(
                listOf(
                    ChapterEntity(
                        id = "${sampleNovelId}_ch_0",
                        novelId = sampleNovelId,
                        chapterIndex = 0,
                        title = "Chapter 1: One Dollar and Eighty-Seven Cents",
                        rawContent = ch1Raw,
                        cleanedContent = ch1Result.cleanedText,
                        isDownloaded = true,
                        wordCount = ch1Result.wordCount,
                        autoFixCount = ch1Result.report.totalFixes,
                        updatedAt = now
                    ),
                    ChapterEntity(
                        id = "${sampleNovelId}_ch_1",
                        novelId = sampleNovelId,
                        chapterIndex = 1,
                        title = "Chapter 2: The Combs & The Watch",
                        rawContent = ch2Raw,
                        cleanedContent = ch2Result.cleanedText,
                        isDownloaded = true,
                        wordCount = ch2Result.wordCount,
                        autoFixCount = ch2Result.report.totalFixes,
                        updatedAt = now
                    ),
                    ChapterEntity(
                        id = "${sampleNovelId}_ch_2",
                        novelId = sampleNovelId,
                        chapterIndex = 2,
                        title = "Chapter 3: Auto-Fix Showcase",
                        rawContent = AutoFixEngine.DEMO_BROKEN_SAMPLE,
                        cleanedContent = ch3Result.cleanedText,
                        isDownloaded = true,
                        wordCount = ch3Result.wordCount,
                        autoFixCount = ch3Result.report.totalFixes,
                        updatedAt = now
                    )
                )
            )
        }
    }
}
