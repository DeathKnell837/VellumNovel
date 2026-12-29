package com.deathknell.vellumnovel.data.engine

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.withTransaction
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.migration.MigrationReconciler
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

data class LocalImportResult(
    val novel: NovelEntity,
    val contentSha256: String,
    val wasDuplicate: Boolean = false,
    val upgradedTracked: Boolean = false
)

class LocalBookImporter(
    private val context: Context,
    private val db: VellumDatabase
) {
    // Eliminates TOCTOU race when 2 parallel workers claim tracked cards or write covers/hashes simultaneously
    private val commitMutex = Mutex()

    suspend fun importUri(
        uri: Uri,
        config: AutoFixConfig,
        globalRules: List<ReplaceRuleEntity>,
        knownFileName: String? = null,
        knownMime: String? = null,
        targetNovelId: String? = null,
        skipIfHashExists: Boolean = true
    ): Result<NovelEntity> = importUriDetailed(
        uri = uri,
        config = config,
        globalRules = globalRules,
        knownFileName = knownFileName,
        knownMime = knownMime,
        targetNovelId = targetNovelId,
        skipIfHashExists = skipIfHashExists
    ).map { it.novel }

    suspend fun importFileDetailed(
        file: File,
        config: AutoFixConfig,
        globalRules: List<ReplaceRuleEntity>,
        targetNovelId: String? = null,
        skipIfHashExists: Boolean = true
    ): Result<LocalImportResult> = withContext(Dispatchers.IO) {
        try {
            if (!file.exists() || !file.isFile) error("File not found: ${file.name}")
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buf = ByteArray(32 * 1024)
                var read = input.read(buf)
                while (read != -1) {
                    digest.update(buf, 0, read)
                    read = input.read(buf)
                }
            }
            val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
            val ext = file.extension.lowercase()
            val guessedMime = when (ext) {
                "epub" -> "application/epub+zip"
                "fb2" -> "application/xml"
                "html", "htm" -> "text/html"
                "md" -> "text/markdown"
                else -> "text/plain"
            }
            importPreparedFile(file, file.name, guessedMime, sha256, config, globalRules, targetNovelId, skipIfHashExists)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importUriDetailed(
        uri: Uri,
        config: AutoFixConfig,
        globalRules: List<ReplaceRuleEntity>,
        knownFileName: String? = null,
        knownMime: String? = null,
        targetNovelId: String? = null,
        skipIfHashExists: Boolean = true
    ): Result<LocalImportResult> = withContext(Dispatchers.IO) {
        val tmpDir = File(context.cacheDir, "import_tmp").apply { mkdirs() }
        val tmpFile = File(tmpDir, "imp_${UUID.randomUUID().toString().take(12)}.bin")
        try {
            val fileName = knownFileName ?: resolveFileName(uri) ?: "Imported_Book"
            val mime = (knownMime ?: context.contentResolver.getType(uri).orEmpty()).lowercase()

            val digest = MessageDigest.getInstance("SHA-256")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tmpFile).use { out ->
                    val buf = ByteArray(32 * 1024)
                    var read = input.read(buf)
                    while (read != -1) {
                        digest.update(buf, 0, read)
                        out.write(buf, 0, read)
                        read = input.read(buf)
                    }
                }
            } ?: error("Could not read selected file.")

            val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
            importPreparedFile(tmpFile, fileName, mime, sha256, config, globalRules, targetNovelId, skipIfHashExists)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            tmpFile.delete()
        }
    }

    private suspend fun importPreparedFile(
        sourceFile: File,
        fileName: String,
        mime: String,
        sha256: String,
        config: AutoFixConfig,
        globalRules: List<ReplaceRuleEntity>,
        targetNovelId: String?,
        skipIfHashExists: Boolean
    ): Result<LocalImportResult> {
        if (skipIfHashExists && targetNovelId == null) {
            val dup = db.novelDao().getByContentHash(sha256)
            if (dup != null) {
                if (!dup.inLibrary) {
                    val restored = dup.copy(inLibrary = true, updatedAt = System.currentTimeMillis())
                    db.novelDao().upsert(restored)
                    return Result.success(LocalImportResult(restored, sha256, wasDuplicate = false))
                }
                return Result.success(LocalImportResult(dup, sha256, wasDuplicate = true))
            }
        }

        val baseTitle = fileName.substringBeforeLast('.')
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { "Imported Book" }
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val now = System.currentTimeMillis()

        // Parse heavily outside commitMutex for parallel speed
        var parsedTitle = baseTitle
        var parsedAuthor = "Local Import"
        var parsedSynopsis = ""
        var parsedLanguage = "en"
        var coverBytes: ByteArray? = null
        var defaultTags = "Local,TXT"
        var rawChapters: List<Triple<String, String, Pair<String, Pair<Int, Int>>>> // (title, raw, (cleaned, (words, fixes)))

        if (ext == "epub" || mime.contains("epub")) {
            val parsed = EpubParser.parseFile(sourceFile, defaultTitle = baseTitle, config = config, rules = globalRules)
            if (parsed.chapters.isEmpty()) error("No readable chapters found in EPUB (may be DRM-protected or image-only).")
            parsedTitle = parsed.title
            parsedAuthor = parsed.author
            parsedSynopsis = parsed.synopsis.ifBlank {
                if (parsed.autoHealedStructure) "Imported local EPUB (structure auto-healed by VellumNovel)." else "Imported local EPUB."
            }
            parsedLanguage = parsed.language
            coverBytes = parsed.coverBytes
            defaultTags = "Local,EPUB"
            rawChapters = parsed.chapters.map { ch ->
                Triple(ch.title, ch.rawHtml, ch.cleanedText to (ch.wordCount to ch.autoFixCount))
            }
        } else if (ext == "fb2") {
            val xml = ResilientHttpClient.decodeSmart(sourceFile.readBytes(), "application/xml")
            val doc = Jsoup.parse(xml, "", Parser.xmlParser())
            parsedTitle = doc.selectFirst("book-title")?.text()?.trim().takeUnless { it.isNullOrBlank() } ?: baseTitle
            parsedAuthor = doc.select("author").joinToString(", ") { a ->
                listOfNotNull(a.selectFirst("first-name")?.text(), a.selectFirst("last-name")?.text()).joinToString(" ").trim()
            }.ifBlank { "Unknown Author" }
            parsedSynopsis = "Imported FictionBook (.fb2)."
            defaultTags = "Local,FB2"
            val sections = doc.select("body > section")
            rawChapters = if (sections.isNotEmpty()) {
                sections.mapIndexed { idx, sec ->
                    val chTitle = sec.selectFirst("title")?.text()?.trim().takeUnless { it.isNullOrBlank() } ?: "Chapter ${idx + 1}"
                    val body = sec.select("p").joinToString("\n\n") { it.text() }
                    val cleaned = AutoFixEngine.cleanChapter(body, chTitle, config, globalRules)
                    Triple(chTitle, if (sections.size > 400) "" else body, cleaned.cleanedText to (cleaned.wordCount to cleaned.report.totalFixes))
                }
            } else {
                val body = doc.select("body p").joinToString("\n\n") { it.text() }
                val cleaned = AutoFixEngine.cleanChapter(body, parsedTitle, config, globalRules)
                listOf(Triple("Full Text", "", cleaned.cleanedText to (cleaned.wordCount to cleaned.report.totalFixes)))
            }
        } else {
            val rawText = ResilientHttpClient.decodeSmart(sourceFile.readBytes(), mime)
            val extracted = if (ext == "html" || ext == "htm") AutoFixEngine.extractHtmlToText(rawText) else rawText
            val splitChapters = ChapterAutoSplitter.splitAndClean(extracted, baseTitle, config, globalRules)
            if (splitChapters.isEmpty()) error("No readable text found in $fileName.")
            parsedSynopsis = "Imported from $fileName (${splitChapters.size} auto-detected chapters)."
            defaultTags = "Local,${ext.uppercase().ifBlank { "TXT" }}"
            rawChapters = splitChapters.map { (chTitle, raw, cleaned) ->
                Triple(chTitle, if (splitChapters.size > 400) "" else raw, cleaned.cleanedText to (cleaned.wordCount to cleaned.report.totalFixes))
            }
        }

        // Atomic serialized claim + cover write + Room commit
        return commitMutex.withLock {
            if (skipIfHashExists && targetNovelId == null) {
                val dup = db.novelDao().getByContentHash(sha256)
                if (dup != null) {
                    if (!dup.inLibrary) {
                        val restored = dup.copy(inLibrary = true, updatedAt = now)
                        db.novelDao().upsert(restored)
                        return@withLock Result.success(LocalImportResult(restored, sha256, wasDuplicate = false))
                    }
                    return@withLock Result.success(LocalImportResult(dup, sha256, wasDuplicate = true))
                }
            }

            val explicitTarget = targetNovelId?.let { db.novelDao().getById(it) }
            val trackedMatch = if (explicitTarget == null) {
                val tracked = db.novelDao().getTrackedNovels()
                MigrationReconciler.findMatchingTrackedNovel(parsedTitle, parsedAuthor, fileName, tracked)
            } else null

            val existingTarget = explicitTarget ?: trackedMatch
            val upgradedTracked = explicitTarget == null && trackedMatch != null
            val novelId = existingTarget?.id ?: "local_${sha256.take(14)}"
            val coverPath = EpubParser.saveCoverIfPresent(coverBytes, context.filesDir, novelId)
                ?: existingTarget?.localCoverPath

            val existingReadIndices = if (explicitTarget != null) {
                db.chapterDao().getChaptersOnce(novelId).filter { it.isRead }.map { it.chapterIndex }.toSet()
            } else emptySet()

            val hasStartedTarget = existingTarget != null && (existingTarget.lastReadAt > 0L || existingTarget.lastReadChapterIndex > 0)
            val chapterEntities = rawChapters.mapIndexed { idx, (chTitle, raw, cleanedTriple) ->
                val (cleanedText, counts) = cleanedTriple
                ChapterEntity(
                    id = "${novelId}_ch_$idx",
                    novelId = novelId,
                    chapterIndex = idx,
                    title = chTitle,
                    rawContent = raw,
                    cleanedContent = cleanedText,
                    isDownloaded = true,
                    isRead = idx in existingReadIndices || (hasStartedTarget && idx <= existingTarget!!.lastReadChapterIndex),
                    wordCount = counts.first,
                    autoFixCount = counts.second,
                    updatedAt = now
                )
            }

            val safeLastReadIdx = if (existingTarget != null && chapterEntities.isNotEmpty()) {
                existingTarget.lastReadChapterIndex.coerceIn(0, chapterEntities.lastIndex)
            } else 0

            val cleanedTags = if (existingTarget != null) {
                existingTarget.tags.filterNot { it.equals("Tracked", ignoreCase = true) }
                    .ifEmpty { defaultTags.split(",") }
                    .distinct()
                    .joinToString(",")
            } else defaultTags

            val existingSynIsPlaceholder = existingTarget?.synopsis?.contains("Tap Link Local EPUB", ignoreCase = true) == true
            val finalSynopsis = when {
                existingTarget != null && !existingSynIsPlaceholder && existingTarget.synopsis.length > parsedSynopsis.length -> existingTarget.synopsis
                else -> parsedSynopsis
            }

            val parsedNovel = (existingTarget ?: NovelEntity(
                id = novelId,
                sourceId = "local",
                externalId = "sha256_${sha256.take(16)}",
                title = parsedTitle,
                author = parsedAuthor,
                categoryId = 1L,
                inLibrary = true,
                addedAt = now
            )).copy(
                sourceId = if (existingTarget == null || existingTarget.sourceId == "tracked") "local" else existingTarget.sourceId,
                title = existingTarget?.title?.takeIf { it.isNotBlank() } ?: parsedTitle,
                author = existingTarget?.author?.takeIf { it.isNotBlank() && it != "Unknown Author" && it != "Local Import" } ?: parsedAuthor,
                synopsis = finalSynopsis,
                localCoverPath = coverPath,
                tagsCsv = cleanedTags,
                status = if (existingTarget == null || existingTarget.sourceId == "tracked") "Local" else existingTarget.status.ifBlank { "Local" },
                inLibrary = true,
                totalChapters = chapterEntities.size,
                downloadedChapters = chapterEntities.size,
                lastReadChapterIndex = safeLastReadIdx,
                updatedAt = now,
                autoFixApplied = true,
                language = parsedLanguage,
                contentHash = sha256
            )

            db.withTransaction {
                db.novelDao().upsert(parsedNovel)
                if (explicitTarget != null || upgradedTracked) {
                    db.chapterDao().deleteByNovelId(novelId)
                }
                chapterEntities.chunked(300).forEach { chunk ->
                    db.chapterDao().upsertAll(chunk)
                }
            }

            Result.success(LocalImportResult(parsedNovel, sha256, wasDuplicate = false, upgradedTracked = upgradedTracked))
        }
    }

    suspend fun importIntoExistingNovel(
        uri: Uri,
        targetNovelId: String,
        config: AutoFixConfig,
        globalRules: List<ReplaceRuleEntity>
    ): Result<NovelEntity> = importUri(
        uri = uri,
        config = config,
        globalRules = globalRules,
        targetNovelId = targetNovelId,
        skipIfHashExists = false
    )

    private fun resolveFileName(uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }
}
