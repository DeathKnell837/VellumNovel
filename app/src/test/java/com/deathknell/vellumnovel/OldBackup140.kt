package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.local.BookmarkEntity
import com.deathknell.vellumnovel.data.local.CategoryEntity
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.ExtensionRepoEntity
import com.deathknell.vellumnovel.data.local.HighlightNoteEntity
import com.deathknell.vellumnovel.data.local.InstalledExtensionEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The backup file exactly as version 1.4.0 wrote it, field for field and with its spacing. */
@Serializable
data class OldBackup140(
    val version: Int = 1,
    val exportedAt: Long = 1_700_000_000_000L,
    val novels: List<NovelEntity> = emptyList(),
    val chapters: List<ChapterEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val highlights: List<HighlightNoteEntity> = emptyList(),
    val replaceRules: List<ReplaceRuleEntity> = emptyList(),
    val customFeeds: List<CustomFeedEntity> = emptyList(),
    val extensionRepos: List<ExtensionRepoEntity> = emptyList(),
    val installedExtensions: List<InstalledExtensionEntity> = emptyList()
) {
    fun toText(): String = json.encodeToString(serializer(), this)

    private companion object {
        val json = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
