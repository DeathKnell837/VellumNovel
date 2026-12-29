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
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.DeserializationStrategy
import java.io.EOFException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import kotlin.coroutines.coroutineContext

/**
 * Backups from 1.x: one big JSON object with a list for each table. It is read item by item, so a
 * file of hundreds of megabytes needs no more memory than its longest chapter.
 */
internal object OldBackupReader {

    /** Looks at the first names in the file only. */
    suspend fun kindOf(source: BackupSource): BackupReader.FileKind {
        var kind = BackupReader.FileKind.UNKNOWN
        try {
            source.open().use { raw ->
                val reader = raw.textReader()
                var hasVersion = false
                JsonObjectReader(reader).forEach(
                    onKey = { key ->
                        when (key) {
                            "version" -> hasVersion = true
                            "datastore" -> kind = BackupReader.FileKind.OTHER_APP
                        }
                        if (kind == BackupReader.FileKind.UNKNOWN) JsonObjectReader.Want.READ else JsonObjectReader.Want.STOP
                    },
                    onValue = { key, json ->
                        if (key == "novels") {
                            kind = when {
                                json.contains("\"bookmarkType\"") -> BackupReader.FileKind.OTHER_APP
                                json.contains("\"sourceId\"") && json.contains("\"externalId\"") -> BackupReader.FileKind.OLD_JSON
                                else -> BackupReader.FileKind.UNKNOWN
                            }
                            false
                        } else true
                    },
                    // A backup of an empty library has "novels": [].
                    onEmptyList = { key -> if (key == "novels" && hasVersion) kind = BackupReader.FileKind.OLD_JSON }
                )
            }
        } catch (e: NotJsonException) {
            return BackupReader.FileKind.UNKNOWN
        }
        return kind
    }

    suspend fun check(source: BackupSource, onProgress: (Float) -> Unit): BackupSummary {
        var exportedAt = 0L
        val counts = HashMap<String, Int>()
        var textChars = 0L
        read(source, onProgress, { JsonObjectReader.Want.READ }) { key, json ->
            when (key) {
                "exportedAt" -> exportedAt = json.toLongOrNull() ?: 0L
                "chapters" -> textChars += json.length
                // Decoding here means a restore cannot stop on a bad book half way.
                "novels" -> decode(NovelEntity.serializer(), json)
            }
            counts[key] = (counts[key] ?: 0) + 1
        }
        onProgress(1f)
        return BackupSummary(
            version = 1,
            createdAt = exportedAt,
            books = counts["novels"] ?: 0,
            chapters = counts["chapters"] ?: 0,
            bookmarks = counts["bookmarks"] ?: 0,
            highlights = counts["highlights"] ?: 0,
            withBookText = true,
            hasSettings = false,
            textChars = textChars
        )
    }

    /** Old files have chapters before shelves, so they are read twice to keep the order visitors rely on. */
    suspend fun visit(source: BackupSource, visitor: BackupVisitor, onProgress: (Float) -> Unit): BackupSummary {
        val lines = ArrayList<BackupLine>()
        val books = ArrayList<NovelEntity>()
        val shelves = ArrayList<CategoryEntity>()
        var exportedAt = 0L
        var chapters = 0
        read(source, { onProgress(it * 0.3f) }, { if (it == "chapters") JsonObjectReader.Want.SKIP else JsonObjectReader.Want.READ }) { key, json ->
            when (key) {
                "exportedAt" -> exportedAt = json.toLongOrNull() ?: 0L
                "categories" -> shelves += decode(CategoryEntity.serializer(), json)
                "novels" -> books += decode(NovelEntity.serializer(), json)
                "bookmarks" -> lines += BackupLine(bookmark = decode(BookmarkEntity.serializer(), json))
                "highlights" -> lines += BackupLine(highlight = decode(HighlightNoteEntity.serializer(), json))
                "replaceRules" -> lines += BackupLine(rule = decode(ReplaceRuleEntity.serializer(), json))
                "customFeeds" -> lines += BackupLine(feed = decode(CustomFeedEntity.serializer(), json))
                "extensionRepos" -> lines += BackupLine(repo = decode(ExtensionRepoEntity.serializer(), json))
                "installedExtensions" -> lines += BackupLine(ownSource = decode(InstalledExtensionEntity.serializer(), json))
            }
        }
        shelves.forEach { visitor.shelf(it) }
        // The cover path is from the phone that wrote the file. The restorer keeps it only if the file is there.
        books.forEach { visitor.book(BackupBook(it)) }
        read(source, { onProgress(0.3f + it * 0.7f) }, { if (it == "chapters") JsonObjectReader.Want.READ else JsonObjectReader.Want.SKIP }) { _, json ->
            visitor.chapter(decode(ChapterEntity.serializer(), json))
            chapters++
        }
        visitor.chaptersDone()
        lines.forEach { visitor.line(it) }
        onProgress(1f)
        return BackupSummary(1, exportedAt, books.size, chapters, lines.count { it.bookmark != null }, lines.count { it.highlight != null }, true, false, 0L)
    }

