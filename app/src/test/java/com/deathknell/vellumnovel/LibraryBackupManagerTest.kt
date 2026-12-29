package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.engine.LibraryBackupManager
import com.deathknell.vellumnovel.data.engine.VellumBackupSnapshot
import com.deathknell.vellumnovel.data.local.BookmarkEntity
import com.deathknell.vellumnovel.data.local.CategoryEntity
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryBackupManagerTest {

    @Test
    fun snapshotEncodesAndDecodesFaithfully() {
        val snapshot = VellumBackupSnapshot(
            novels = listOf(
                NovelEntity(id = "n1", sourceId = "scribblehub", externalId = "1342", title = "Lantern Shop Chronicles", inLibrary = true)
            ),
            categories = listOf(CategoryEntity(id = 1, name = "Reading", isSystem = true)),
            bookmarks = listOf(BookmarkEntity(novelId = "n1", chapterIndex = 2, paragraphIndex = 4, label = "Ch 3", excerpt = "Excerpt")),
            replaceRules = listOf(ReplaceRuleEntity(pattern = "old", replacement = "new", label = "Fix old")),
            customFeeds = listOf(CustomFeedEntity(name = "RR", url = "https://www.royalroad.com/fiction/syndication/21220", feedType = "RSS"))
        )
        val encoded = LibraryBackupManager.encodeSnapshot(snapshot)
        val decoded = LibraryBackupManager.decodeSnapshot(encoded)
        assertEquals(1, decoded.novels.size)
        assertEquals("Lantern Shop Chronicles", decoded.novels[0].title)
        assertEquals(1, decoded.bookmarks.size)
        assertEquals(1, decoded.replaceRules.size)
        assertEquals(1, decoded.customFeeds.size)
    }
}
