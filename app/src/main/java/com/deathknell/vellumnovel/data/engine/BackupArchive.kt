package com.deathknell.vellumnovel.data.engine

import com.deathknell.vellumnovel.data.local.BookmarkEntity
import com.deathknell.vellumnovel.data.local.CategoryEntity
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.ChapterUpdateEntity
import com.deathknell.vellumnovel.data.local.ContentRatingEntity
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.ExtensionRepoEntity
import com.deathknell.vellumnovel.data.local.HighlightNoteEntity
import com.deathknell.vellumnovel.data.local.ImportLedgerEntity
import com.deathknell.vellumnovel.data.local.InstalledExtensionEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.NsfwKindEntity
import com.deathknell.vellumnovel.data.local.NsfwKindMarkEntity
import com.deathknell.vellumnovel.data.local.ReadTitleEntity
import com.deathknell.vellumnovel.data.local.ReadingSessionEntity
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.Closeable
import java.io.EOFException
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

/*
 * The backup file, version 2. A zip with, in this order:
 *
 *   manifest.json          what the file is and what to expect in it
 *   settings.json          name -> value
 *   shelves.jsonl          one shelf a line
 *   books.jsonl            one BackupBook a line
 *   chapters/00001.jsonl   the chapters of the first book, one a line
 *   ...
 *   covers/<name>
 *   marks.jsonl            one BackupLine a line: everything else
 *   end.json               how many of each were written. No end.json means the file was cut short.
 *
 * Only one chapter is in memory at a time, both ways. Nothing here needs Android.
 */

const val BACKUP_VERSION = 2
private const val FORMAT = "vellumnovel-backup"
private const val MANIFEST = "manifest.json"
private const val SETTINGS = "settings.json"
private const val SHELVES = "shelves.jsonl"
private const val BOOKS = "books.jsonl"
private const val CHAPTERS_DIR = "chapters/"
private const val COVERS_DIR = "covers/"
private const val MARKS = "marks.jsonl"
private const val END = "end.json"

@Serializable
data class BackupManifest(
    val format: String = FORMAT,
    val version: Int = BACKUP_VERSION,
    val createdAt: Long = 0L,
    val appVersion: String = "",
    /** False when the text of books added from the phone was left out. */
    val withBookText: Boolean = true,
    val books: Int = 0,
    val bookmarks: Int = 0,
    val highlights: Int = 0
)

@Serializable
data class BackupEnd(
    val books: Int = 0,
    val chapters: Int = 0,
    val covers: Int = 0,
    val shelves: Int = 0,
    val marks: Int = 0,
    /** Characters of chapter text, to know how much room a restore needs. */
    val textChars: Long = 0L
)

/** [novel].localCoverPath holds the name of the cover inside the file, or null. */
@Serializable
data class BackupBook(val novel: NovelEntity, val hasText: Boolean = true)

/** One thing out of the smaller tables. Exactly one field is set. */
@Serializable
data class BackupLine(
    val bookmark: BookmarkEntity? = null,
    val highlight: HighlightNoteEntity? = null,
    val rule: ReplaceRuleEntity? = null,
    val rating: ContentRatingEntity? = null,
    val readTitle: ReadTitleEntity? = null,
    val session: ReadingSessionEntity? = null,
    val imported: ImportLedgerEntity? = null,
    val newChapter: ChapterUpdateEntity? = null,
    val feed: CustomFeedEntity? = null,
    val repo: ExtensionRepoEntity? = null,
    val ownSource: InstalledExtensionEntity? = null,
    /** Written before the marks that point at it. */
    val nsfwKind: NsfwKindEntity? = null,
    val nsfwKindMark: NsfwKindMarkEntity? = null
)

/** What a backup file holds, for the page to show before anything is changed. */
data class BackupSummary(
    val version: Int,
    val createdAt: Long,
    val books: Int,
    val chapters: Int,
    val bookmarks: Int,
    val highlights: Int,
    val withBookText: Boolean,
    val hasSettings: Boolean,
    val textChars: Long
)

enum class BackupProblemKind { NOT_A_BACKUP, IS_A_BOOK, OTHER_APP, BROKEN, CUT_SHORT, TOO_NEW, EMPTY, CANNOT_READ, CANNOT_WRITE, NO_SPACE }

class BackupProblem(val kind: BackupProblemKind, cause: Throwable? = null) : Exception(kind.name, cause)

