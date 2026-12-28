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
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

data class LocalImportResult(
    val novel: NovelEntity,
    val contentSha256: String,
    val wasDuplicate: Boolean = false
)

class LocalBookImporter(
    private val context: Context,
    private val db: VellumDatabase
) {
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
            val baseTitle = fileName.substringBeforeLast('.')
                .replace('_', ' ')
                .replace(Regex("\\s+"), " ")
                .trim()
                .ifBlank { "Imported Book" }
            val ext = fileName.substringAfterLast('.', "").lowercase()
            val mime = (knownMime ?: context.contentResolver.getType(uri).orEmpty()).lowercase()

            // Single-pass spill-to-temp + SHA-256 hash computation (zero-OOM!)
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

            if (skipIfHashExists && targetNovelId == null) {
                val dup = db.novelDao().getByContentHash(sha256)
                if (dup != null) {
                    return@withContext Result.success(LocalImportResult(dup, sha256, wasDuplicate = true))
                }
            }

            val existingTarget = targetNovelId?.let { db.novelDao().getById(it) }
            val novelId = existingTarget?.id ?: "local_${sha256.take(14)}"
            val now = System.currentTimeMillis()

            val parsedNovel: NovelEntity
            val chapterEntities: List<ChapterEntity>

            if (ext == "epub" || mime.contains("epub")) {
                val parsed = EpubParser.parseFile(tmpFile, defaultTitle = existingTarget?.title ?: baseTitle, config = config, rules = globalRules)
                val coverPath = EpubParser.saveCoverIfPresent(parsed.coverBytes, context.filesDir, novelId)
                    ?: existingTarget?.localCoverPath
                chapterEntities = parsed.chapters.mapIndexed { idx, ch ->
                    ChapterEntity(
                        id = "${novelId}_ch_$idx",
                        novelId = novelId,
                        chapterIndex = idx,
                        title = ch.title,
                        rawContent = ch.rawHtml,
                        cleanedContent = ch.cleanedText,
                        isDownloaded = true,
                        isRead = existingTarget != null && existingTarget.lastReadAt > 0L && idx < existingTarget.lastReadChapterIndex,
                        wordCount = ch.wordCount,
                        autoFixCount = ch.autoFixCount,
                        updatedAt = now
                    )
                }
                val safeLastReadIdx = if (existingTarget != null && chapterEntities.isNotEmpty()) {
                    existingTarget.lastReadChapterIndex.coerceIn(0, chapterEntities.lastIndex)
                } else 0
                parsedNovel = (existingTarget ?: NovelEntity(
                    id = novelId,
                    sourceId = "local",
                    externalId = "sha256_${sha256.take(16)}",
                    title = parsed.title,
                    author = parsed.author,
                    categoryId = 1L,
                    inLibrary = true,
                    addedAt = now
                )).copy(
                    sourceId = if (existingTarget?.sourceId == "tracked") "local" else (existingTarget?.sourceId ?: "local"),
                    title = existingTarget?.title?.takeIf { it.isNotBlank() } ?: parsed.title,
                    author = existingTarget?.author?.takeIf { it.isNotBlank() && it != "Unknown Author" } ?: parsed.author,
                    synopsis = existingTarget?.synopsis?.takeIf { it.length > parsed.synopsis.length }
                        ?: parsed.synopsis.ifBlank {
                            if (parsed.autoHealedStructure) "Imported local EPUB (structure auto-healed by VellumNovel)." else "Imported local EPUB."
                        },
                    localCoverPath = coverPath,
                    tagsCsv = existingTarget?.tagsCsv?.takeIf { it.isNotBlank() } ?: "Local,EPUB",
                    status = existingTarget?.status?.takeIf { it.isNotBlank() } ?: "Local",
                    inLibrary = true,
                    totalChapters = chapterEntities.size,
                    downloadedChapters = chapterEntities.size,
                    lastReadChapterIndex = safeLastReadIdx,
                    updatedAt = now,
                    autoFixApplied = true,
                    language = parsed.language,
                    contentHash = sha256
                )
            } else if (ext == "fb2") {
                val bytes = tmpFile.readBytes()
                val xml = ResilientHttpClient.decodeSmart(bytes, "application/xml")
                val doc = Jsoup.parse(xml, "", Parser.xmlParser())
                val title = existingTarget?.title ?: doc.selectFirst("book-title")?.text()?.trim().takeUnless { it.isNullOrBlank() } ?: baseTitle
                val author = existingTarget?.author?.takeIf { it != "Unknown Author" } ?: doc.select("author").joinToString(", ") { a ->
                    listOfNotNull(a.selectFirst("first-name")?.text(), a.selectFirst("last-name")?.text()).joinToString(" ").trim()
                }.ifBlank { "Unknown Author" }
                val sections = doc.select("body > section")
                chapterEntities = if (sections.isNotEmpty()) {
                    sections.mapIndexed { idx, sec ->
                        val chTitle = sec.selectFirst("title")?.text()?.trim().takeUnless { it.isNullOrBlank() } ?: "Chapter ${idx + 1}"
                        val body = sec.select("p").joinToString("\n\n") { it.text() }
                        val cleaned = AutoFixEngine.cleanChapter(body, chTitle, config, globalRules)
                        ChapterEntity(
                            id = "${novelId}_ch_$idx",
                            novelId = novelId,
                            chapterIndex = idx,
                            title = chTitle,
                            rawContent = if (sections.size > 400) "" else body,
                            cleanedContent = cleaned.cleanedText,
                            isDownloaded = true,
                            wordCount = cleaned.wordCount,
                            autoFixCount = cleaned.report.totalFixes,
                            updatedAt = now
                        )
                    }
                } else {
                    val body = doc.select("body p").joinToString("\n\n") { it.text() }
                    val cleaned = AutoFixEngine.cleanChapter(body, title, config, globalRules)
                    listOf(
                        ChapterEntity(
                            id = "${novelId}_ch_0",
                            novelId = novelId,
                            chapterIndex = 0,
                            title = "Full Text",
                            rawContent = "",
                            cleanedContent = cleaned.cleanedText,
                            isDownloaded = true,
                            wordCount = cleaned.wordCount,
                            autoFixCount = cleaned.report.totalFixes,
                            updatedAt = now
                        )
                    )
                }
                parsedNovel = (existingTarget ?: NovelEntity(
                    id = novelId, sourceId = "local", externalId = "sha256_${sha256.take(16)}", title = title, author = author, categoryId = 1L, inLibrary = true, addedAt = now
                )).copy(
                    sourceId = "local",
                    synopsis = existingTarget?.synopsis?.ifBlank { "Imported FictionBook (.fb2)." } ?: "Imported FictionBook (.fb2).",
                    tagsCsv = existingTarget?.tagsCsv?.ifBlank { "Local,FB2" } ?: "Local,FB2",
                    inLibrary = true,
                    totalChapters = chapterEntities.size,
                    downloadedChapters = chapterEntities.size,
                    updatedAt = now,
                    autoFixApplied = true,
                    contentHash = sha256
                )
            } else {
                val rawText = ResilientHttpClient.decodeSmart(tmpFile.readBytes(), mime)
                val extracted = if (ext == "html" || ext == "htm") AutoFixEngine.extractHtmlToText(rawText) else rawText
                val splitChapters = ChapterAutoSplitter.splitAndClean(extracted, baseTitle, config, globalRules)
                chapterEntities = splitChapters.mapIndexed { idx, (chTitle, raw, cleaned) ->
                    ChapterEntity(
                        id = "${novelId}_ch_$idx",
                        novelId = novelId,
                        chapterIndex = idx,
                        title = chTitle,
                        rawContent = if (splitChapters.size > 400) "" else raw,
                        cleanedContent = cleaned.cleanedText,
                        isDownloaded = true,
                        wordCount = cleaned.wordCount,
                        autoFixCount = cleaned.report.totalFixes,
                        updatedAt = now
                    )
                }
                parsedNovel = (existingTarget ?: NovelEntity(
                    id = novelId,
                    sourceId = "local",
                    externalId = "sha256_${sha256.take(16)}",
                    title = baseTitle,
                    author = "Local Import",
                    categoryId = 1L,
                    inLibrary = true,
                    addedAt = now
                )).copy(
                    sourceId = "local",
                    synopsis = existingTarget?.synopsis?.ifBlank { "Imported from $fileName (${chapterEntities.size} auto-detected chapters)." }
                        ?: "Imported from $fileName (${chapterEntities.size} auto-detected chapters).",
                    tagsCsv = existingTarget?.tagsCsv?.ifBlank { "Local,${ext.uppercase().ifBlank { "TXT" }}" }
                        ?: "Local,${ext.uppercase().ifBlank { "TXT" }}",
                    inLibrary = true,
                    totalChapters = chapterEntities.size,
                    downloadedChapters = chapterEntities.size,
                    updatedAt = now,
                    autoFixApplied = true,
                    contentHash = sha256
                )
            }

            // Atomic chunked Room write (prevents partial chapters on cancel/crash)
            db.withTransaction {
                db.novelDao().upsert(parsedNovel)
                if (existingTarget != null) {
                    db.chapterDao().deleteByNovelId(novelId)
                }
                chapterEntities.chunked(300).forEach { chunk ->
                    db.chapterDao().upsertAll(chunk)
                }
            }

            Result.success(LocalImportResult(parsedNovel, sha256, wasDuplicate = false))
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            tmpFile.delete()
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