    private suspend fun read(
        source: BackupSource,
        onProgress: (Float) -> Unit,
        want: (String) -> JsonObjectReader.Want,
        onValue: suspend (String, String) -> Unit
    ) {
        try {
            source.open().use { raw ->
                JsonObjectReader(CountingInput(raw, source.sizeBytes, onProgress).textReader()).forEach(
                    onKey = want,
                    onValue = { key, json ->
                        coroutineContext.ensureActive()
                        onValue(key, json)
                        true
                    }
                )
            }
        } catch (e: NotJsonException) {
            throw BackupProblem(BackupProblemKind.BROKEN, e)
        }
    }

    private fun <T> decode(serializer: DeserializationStrategy<T>, json: String): T = backupJson.decodeFromString(serializer, json)

    private fun InputStream.textReader(): Reader = InputStreamReader(this, Charsets.UTF_8)
}

internal class NotJsonException : Exception()

/** Walks the top level of a JSON object. Lists come item by item, each as its own piece of JSON. */
internal class JsonObjectReader(private val reader: Reader) {
    enum class Want { READ, SKIP, STOP }

    private val buf = CharArray(32 * 1024)
    private var len = 0
    private var pos = 0

    suspend fun forEach(
        onKey: (String) -> Want,
        onValue: suspend (String, String) -> Boolean,
        onEmptyList: (String) -> Unit = {}
    ) {
        if (peek() == '\uFEFF') pos++
        if (peek(skipSpace = true, orEnd = '?') != '{') throw NotJsonException()
        pos++
        if (peek(skipSpace = true) == '}') return
        while (true) {
            if (peek(skipSpace = true) != '"') throw NotJsonException()
            val key = value(true).trim('"')
            if (peek(skipSpace = true) != ':') throw NotJsonException()
            pos++
            val want = onKey(key)
            if (want == Want.STOP) return
            if (peek(skipSpace = true) == '[') {
                pos++
                if (peek(skipSpace = true) == ']') {
                    pos++
                    onEmptyList(key)
                } else while (true) {
                    val item = value(want == Want.READ)
                    if (want == Want.READ && !onValue(key, item)) return
                    val c = peek(skipSpace = true)
                    pos++
                    if (c == ']') break
                    if (c != ',') throw NotJsonException()
                }
            } else {
                val item = value(want == Want.READ)
                if (want == Want.READ && !onValue(key, item)) return
            }
            val c = peek(skipSpace = true)
            pos++
            if (c == '}') return
            if (c != ',') throw NotJsonException()
        }
    }

    /** One value, whole. Follows brackets and quotes and leaves the meaning to the real JSON parser. */
    private fun value(keep: Boolean): String {
        peek(skipSpace = true)
        val sb = if (keep) StringBuilder() else null
        var depth = 0
        var inString = false
        var escaped = false
        var any = false
        while (true) {
            val c = peek()
            if (!inString && depth == 0 && any && (c == ',' || c == ']' || c == '}' || c == ':' || c.isWhitespace())) break
            pos++
            sb?.append(c)
            any = true
            if (sb != null && sb.length > 60_000_000) throw BackupProblem(BackupProblemKind.BROKEN)
            when {
                escaped -> escaped = false
                inString -> when (c) {
                    '\\' -> escaped = true
                    '"' -> {
                        inString = false
                        if (depth == 0) break
                    }
                }
                c == '"' -> inString = true
                c == '{' || c == '[' -> depth++
                c == '}' || c == ']' -> {
                    depth--
                    if (depth < 0) throw NotJsonException()
                    if (depth == 0) break
                }
            }
        }
        return sb?.toString().orEmpty()
    }

    private fun peek(skipSpace: Boolean = false, orEnd: Char? = null): Char {
        while (true) {
            if (pos >= len) {
                len = reader.read(buf)
                pos = 0
                if (len <= 0) {
                    len = 0
                    return orEnd ?: throw EOFException()
                }
            }
            val c = buf[pos]
            if (skipSpace && c.isWhitespace()) pos++ else return c
        }
    }
}