/** Something that can be opened more than once, such as a file the reader picked. */
interface BackupSource {
    val sizeBytes: Long
    fun open(): InputStream
}

/** Gets what is in a backup, in this order: settings, shelves, books, chapters, covers, lines. */
interface BackupVisitor {
    suspend fun settings(values: Map<String, String>) {}
    suspend fun shelf(shelf: CategoryEntity) {}
    suspend fun book(book: BackupBook) {}
    suspend fun chapter(chapter: ChapterEntity) {}
    suspend fun chaptersDone() {}
    suspend fun cover(name: String, bytes: InputStream) {}
    suspend fun line(line: BackupLine) {}
}

internal val backupJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
    explicitNulls = false
}

private val settingsSerializer = MapSerializer(String.serializer(), String.serializer())

class BackupWriter(out: OutputStream) : Closeable {
    private val zip = ZipOutputStream(BufferedOutputStream(NoCloseOutput(out), 64 * 1024)).apply { setLevel(5) }
    private var books = 0
    private var chapters = 0
    private var covers = 0
    private var shelves = 0
    private var marks = 0
    private var textChars = 0L

    suspend fun start(manifest: BackupManifest, settings: Map<String, String>, shelfList: List<CategoryEntity>, bookList: List<BackupBook>) {
        whole(MANIFEST, backupJson.encodeToString(BackupManifest.serializer(), manifest.copy(books = bookList.size)))
        whole(SETTINGS, backupJson.encodeToString(settingsSerializer, settings))
        shelves = lines(SHELVES, CategoryEntity.serializer(), shelfList)
        books = lines(BOOKS, BackupBook.serializer(), bookList)
    }

    /** Chapters of the book at [bookIndex] in the list given to [start]. [next] gives null after the last one. */
    suspend fun chapters(bookIndex: Int, next: suspend () -> ChapterEntity?) {
        zip.putNextEntry(ZipEntry(CHAPTERS_DIR + "%05d.jsonl".format(java.util.Locale.ROOT, bookIndex + 1)))
        while (true) {
            coroutineContext.ensureActive()
            val chapter = next() ?: break
            line(backupJson.encodeToString(ChapterEntity.serializer(), chapter))
            chapters++
            textChars += chapter.rawContent.length + chapter.cleanedContent.length
        }
        zip.closeEntry()
    }

    fun cover(name: String, bytes: InputStream) {
        zip.putNextEntry(ZipEntry(COVERS_DIR + name))
        bytes.copyTo(zip, 32 * 1024)
        zip.closeEntry()
        covers++
    }

    /** Writes the rest and the mark that says the file is complete. */
    suspend fun finish(rest: Sequence<BackupLine>): BackupEnd {
        marks = lines(MARKS, BackupLine.serializer(), rest.asIterable())
        val end = BackupEnd(books, chapters, covers, shelves, marks, textChars)
        whole(END, backupJson.encodeToString(BackupEnd.serializer(), end))
        zip.finish()
        zip.flush()
        return end
    }

