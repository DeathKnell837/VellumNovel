package com.deathknell.vellumnovel.data.engine

import android.content.Context
import android.os.Environment
import androidx.room.withTransaction
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.migration.DirectStorageScanner
import com.deathknell.vellumnovel.data.migration.MigrationReconciler
import com.deathknell.vellumnovel.data.migration.QuickNovelBackupParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

data class DuplicateNovelGroup(
    val keep: NovelEntity,
    val duplicates: List<NovelEntity>,
    val reason: String
)

data class DuplicateDownloadFile(
    val keepFile: File,
    val duplicateFiles: List<File>,
    val reclaimableBytes: Long
)

data class ReadDownloadFile(
    val file: File,
    val displayPath: String,
    val sizeBytes: Long,
    val matchedNovelId: String,
    val matchedTitle: String,
    val reason: String
)

data class FullCleanupReport(
    val duplicateGroups: List<DuplicateNovelGroup>,
    val duplicateDownloadFiles: List<DuplicateDownloadFile>,
    val readDownloadFiles: List<ReadDownloadFile>,
    val clearableCacheBytes: Long,
    val hasStorageAccess: Boolean
) {
    val totalDuplicateLibraryCount: Int get() = duplicateGroups.sumOf { it.duplicates.size }
    val totalDuplicateFileBytes: Long get() = duplicateDownloadFiles.sumOf { it.reclaimableBytes }
    val totalReadDownloadBytes: Long get() = readDownloadFiles.sumOf { it.sizeBytes }
    val totalReclaimableBytes: Long get() = totalDuplicateFileBytes + totalReadDownloadBytes + clearableCacheBytes
}

/**
 * "Auto-Fix Everything" engine:
 * 1. Detects & merges duplicate novels inside the Room library (by contentHash or normalized title)
 * 2. Detects exact duplicate EPUB/FB2/TXT files inside Download/ & Download/Epub/ (SHA-256)
 * 3. Detects already-read / Completed novels sitting in Download/ & Download/Epub/ for safe 1-tap deletion
 */
object LibraryCleanupEngine {

    suspend fun scanAll(
        context: Context,
        db: VellumDatabase,
        rootDir: File = Environment.getExternalStorageDirectory(),
        hasStorageAccessOverride: Boolean? = null
    ): FullCleanupReport = withContext(Dispatchers.IO) {
        val libraryNovels = db.novelDao().getLibraryOnce()
        val duplicateGroups = findDuplicateNovelGroups(libraryNovels)
        val cacheBytes = runCatching { db.chapterDao().estimateClearableTextCacheBytes() }.getOrDefault(0L) +
            dirSize(File(context.cacheDir, "coil_cover_cache")) +
            dirSize(File(context.cacheDir, "import_tmp"))

        val hasAccess = hasStorageAccessOverride ?: DirectStorageScanner.hasAllFilesPermission(context)
        if (!hasAccess) {
            return@withContext FullCleanupReport(
                duplicateGroups = duplicateGroups,
                duplicateDownloadFiles = emptyList(),
                readDownloadFiles = emptyList(),
                clearableCacheBytes = cacheBytes,
                hasStorageAccess = false
            )
        }

        val scan = DirectStorageScanner.scanStorage(rootDir)
        val bookFiles = scan.folders.flatMap { it.files }
        val dupFiles = findDuplicateDownloadFiles(bookFiles)
        val readFiles = findReadDownloadFiles(bookFiles, libraryNovels, rootDir)

        FullCleanupReport(
            duplicateGroups = duplicateGroups,
            duplicateDownloadFiles = dupFiles,
            readDownloadFiles = readFiles,
            clearableCacheBytes = cacheBytes,
            hasStorageAccess = true
        )
    }

