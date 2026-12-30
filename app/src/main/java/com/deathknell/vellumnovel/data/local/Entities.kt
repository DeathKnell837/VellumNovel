package com.deathknell.vellumnovel.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "novels",
    indices = [
        Index(value = ["sourceId", "externalId"], unique = true),
        Index(value = ["inLibrary"]),
        Index(value = ["categoryId"]),
        Index(value = ["contentHash"])
    ]
)
data class NovelEntity(
    @PrimaryKey val id: String,
    val sourceId: String,
    val externalId: String,
    val title: String,
    val author: String = "Unknown Author",
    val synopsis: String = "",
    val coverUrl: String? = null,
    val localCoverPath: String? = null,
    val tagsCsv: String = "",
    val status: String = "Completed",
    val categoryId: Long = 1L,
    val inLibrary: Boolean = false,
    val totalChapters: Int = 0,
    val downloadedChapters: Int = 0,
    val lastReadChapterIndex: Int = 0,
    val lastReadParagraphIndex: Int = 0,
    val lastReadAt: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val sourceUrl: String = "",
    val epubUrl: String? = null,
    val audioFeedUrl: String? = null,
    val userNotes: String = "",
    val autoFixApplied: Boolean = false,
    val rating: Float = 0f,
    val language: String = "en",
    val contentHash: String? = null
) {
    val tags: List<String>
        get() = tagsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }

    val effectiveCover: String?
        get() = localCoverPath?.takeIf { it.isNotBlank() } ?: coverUrl?.takeIf { it.isNotBlank() }

    val progressFraction: Float
        get() = when {
            totalChapters <= 0 -> 0f
            lastReadAt <= 0L && lastReadChapterIndex <= 0 -> 0f
            else -> ((lastReadChapterIndex + 1).toFloat() / totalChapters).coerceIn(0f, 1f)
        }

    val readChapterCount: Int
        get() = when {
            totalChapters <= 0 -> 0
            lastReadAt <= 0L && lastReadChapterIndex <= 0 -> 0
            else -> (lastReadChapterIndex + 1).coerceIn(0, totalChapters)
        }

    val unreadChapters: Int
        get() = (totalChapters - readChapterCount).coerceAtLeast(0)

    val isTrackedOnly: Boolean
        get() = sourceId == "tracked" && downloadedChapters == 0
}

@Serializable
@Entity(
    tableName = "chapters",
    indices = [
        Index(value = ["novelId", "chapterIndex"], unique = true),
        Index(value = ["novelId"])
    ]
)
data class ChapterEntity(
    @PrimaryKey val id: String,
    val novelId: String,
    val chapterIndex: Int,
    val title: String,
    val sourceUrl: String = "",
    val audioUrl: String? = null,
    val audioDurationSec: Int = 0,
    val rawContent: String = "",
    val cleanedContent: String = "",
    val isDownloaded: Boolean = false,
    val isRead: Boolean = false,
    val wordCount: Int = 0,
    val autoFixCount: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val displayContent: String
        get() = cleanedContent.ifBlank { rawContent }
}

@Serializable
@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val sortOrder: Int = 0,
    val isSystem: Boolean = false
)

@Serializable
@Entity(tableName = "bookmarks", indices = [Index(value = ["novelId"])])
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val novelId: String,
    val chapterIndex: Int,
    val paragraphIndex: Int,
    val label: String,
    val excerpt: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "highlights", indices = [Index(value = ["novelId"])])
data class HighlightNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val novelId: String,
    val chapterIndex: Int,
    val paragraphIndex: Int,
    val quoteText: String,
    val noteText: String = "",
    val colorHex: String = "#E8B86D",
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "replace_rules", indices = [Index(value = ["novelId"])])
data class ReplaceRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val novelId: String? = null,
    val pattern: String,
    val replacement: String,
    val isRegex: Boolean = false,
    val ignoreCase: Boolean = true,
    val enabled: Boolean = true,
    val label: String = ""
)

@Serializable
@Entity(tableName = "reading_sessions", indices = [Index(value = ["dateIso"]), Index(value = ["novelId"])])
data class ReadingSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val novelId: String,
    val dateIso: String,
    val durationSeconds: Long,
    val wordsRead: Int,
    val chaptersCompleted: Int = 0,
    val timestamp: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "custom_feeds")
data class CustomFeedEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val url: String,
    val feedType: String = "OPDS", // "OPDS" or "RSS"
    val username: String = "",
    val password: String = "",
    val lastSyncedAt: Long = 0L,
    val enabled: Boolean = true
)

@Serializable
@Entity(
    tableName = "extension_repos",
    indices = [Index(value = ["url"], unique = true)]
)
data class ExtensionRepoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val url: String,
    val description: String = "",
    val sourceCount: Int = 0,
    val lastSyncedAt: Long = 0L,
    val lastError: String? = null,
    val enabled: Boolean = true
)

@Serializable
@Entity(tableName = "installed_extensions")
data class InstalledExtensionEntity(
    @PrimaryKey val id: String,
    val name: String,
    val version: Int = 1,
    val lang: String = "en",
    val baseUrl: String,
    val repoUrl: String = "",
    val specJson: String,
    val enabled: Boolean = true,
    val installedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "source_health")