    private fun whole(name: String, text: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(text.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private suspend fun <T> lines(name: String, serializer: KSerializer<T>, items: Iterable<T>): Int {
        var n = 0
        zip.putNextEntry(ZipEntry(name))
        for (item in items) {
            coroutineContext.ensureActive()
            line(backupJson.encodeToString(serializer, item))
            n++
        }
        zip.closeEntry()
        return n
    }

    private fun line(text: String) {
        zip.write(text.toByteArray(Charsets.UTF_8))
        zip.write('\n'.code)
    }

    override fun close() {
        // Without finish() this leaves a file with no end mark, which the reader refuses.
        runCatching { zip.close() }
    }
}

object BackupReader {

    /**
     * Reads the whole file once without keeping it: the zip checks every part against its checksum,
     * and the end mark must agree with what was counted. Throws [BackupProblem].
     */
    suspend fun check(source: BackupSource, onProgress: (Float) -> Unit = {}): BackupSummary = plainProblems {
        when (kindOf(source)) {
            FileKind.ZIP -> read(source, null, onProgress)
            FileKind.OLD_JSON -> OldBackupReader.check(source, onProgress)
            FileKind.OTHER_APP -> throw BackupProblem(BackupProblemKind.OTHER_APP)
            FileKind.BOOK -> throw BackupProblem(BackupProblemKind.IS_A_BOOK)
            FileKind.EMPTY -> throw BackupProblem(BackupProblemKind.EMPTY)
            FileKind.UNKNOWN -> throw BackupProblem(BackupProblemKind.NOT_A_BACKUP)
        }
    }

    suspend fun visit(source: BackupSource, visitor: BackupVisitor, onProgress: (Float) -> Unit = {}): BackupSummary = plainProblems {
        when (kindOf(source)) {
            FileKind.ZIP -> read(source, visitor, onProgress)
            FileKind.OLD_JSON -> OldBackupReader.visit(source, visitor, onProgress)
            else -> throw BackupProblem(BackupProblemKind.NOT_A_BACKUP)
        }
    }

    internal enum class FileKind { ZIP, OLD_JSON, OTHER_APP, BOOK, EMPTY, UNKNOWN }

    internal suspend fun kindOf(source: BackupSource): FileKind {
        val head = ByteArray(4)
        val n = source.open().use { input -> input.readUpTo(head) }
        if (n == 0) return FileKind.EMPTY
        if (n == 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) {
            return source.open().use { raw ->
                val zip = ZipInputStream(BufferedInputStream(raw))
                val first = zip.nextEntry
                when {
                    first == null -> FileKind.UNKNOWN
                    first.name == MANIFEST -> FileKind.ZIP
                    first.name == "mimetype" || first.name.startsWith("META-INF/") -> FileKind.BOOK
                    else -> FileKind.UNKNOWN
                }
            }
        }
        return OldBackupReader.kindOf(source)
    }

    private suspend fun read(source: BackupSource, visitor: BackupVisitor?, onProgress: (Float) -> Unit): BackupSummary {
        var manifest: BackupManifest? = null
        var end: BackupEnd? = null
        var hasSettings = false
        var books = 0
        var chapters = 0
        var covers = 0
        var shelves = 0
        var marks = 0
        var chaptersClosed = false

        source.open().use { raw ->
            val counted = CountingInput(raw, source.sizeBytes, onProgress)
            val zip = ZipInputStream(BufferedInputStream(counted, 64 * 1024))
            while (true) {
                coroutineContext.ensureActive()
                val entry = zip.nextEntry ?: break
                val name = entry.name
                if (visitor != null && !chaptersClosed && (name.startsWith(COVERS_DIR) || name == MARKS || name == END)) {
                    chaptersClosed = true
                    visitor.chaptersDone()
                }
                when {
                    name == MANIFEST -> {
                        val m = backupJson.decodeFromString(BackupManifest.serializer(), zip.text(1_000_000))
                        if (m.format != FORMAT) throw BackupProblem(BackupProblemKind.NOT_A_BACKUP)
                        if (m.version > BACKUP_VERSION) throw BackupProblem(BackupProblemKind.TOO_NEW)
                        manifest = m
                    }
                    manifest == null -> throw BackupProblem(BackupProblemKind.NOT_A_BACKUP)
                    name == SETTINGS -> {
                        val values = backupJson.decodeFromString(settingsSerializer, zip.text(4_000_000))
                        hasSettings = values.isNotEmpty()
                        visitor?.settings(values)
                    }
                    name == SHELVES -> shelves += zip.eachLine { visitor?.shelf(backupJson.decodeFromString(CategoryEntity.serializer(), it)) }
                    name == BOOKS -> books += zip.eachLine {
                        val book = backupJson.decodeFromString(BackupBook.serializer(), it)
                        visitor?.book(book)
                    }
                    name.startsWith(CHAPTERS_DIR) -> chapters += if (visitor == null) {
                        zip.countLines()
                    } else {
                        zip.eachLine { visitor.chapter(backupJson.decodeFromString(ChapterEntity.serializer(), it)) }
                    }
                    name.startsWith(COVERS_DIR) -> {
                        covers++
                        val clean = safeCoverName(name.removePrefix(COVERS_DIR))
                        if (visitor != null && clean != null) visitor.cover(clean, NoCloseInput(zip))
                    }
                    name == MARKS -> marks += zip.eachLine {
                        val line = backupJson.decodeFromString(BackupLine.serializer(), it)
                        visitor?.line(line)
                    }
                    name == END -> end = backupJson.decodeFromString(BackupEnd.serializer(), zip.text(1_000_000))
                }
                zip.drain()
                zip.closeEntry()
            }
        }
        val m = manifest ?: throw BackupProblem(BackupProblemKind.NOT_A_BACKUP)
        val e = end ?: throw BackupProblem(BackupProblemKind.CUT_SHORT)
        if (e.books != books || e.chapters != chapters || e.covers != covers || e.shelves != shelves || e.marks != marks) {
            throw BackupProblem(BackupProblemKind.BROKEN)
        }
        onProgress(1f)
        return BackupSummary(m.version, m.createdAt, books, chapters, m.bookmarks, m.highlights, m.withBookText, hasSettings, e.textChars)
    }

    /** Names from a file are never trusted as paths. */
    internal fun safeCoverName(name: String): String? =
        name.takeIf { it.length in 1..160 && it.all { c -> c.isLetterOrDigit() || c == '_' || c == '-' || c == '.' } && !it.startsWith(".") }

    /** Turns what the zip and text readers throw into one of our own problems. */
    internal suspend fun <T> plainProblems(block: suspend () -> T): T = try {
        block()
    } catch (p: BackupProblem) {
        throw p
    } catch (e: EOFException) {
        throw BackupProblem(BackupProblemKind.CUT_SHORT, e)
    } catch (e: ZipException) {
        throw BackupProblem(BackupProblemKind.BROKEN, e)
    } catch (e: SerializationException) {
        throw BackupProblem(BackupProblemKind.BROKEN, e)
    } catch (e: IllegalArgumentException) {
        throw BackupProblem(BackupProblemKind.BROKEN, e)
    } catch (e: IOException) {
        throw BackupProblem(BackupProblemKind.CANNOT_READ, e)
    } catch (e: SecurityException) {
        throw BackupProblem(BackupProblemKind.CANNOT_READ, e)
    }
}

private const val MAX_LINE_CHARS = 60_000_000

private suspend fun InputStream.eachLine(onLine: suspend (String) -> Unit): Int {
    val reader = BufferedReader(InputStreamReader(NoCloseInput(this), Charsets.UTF_8), 32 * 1024)
    val sb = StringBuilder()
    val buf = CharArray(16 * 1024)
    var n = 0
    while (true) {
        val read = reader.read(buf)
        if (read < 0) break
        var from = 0
        for (i in 0 until read) {
            if (buf[i] != '\n') continue
            sb.append(buf, from, i - from)
            from = i + 1
            if (sb.isNotEmpty()) {
                coroutineContext.ensureActive()
                onLine(sb.toString())
                n++
            }
            // A long chapter must not leave a long buffer behind for all the short ones.
            sb.setLength(0)
            if (sb.capacity() > 1_000_000) sb.trimToSize()
        }
        sb.append(buf, from, read - from)
        if (sb.length > MAX_LINE_CHARS) throw BackupProblem(BackupProblemKind.BROKEN)
    }
    if (sb.isNotEmpty()) {
        onLine(sb.toString())
        n++
    }
    return n
}

private suspend fun InputStream.countLines(): Int {
    val buf = ByteArray(32 * 1024)
    var n = 0
    while (true) {
        coroutineContext.ensureActive()
        val read = read(buf)
        if (read < 0) return n
        for (i in 0 until read) if (buf[i] == '\n'.code.toByte()) n++
    }
}

private fun InputStream.text(limit: Int): String {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    while (true) {
        val read = read(buf)
        if (read < 0) break
        out.write(buf, 0, read)
        if (out.size() > limit) throw BackupProblem(BackupProblemKind.BROKEN)
    }
    return out.toString("UTF-8")
}

/** Reads to the end of the entry, which is when the zip compares the checksum. */
private fun InputStream.drain() {
    val buf = ByteArray(8 * 1024)
    while (read(buf) >= 0) Unit
}

internal fun InputStream.readUpTo(buffer: ByteArray): Int {
    var n = 0
    while (n < buffer.size) {
        val r = read(buffer, n, buffer.size - n)
        if (r < 0) break
        n += r
    }
    return n
}

internal class CountingInput(input: InputStream, private val total: Long, private val onProgress: (Float) -> Unit) : FilterInputStream(input) {
    private var seen = 0L
    private var told = 0L

    override fun read(): Int = super.read().also { if (it >= 0) add(1) }
    override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) add(it) }

    private fun add(n: Int) {
        seen += n
        if (total > 0 && seen - told > total / 200 + 1) {
            told = seen
            onProgress((seen.toFloat() / total).coerceIn(0f, 1f))
        }
    }
}

private class NoCloseInput(input: InputStream) : FilterInputStream(input) {
    override fun close() = Unit
}

private class NoCloseOutput(out: OutputStream) : FilterOutputStream(out) {
    override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
    override fun close() = flush()
}
