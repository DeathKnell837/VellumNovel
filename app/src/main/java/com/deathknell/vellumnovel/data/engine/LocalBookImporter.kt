package com.deathknell.vellumnovel.data.engine

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.withTransaction
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.local.Shelves
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.local.wasOpened
import com.deathknell.vellumnovel.data.migration.MigrationReconciler
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID

data class LocalImportResult(
    val novel: NovelEntity,
    val contentSha256: String,
    val wasDuplicate: Boolean = false,
    val upgradedTracked: Boolean = false
)

/** Adds one book file to the library. Every failure is a [BookImportException] with a plain message. */
class LocalBookImporter(
    private val context: Context,
    private val db: VellumDatabase
) {
    /** Two books are read side by side, but only one is matched and saved at a time. */
    private val commitMutex = Mutex()

    private class Request(
        val fileName: String,
        val mime: String,
        val sha256: String,
        val config: AutoFixConfig,
        val rules: List<ReplaceRuleEntity>,
        val targetNovelId: String?,
        val skipIfHashExists: Boolean
    ) {
        val matchLibrary get() = skipIfHashExists && targetNovelId == null
        val extension = fileName.substringAfterLast('.', "").lowercase()
        val baseTitle = fileName.substringBeforeLast('.').replace('_', ' ').replace(Regex("\\s+"), " ").trim().ifBlank { "Untitled book" }
    }

    suspend fun importUri(
        uri: Uri,
        config: AutoFixConfig,
        globalRules: List<ReplaceRuleEntity>,
        knownFileName: String? = null,
        knownMime: String? = null,
        targetNovelId: String? = null,
        skipIfHashExists: Boolean = true
    ): Result<NovelEntity> =
        importUriDetailed(uri, config, globalRules, knownFileName, knownMime, targetNovelId, skipIfHashExists).map { it.novel }

    suspend fun importIntoExistingNovel(
        uri: Uri,
        targetNovelId: String,
        config: AutoFixConfig,
        globalRules: List<ReplaceRuleEntity>
    ): Result<NovelEntity> = importUri(uri, config, globalRules, targetNovelId = targetNovelId, skipIfHashExists = false)

    suspend fun importFileDetailed(
        file: File,
        config: AutoFixConfig,
        globalRules: List<ReplaceRuleEntity>,
        targetNovelId: String? = null,
        skipIfHashExists: Boolean = true
    ): Result<LocalImportResult> = guarded {
        val sha256 = file.inputStream().use { copyAndHash(it, null) }
        importPreparedFile(file, Request(file.name, "", sha256, config, globalRules, targetNovelId, skipIfHashExists))
    }

    suspend fun importUriDetailed(
        uri: Uri,
        config: AutoFixConfig,
        globalRules: List<ReplaceRuleEntity>,
        knownFileName: String? = null,
        knownMime: String? = null,
        targetNovelId: String? = null,
        skipIfHashExists: Boolean = true
    ): Result<LocalImportResult> = guarded {
        val copy = tempFile()
        try {
            val fileName = knownFileName ?: resolveFileName(uri) ?: "Untitled book"
            val mime = (knownMime ?: context.contentResolver.getType(uri).orEmpty()).lowercase()
            val input = context.contentResolver.openInputStream(uri) ?: throw BookImportException("The phone did not let the app open it.")
            val sha256 = input.use { source -> copy.outputStream().use { copyAndHash(source, it) } }
            importPreparedFile(copy, Request(fileName, mime, sha256, config, globalRules, targetNovelId, skipIfHashExists))
        } finally {
            copy.delete()
        }
    }

    private suspend fun guarded(block: suspend () -> LocalImportResult): Result<LocalImportResult> = withContext(Dispatchers.IO) {
        try {
            Result.success(block())
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(BookImportException.from(e))
        } catch (e: OutOfMemoryError) {
            Result.failure(BookImportException.from(e))
        }
    }

    private suspend fun importPreparedFile(file: File, request: Request): LocalImportResult {
        var refillId: String? = null
        if (request.matchLibrary) {
            db.novelDao().getByContentHash(request.sha256)?.let { known ->
                // After "free up space" a removed book is still known but its text is gone, so it is read again.
                if (db.chapterDao().countDownloaded(known.id) > 0) return bringBack(known, request.sha256)
                refillId = known.id
            }
        }

        val job = currentCoroutineContext()
        val stage = ChapterStage(tempFile())
        return stage.use {
            val info = readChapters(file, request) { chapter ->
                job.ensureActive()
                stage.add(chapter)
            }
            if (stage.count == 0) throw BookImportException(BookImportException.NO_TEXT)
            commitMutex.withLock { save(info, stage, request, request.targetNovelId ?: refillId) }
        }
    }

    private suspend fun bringBack(known: NovelEntity, sha256: String): LocalImportResult {
        if (known.inLibrary) return LocalImportResult(known, sha256, wasDuplicate = true)
        val shelf = if (known.categoryId == Shelves.READING && !known.wasOpened) Shelves.PLAN_TO_READ else known.categoryId
        val now = System.currentTimeMillis()
        db.novelDao().setLibraryState(known.id, true, shelf, now)
        return LocalImportResult(known.copy(inLibrary = true, categoryId = shelf, addedAt = now), sha256)
    }

    private fun readChapters(file: File, request: Request, onChapter: (ParsedEpubChapter) -> Unit): EpubInfo {
        val ext = request.extension
        val config = request.config
        val rules = request.rules
        return when {
            ext == "epub" || request.mime.contains("epub") -> EpubParser.readBook(file, request.baseTitle, config, rules, onChapter)
            ext == "fb2" -> readFb2(file, request, onChapter)
            else -> {
                val text = ResilientHttpClient.decodeSmart(file.readBytes(), request.mime)
                val plain = if (ext == "html" || ext == "htm" || request.mime.contains("html")) AutoFixEngine.extractHtmlToText(text) else text
                val parts = ChapterAutoSplitter.split(plain, request.baseTitle)
                for (part in parts) {
                    val cleaned = AutoFixEngine.cleanChapter(part.rawContent, part.title, config, rules)
                    if (cleaned.cleanedText.isBlank()) continue
                    onChapter(ParsedEpubChapter(part.title, keepRaw(part.rawContent, parts.size), cleaned.cleanedText, cleaned.report.totalFixes, cleaned.wordCount))
                }
                EpubInfo(request.baseTitle, UNKNOWN_AUTHOR, "", "en", emptyList(), null, parts.size)
            }
        }
    }

    private fun readFb2(file: File, request: Request, onChapter: (ParsedEpubChapter) -> Unit): EpubInfo {
        val doc = Jsoup.parse(ResilientHttpClient.decodeSmart(file.readBytes(), "application/xml"), "", Parser.xmlParser())
        val title = doc.selectFirst("title-info > book-title, book-title")?.text()?.trim().orEmpty().ifBlank { request.baseTitle }
        val author = doc.select("title-info > author").joinToString(", ") { a ->
            listOfNotNull(a.selectFirst("first-name")?.text(), a.selectFirst("last-name")?.text()).joinToString(" ").trim()
        }.ifBlank { UNKNOWN_AUTHOR }
        val sections = doc.select("body > section").ifEmpty { doc.select("body") }
        for ((idx, section) in sections.withIndex()) {
            val name = section.selectFirst("title")?.text()?.trim().orEmpty().ifBlank { if (sections.size == 1) title else "Chapter ${idx + 1}" }
            val body = section.select("p").joinToString("\n\n") { it.text() }
            val cleaned = AutoFixEngine.cleanChapter(body, name, request.config, request.rules)
            if (cleaned.cleanedText.isBlank()) continue
            onChapter(ParsedEpubChapter(name, keepRaw(body, sections.size), cleaned.cleanedText, cleaned.report.totalFixes, cleaned.wordCount))
        }
        return EpubInfo(
            title = title,
            author = author,
            synopsis = doc.selectFirst("title-info > annotation")?.text()?.trim().orEmpty(),
            language = doc.selectFirst("title-info > lang")?.text()?.trim().orEmpty().ifBlank { "en" },
            tags = BookTags.tidy(doc.select("title-info > genre").map { it.text() }),
            coverBytes = doc.selectFirst("binary[content-type^=image]")?.text()
                ?.let { runCatching { java.util.Base64.getMimeDecoder().decode(it) }.getOrNull() },
            chapterCount = sections.size
        )
    }

    private fun keepRaw(raw: String, chapters: Int): String = if (chapters > 400 || raw.length > 200_000) "" else raw

    /** Runs under [commitMutex]. The book and its chapters are saved together or not at all. */
    private suspend fun save(info: EpubInfo, stage: ChapterStage, request: Request, targetId: String?): LocalImportResult {
        val title = TitleCleaner.clean(info.title)
        val target = targetId?.let { db.novelDao().getById(it) }
        if (request.matchLibrary && target == null) {
            db.novelDao().getByContentHash(request.sha256)?.let { return bringBack(it, request.sha256) }
            findSameBook(title, info.author, stage)?.let { return LocalImportResult(it, request.sha256, wasDuplicate = true) }
        }
        val waiting = if (target == null) {
            MigrationReconciler.findMatchingTrackedNovel(title, info.author, request.fileName, db.novelDao().getTrackedNovels())
        } else null

        val old = target ?: waiting
        val now = System.currentTimeMillis()
        val novelId = old?.id ?: "local_${request.sha256.take(14)}"
        val readBefore = if (old != null) db.chapterDao().getReadIndices(novelId).toHashSet() else emptySet()
        val readUpTo = if (old != null && old.wasOpened) old.lastReadChapterIndex else -1
        val coverPath = EpubParser.saveCoverIfPresent(info.coverBytes, context.filesDir, novelId) ?: old?.localCoverPath
        val oldTags = BookTags.tidy(old?.tags.orEmpty())

        val novel = (old ?: NovelEntity(
            id = novelId,
            sourceId = "local",
            externalId = "sha256_${request.sha256.take(16)}",
            title = title,
            categoryId = Shelves.PLAN_TO_READ,
            addedAt = now
        )).let { base ->
            val fromFile = base.sourceId == "local" || base.sourceId == "tracked"
            base.copy(
                sourceId = if (fromFile) "local" else base.sourceId,
                title = base.title.ifBlank { title },
                author = base.author.takeUnless { it.isBlank() || it == UNKNOWN_AUTHOR || it == "Local Import" } ?: info.author,
                synopsis = if (base.synopsis.length > info.synopsis.length && !base.synopsis.contains("Link Local EPUB")) base.synopsis else info.synopsis,
                localCoverPath = coverPath,
                tagsCsv = BookTags.csv(oldTags + info.tags),
                status = if (fromFile) "Local" else base.status.ifBlank { "Local" },
                inLibrary = true,
                addedAt = if (base.inLibrary) base.addedAt else now,
                totalChapters = stage.count,
                downloadedChapters = stage.count,
                lastReadChapterIndex = base.lastReadChapterIndex.coerceIn(0, stage.count - 1),
                updatedAt = now,
                autoFixApplied = true,
                language = info.language,
                contentHash = request.sha256
            )
        }

        try {
            db.withTransaction {
                if (old != null) db.chapterDao().deleteByNovelId(novelId)
                db.novelDao().upsert(novel)
                stage.forEachBatch { first, chapters ->
                    db.chapterDao().upsertAll(chapters.mapIndexed { i, ch ->
                        val idx = first + i
                        ChapterEntity(
                            id = "${novelId}_ch_$idx",
                            novelId = novelId,
                            chapterIndex = idx,
                            title = ch.title,
                            rawContent = ch.rawHtml,
                            cleanedContent = ch.cleanedText,
                            isDownloaded = true,
                            isRead = idx in readBefore || idx <= readUpTo,
                            wordCount = ch.wordCount,
                            autoFixCount = ch.autoFixCount,
                            updatedAt = now
                        )
                    })
                }
            }
        } catch (e: Throwable) {
            if (old == null) coverPath?.let { File(it).delete() }
            throw e
        }
        return LocalImportResult(novel, request.sha256, upgradedTracked = waiting != null)
    }

    /** The same book saved under other bytes, for example downloaded twice from the same place. */
    private suspend fun findSameBook(title: String, author: String, stage: ChapterStage): NovelEntity? {
        val twins = db.novelDao().getLocalByChapterCount(stage.count).filter {
            TitleCleaner.clean(it.title).equals(title, ignoreCase = true) &&
                (it.author.equals(author, ignoreCase = true) || it.author in NO_AUTHOR || author in NO_AUTHOR)
        }
        return twins.firstOrNull { twin ->
            val titles = db.chapterDao().getChapterTitlesOnce(twin.id)
            titles.size == stage.count && titles.first().title == stage.firstTitle && titles.last().title == stage.lastTitle
        }
    }

    private suspend fun copyAndHash(input: InputStream, out: OutputStream?): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buf)
            if (read == -1) break
            digest.update(buf, 0, read)
            out?.write(buf, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun tempFile(): File =
        File(File(context.cacheDir, "import_tmp").apply { mkdirs() }, "imp_${UUID.randomUUID().toString().take(12)}.bin")

    private fun resolveFileName(uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private companion object {
        const val UNKNOWN_AUTHOR = "Unknown Author"
        val NO_AUTHOR = setOf("", UNKNOWN_AUTHOR, "Local Import")
    }
}