    fun findDuplicateNovelGroups(novels: List<NovelEntity>): List<DuplicateNovelGroup> {
        val used = mutableSetOf<String>()
        val groups = mutableListOf<DuplicateNovelGroup>()

        // 1. Exact SHA-256 content hash duplicates
        novels.filter { !it.contentHash.isNullOrBlank() }
            .groupBy { it.contentHash!! }
            .values
            .filter { it.size > 1 }
            .forEach { cluster ->
                val ranked = rankNovels(cluster)
                groups.add(
                    DuplicateNovelGroup(
                        keep = ranked.first(),
                        duplicates = ranked.drop(1),
                        reason = "Identical file content (SHA-256)"
                    )
                )
                cluster.forEach { used.add(it.id) }
            }

        // 2. Normalized title duplicates (excluding already grouped IDs)
        novels.filter { it.id !in used }
            .groupBy { MigrationReconciler.normalizeTitle(it.title) }
            .filter { (key, list) -> key.length >= 3 && list.size > 1 }
            .values
            .forEach { cluster ->
                val ranked = rankNovels(cluster)
                groups.add(
                    DuplicateNovelGroup(
                        keep = ranked.first(),
                        duplicates = ranked.drop(1),
                        reason = "Same title (${ranked.first().title})"
                    )
                )
            }

        return groups.sortedByDescending { it.duplicates.size }
    }

    private fun rankNovels(cluster: List<NovelEntity>): List<NovelEntity> =
        cluster.sortedWith(
            compareByDescending<NovelEntity> { it.sourceId != "tracked" }
                .thenByDescending { it.downloadedChapters }
                .thenByDescending { it.totalChapters }
                .thenByDescending { it.lastReadAt }
                .thenByDescending { it.rating }
                .thenBy { it.addedAt }
        )

    fun findDuplicateDownloadFiles(files: List<File>): List<DuplicateDownloadFile> {
        val bySize = files.filter { it.isFile && it.length() > 0L }.groupBy { it.length() }
        val result = mutableListOf<DuplicateDownloadFile>()
        for ((size, sameSizeFiles) in bySize) {
            if (sameSizeFiles.size < 2) continue
            val byHash = sameSizeFiles.groupBy { sha256Of(it) }
            for ((hash, dupes) in byHash) {
                if (hash.isBlank() || dupes.size < 2) continue
                // Prefer keeping files inside Download/Epub or oldest canonical copy
                val sorted = dupes.sortedWith(
                    compareByDescending<File> { it.parentFile?.name.equals("Epub", ignoreCase = true) }
                        .thenBy { it.name.length }
                        .thenBy { it.absolutePath }
                )
                val toRemove = sorted.drop(1)
                result.add(
                    DuplicateDownloadFile(
                        keepFile = sorted.first(),
                        duplicateFiles = toRemove,
                        reclaimableBytes = size * toRemove.size
                    )
                )
            }
        }
        return result.sortedByDescending { it.reclaimableBytes }
    }

    fun findReadDownloadFiles(
        files: List<File>,
        novels: List<NovelEntity>,
        rootDir: File
    ): List<ReadDownloadFile> {
        val finishedNovels = novels.filter { n ->
            n.categoryId == 3L ||
                (n.totalChapters > 0 && n.readChapterCount >= n.totalChapters) ||
                (n.status.equals("Completed", ignoreCase = true) && n.unreadChapters == 0 && n.lastReadAt > 0L)
        }
        if (finishedNovels.isEmpty()) return emptyList()

        val byHash = finishedNovels.filter { !it.contentHash.isNullOrBlank() }.associateBy { it.contentHash!! }
        val rootCanonical = DirectStorageScanner.safeCanonical(rootDir)
        val matched = mutableListOf<ReadDownloadFile>()

        for (file in files) {
            if (!file.isFile || file.length() <= 0L) continue
            val fileHash = if (byHash.isNotEmpty()) sha256Of(file) else ""
            val hashMatch = if (fileHash.isNotBlank()) byHash[fileHash] else null

            val titleMatch = if (hashMatch == null) {
                val base = file.nameWithoutExtension
                val sanitized = QuickNovelBackupParser.sanitizeFilename(base).lowercase()
                val norm = MigrationReconciler.normalizeTitle(base)
                finishedNovels.firstOrNull { n ->
                    val nSan = QuickNovelBackupParser.sanitizeFilename(n.title).lowercase()
                    val nNorm = MigrationReconciler.normalizeTitle(n.title)
                    (sanitized.length >= 3 && sanitized == nSan) || (norm.length >= 3 && norm == nNorm)
                }
            } else null

            val novel = hashMatch ?: titleMatch ?: continue
            val reason = when {
                novel.categoryId == 3L -> "In Completed shelf"
                novel.totalChapters > 0 && novel.readChapterCount >= novel.totalChapters ->
                    "Finished (${novel.readChapterCount}/${novel.totalChapters} ch)"
                else -> "Completed & fully read"
            }
            matched.add(
                ReadDownloadFile(
                    file = file,
                    displayPath = DirectStorageScanner.relativePath(rootCanonical, file),
                    sizeBytes = file.length(),
                    matchedNovelId = novel.id,
                    matchedTitle = novel.title,
                    reason = reason
                )
            )
        }
        return matched.sortedByDescending { it.sizeBytes }
    }

