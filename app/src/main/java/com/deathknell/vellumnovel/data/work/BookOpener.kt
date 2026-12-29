package com.deathknell.vellumnovel.data.work

import android.content.Context
import android.net.Uri
import com.deathknell.vellumnovel.data.engine.LocalBookImporter
import com.deathknell.vellumnovel.data.engine.readUpTo
import com.deathknell.vellumnovel.data.local.PreferencesStore
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What a file from outside the app is, judged by its name, size and first bytes. */
enum class IncomingKind { BOOK, BACKUP, TOO_BIG, EMPTY, NOT_A_BOOK }

object IncomingFiles {
    /** Text formats are read in one go, so a very big one would end the app. */
    const val MAX_TEXT = 40L * 1024 * 1024
    const val MAX_BOOK = 400L * 1024 * 1024

    private val TEXT = setOf("txt", "md", "html", "htm", "fb2")

    fun kindOf(name: String, mime: String, size: Long, head: ByteArray): IncomingKind {
        if (head.isEmpty()) return IncomingKind.EMPTY
        val ext = name.substringAfterLast('.', "").lowercase()
        val isZip = head.size >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() && head[2] == 3.toByte() && head[3] == 4.toByte()
        val start = String(head, Charsets.ISO_8859_1)
        if (isZip) {
            return when {
                // A zip keeps the name of its first file right after a 30 byte header.
                start.drop(30).startsWith("manifest.json") -> IncomingKind.BACKUP
                ext != "epub" && !mime.contains("epub") && !start.drop(30).startsWith("mimetype") -> IncomingKind.NOT_A_BOOK
                size > MAX_BOOK -> IncomingKind.TOO_BIG
                else -> IncomingKind.BOOK
            }
        }
        if (ext == "epub" || mime.contains("epub")) return IncomingKind.NOT_A_BOOK
        if (start.trimStart('\u00EF', '\u00BB', '\u00BF', ' ', '\n', '\r', '\t').startsWith("{") && start.contains("\"novels\"")) return IncomingKind.BACKUP
        val looksLikeText = ext in TEXT || mime.startsWith("text/")
        // UTF-16 text has a zero in every other byte and a mark in front. Other files with zeros are not text.
        val utf16 = head.size >= 2 && (head[0] == 0xFF.toByte() && head[1] == 0xFE.toByte() || head[0] == 0xFE.toByte() && head[1] == 0xFF.toByte())
        return when {
            !looksLikeText || (!utf16 && head.any { it == 0.toByte() }) || start.startsWith("%PDF") -> IncomingKind.NOT_A_BOOK
            size > MAX_TEXT -> IncomingKind.TOO_BIG
            else -> IncomingKind.BOOK
        }
    }

    fun problem(kind: IncomingKind): String = when (kind) {
        IncomingKind.TOO_BIG -> "This file is too big to open. Try the EPUB version of the book, or split the file."
        IncomingKind.EMPTY -> "This file is empty. Download it again and try once more."
        else -> "VellumNovel can open EPUB, TXT, HTML and FB2 books. This file is something else."
    }
}

sealed interface OpeningState {
    data object Idle : OpeningState
    data class Working(val fileName: String, val linking: Boolean) : OpeningState
    data class Done(val novelId: String, val message: String) : OpeningState
    data class Backup(val uri: Uri) : OpeningState
    data class Failed(val fileName: String, val message: String) : OpeningState
}

/** Adds one book that another app opened or shared, or that the reader linked to a novel. Survives a turned screen. */
class BookOpener(
    private val context: Context,
    private val db: VellumDatabase,
    private val preferences: PreferencesStore,
    private val importer: LocalBookImporter,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow<OpeningState>(OpeningState.Idle)
    val state: StateFlow<OpeningState> = _state.asStateFlow()
    private var job: Job? = null

    /** With [linkTo] the file becomes the text of that novel instead of a new book. */
    fun open(uri: Uri, linkTo: String? = null) {
        if (_state.value is OpeningState.Working) return
        val source = UriSource(context, uri)
        _state.value = OpeningState.Working("", linkTo != null)
        job = scope.launch(Dispatchers.IO) {
            var name = ""
            try {
                name = source.name
                _state.value = OpeningState.Working(name, linkTo != null)
                val head = source.open().use { input ->
                    val buf = ByteArray(4096)
                    buf.copyOf(input.readUpTo(buf))
                }
                val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
                when (val kind = IncomingFiles.kindOf(name, mime, source.sizeBytes, head)) {
                    IncomingKind.BOOK -> add(uri, name, linkTo)
                    IncomingKind.BACKUP -> _state.value = OpeningState.Backup(uri)
                    else -> _state.value = OpeningState.Failed(name, IncomingFiles.problem(kind))
                }
            } catch (ce: CancellationException) {
                _state.value = OpeningState.Idle
                throw ce
            } catch (t: Throwable) {
                _state.value = OpeningState.Failed(name, plain(t))
            }
        }
    }

    private suspend fun add(uri: Uri, name: String, linkTo: String?) {
        val config = preferences.preferencesFlow.first().autoFixConfig
        val rules = db.replaceRuleDao().getActiveForNovel(linkTo)
        val done = importer.importUriDetailed(
            uri, config, rules, knownFileName = name.ifBlank { null }, targetNovelId = linkTo, skipIfHashExists = linkTo == null
        ).getOrThrow()
        _state.value = OpeningState.Done(
            done.novel.id,
            when {
                linkTo != null -> "The file is now the text of \"${done.novel.title}\"."
                done.wasDuplicate -> "\"${done.novel.title}\" was already in your library."
                else -> "Added \"${done.novel.title}\" to your library."
            }
        )
    }

    fun cancel() {
        job?.cancel()
    }

    fun handled() {
        if (_state.value !is OpeningState.Working) _state.value = OpeningState.Idle
    }

    private fun plain(t: Throwable): String = when {
        t is OutOfMemoryError -> IncomingFiles.problem(IncomingKind.TOO_BIG)
        t is SecurityException || t is java.io.IOException -> "The file could not be read. Open it again from your file manager."
        t.message?.contains("No readable") == true -> "No text was found in this file. It may be locked or made of pictures only."
        else -> "The file looks damaged. Download it again and try once more."
    }

    /** Only for pictures and tests. */
    internal fun showForTest(state: OpeningState) {
        _state.value = state
    }
}