data class SourceHealthEntity(
    @PrimaryKey val sourceId: String,
    val displayName: String,
    val status: String = "UNKNOWN", // "HEALTHY", "SLOW", "DEGRADED", "UNKNOWN"
    val lastLatencyMs: Long = 0L,
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val lastError: String? = null,
    val lastCheckedAt: Long = 0L
)

@Entity(tableName = "dictionary_cache")
data class DictionaryCacheEntity(
    @PrimaryKey val word: String,
    val phonetic: String = "",
    val partOfSpeech: String = "",
    val definition: String,
    val example: String = "",
    val cachedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "import_ledger", indices = [Index(value = ["contentSha256"])])
data class ImportLedgerEntity(
    @PrimaryKey val fingerprint: String,
    val contentSha256: String = "",
    val novelId: String = "",
    val fileName: String = "",
    val status: String = "COMPLETED", // "COMPLETED", "FAILED", "SKIPPED"
    val errorMsg: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Where a book belongs: suitable for anyone, NSFW, or not clear yet.
 * [detected] is what the app worked out. [userChoice] is what the reader said, and it always wins.
 * It sits in its own table so saving a novel again can never touch the reader's choice.
 */
@Serializable
@Entity(tableName = "content_ratings", indices = [Index(value = ["detected"])])
data class ContentRatingEntity(
    @PrimaryKey val novelId: String,
    val detected: String = ContentRating.UNCHECKED.name,
    val confidence: Int = 0, // 0..100
    val reasons: String = "", // short plain sentences, one a line
    val userChoice: String? = null, // null, "SAFE" or "NSFW"
    val rulesVersion: Int = 0,
    val checkedAt: Long = 0L
) {
    val effective: ContentRating
        get() = ContentRating.of(userChoice) ?: ContentRating.of(detected) ?: ContentRating.UNCHECKED
}

enum class ContentRating {
    SAFE, NSFW, UNSURE, UNCHECKED;

    companion object {
        fun of(name: String?): ContentRating? = entries.firstOrNull { it.name == name }
    }
}

/** One of the reader's own categories for NSFW books, such as Harem. All of them can be renamed, changed and deleted. */
@Serializable
@Entity(tableName = "nsfw_kinds")
data class NsfwKindEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    /** The app puts a book here when it says one of these, with commas between them. Empty: only the reader fills it. */
    val words: String = "",
    /** "FEW" or "MANY" goes by how much of the book is explicit. Empty for all others. */
    val rule: String = "",
    val sortOrder: Int = 0
) {
    val fillsItself: Boolean get() = words.isNotBlank() || rule.isNotEmpty()

    companion object {
        const val FEW = "FEW"
        const val MANY = "MANY"
    }
}

/** What is known about one book and one category. A book can be in several. No row: nobody has looked yet. */
@Serializable
@Entity(tableName = "nsfw_kind_marks", primaryKeys = ["kindId", "novelId"], indices = [Index(value = ["novelId"])])
data class NsfwKindMarkEntity(
    val kindId: Long,
    val novelId: String,
    val state: String
) {
    val isIn: Boolean get() = state == YES || state == APP
    val isAnswer: Boolean get() = state == YES || state == NO

    companion object {
        /** The reader's own answers. The app never changes these two. */
        const val YES = "YES"
        const val NO = "NO"
        /** What the app found. */
        const val APP = "APP"
        const val MISS = "MISS"
    }
}

/** Novels the reader has already read, so Discover can leave them out. */
@Serializable
@Entity(tableName = "read_titles")
data class ReadTitleEntity(
    @PrimaryKey val titleKey: String, // normalized title, see ReadTitleMatcher
    val title: String,
    val author: String = "",
    val origin: String = "MANUAL", // "MANUAL", "LIBRARY" or "IMPORT"
    val addedAt: Long = System.currentTimeMillis()
)

/** A chapter that turned up after the novel was already saved. Feeds the New chapters list. */
@Serializable
@Entity(tableName = "chapter_updates", indices = [Index(value = ["foundAt"]), Index(value = ["novelId"])])
data class ChapterUpdateEntity(
    @PrimaryKey val chapterId: String,
    val novelId: String,
    val foundAt: Long
)

/** A chapter without its text. Lists use this, so opening a long book stays quick. */
data class ChapterRow(
    val id: String,
    val novelId: String,
    val chapterIndex: Int,
    val title: String,
    val sourceUrl: String,
    val isDownloaded: Boolean,
    val isRead: Boolean,
    val wordCount: Int,
    val updatedAt: Long
)

data class RecentChapterUpdate(
    val chapterId: String,
    val novelId: String,
    val novelTitle: String,
    val coverUrl: String?,
    val localCoverPath: String?,
    val sourceId: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val isDownloaded: Boolean,
    val isRead: Boolean,
    val updatedAt: Long
)

data class ChapterTitleRef(
    val chapterIndex: Int,
    val title: String
)

data class DailyReadingTotal(
    val dateIso: String,
    val totalSeconds: Long,
    val totalWords: Int
)