    suspend fun mergeAndRemoveLibraryDuplicates(
        db: VellumDatabase,
        groups: List<DuplicateNovelGroup>
    ): Int = withContext(Dispatchers.IO) {
        var removedCount = 0
        for (group in groups) {
            val all = listOf(group.keep) + group.duplicates
            val merged = group.keep.copy(
                author = all.firstOrNull { it.author.isNotBlank() && it.author != "Unknown Author" && it.author != "Local Import" }?.author
                    ?: group.keep.author,
                synopsis = all.maxByOrNull { it.synopsis.length }?.synopsis ?: group.keep.synopsis,
                coverUrl = all.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl ?: group.keep.coverUrl,
                localCoverPath = all.firstOrNull { !it.localCoverPath.isNullOrBlank() }?.localCoverPath ?: group.keep.localCoverPath,
                tagsCsv = all.flatMap { it.tags }.distinct().take(12).joinToString(","),
                lastReadChapterIndex = all.maxOf { it.lastReadChapterIndex },
                lastReadAt = all.maxOf { it.lastReadAt },
                rating = all.maxOf { it.rating },
                userNotes = all.map { it.userNotes.trim() }.filter { it.isNotBlank() }.distinct().joinToString("\n\n"),
                inLibrary = true,
                updatedAt = System.currentTimeMillis()
            )
            db.withTransaction {
                db.novelDao().upsert(merged)
                for (dup in group.duplicates) {
                    db.bookmarkDao().migrateNovelId(dup.id, merged.id)
                    db.highlightDao().migrateNovelId(dup.id, merged.id)
                    db.replaceRuleDao().migrateNovelId(dup.id, merged.id)
                    db.importLedgerDao().deleteByNovelId(dup.id)
                    db.chapterDao().deleteByNovelId(dup.id)
                    db.novelDao().deleteById(dup.id)
                    removedCount++
                }
            }
        }
        removedCount
    }

    suspend fun deleteDownloadFiles(
        files: List<File>,
        db: VellumDatabase? = null,
        alsoRemoveNovelIds: Set<String> = emptySet()
    ): Pair<Int, Long> = withContext(Dispatchers.IO) {
        var deleted = 0
        var bytesFreed = 0L
        for (file in files) {
            val size = runCatching { file.length() }.getOrDefault(0L)
            if (file.exists() && runCatching { file.delete() }.getOrDefault(false)) {
                deleted++
                bytesFreed += size
            }
        }
        if (db != null && alsoRemoveNovelIds.isNotEmpty()) {
            db.novelDao().removeFromLibrary(alsoRemoveNovelIds.toList())
        }
        deleted to bytesFreed
    }

    private fun sha256Of(file: File): String = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(32 * 1024)
            var n = input.read(buf)
            while (n != -1) {
                digest.update(buf, 0, n)
                n = input.read(buf)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrDefault("")

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return runCatching { dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } }.getOrDefault(0L)
    }
}
