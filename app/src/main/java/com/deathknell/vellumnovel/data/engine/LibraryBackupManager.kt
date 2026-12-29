package com.deathknell.vellumnovel.data.engine

import com.deathknell.vellumnovel.data.local.BookmarkEntity
import com.deathknell.vellumnovel.data.local.CategoryEntity
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.ExtensionRepoEntity
import com.deathknell.vellumnovel.data.local.HighlightNoteEntity
import com.deathknell.vellumnovel.data.local.InstalledExtensionEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class VellumBackupSnapshot(
    val version: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val novels: List<NovelEntity> = emptyList(),
    val chapters: List<ChapterEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val highlights: List<HighlightNoteEntity> = emptyList(),
    val replaceRules: List<ReplaceRuleEntity> = emptyList(),
    val customFeeds: List<CustomFeedEntity> = emptyList(),
    val extensionRepos: List<ExtensionRepoEntity> = emptyList(),
    val installedExtensions: List<InstalledExtensionEntity> = emptyList()
)

object LibraryBackupManager {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeSnapshot(snapshot: VellumBackupSnapshot): String = json.encodeToString(snapshot)

    fun decodeSnapshot(rawJson: String): VellumBackupSnapshot = json.decodeFromString(rawJson)

    suspend fun exportFromDatabase(db: VellumDatabase): String {
        val libraryNovels = db.novelDao().getLibraryOnce()
        val libraryIds = libraryNovels.map { it.id }.toSet()
        // Keep chapter metadata for all library novels (exclude massive raw HTML to keep backup nimble)
        val chapters = db.chapterDao().getAllOnce()
            .filter { it.novelId in libraryIds }
            .map { ch ->
                if (ch.rawContent.length > 40_000) ch.copy(rawContent = "") else ch
            }
        val snapshot = VellumBackupSnapshot(
            novels = libraryNovels,
            chapters = chapters,
            categories = db.categoryDao().getAllOnce(),
            bookmarks = db.bookmarkDao().getAllOnce(),
            highlights = db.highlightDao().getAllOnce(),
            replaceRules = db.replaceRuleDao().getAllOnce(),
            customFeeds = db.customFeedDao().getAllOnce(),
            extensionRepos = db.extensionRepoDao().getAllOnce(),
            installedExtensions = db.installedExtensionDao().getAllOnce()
        )
        return encodeSnapshot(snapshot)
    }

    suspend fun restoreIntoDatabase(db: VellumDatabase, rawJson: String): Int {
        val snapshot = decodeSnapshot(rawJson)
        if (snapshot.categories.isNotEmpty()) db.categoryDao().insertAll(snapshot.categories)
        if (snapshot.novels.isNotEmpty()) db.novelDao().upsertAll(snapshot.novels)
        if (snapshot.chapters.isNotEmpty()) db.chapterDao().upsertAll(snapshot.chapters)
        if (snapshot.bookmarks.isNotEmpty()) db.bookmarkDao().insertAll(snapshot.bookmarks)
        if (snapshot.highlights.isNotEmpty()) db.highlightDao().insertAll(snapshot.highlights)
        if (snapshot.replaceRules.isNotEmpty()) db.replaceRuleDao().insertAll(snapshot.replaceRules)
        if (snapshot.customFeeds.isNotEmpty()) db.customFeedDao().insertAll(snapshot.customFeeds)
        if (snapshot.extensionRepos.isNotEmpty()) db.extensionRepoDao().insertAll(snapshot.extensionRepos)
        if (snapshot.installedExtensions.isNotEmpty()) db.installedExtensionDao().upsertAll(snapshot.installedExtensions)
        return snapshot.novels.size
    }
}
