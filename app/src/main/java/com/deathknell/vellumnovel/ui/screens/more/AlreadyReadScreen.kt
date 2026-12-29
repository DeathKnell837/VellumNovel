package com.deathknell.vellumnovel.ui.screens.more

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.ReadTitleEntity
import com.deathknell.vellumnovel.data.local.Shelves
import com.deathknell.vellumnovel.data.local.wasOpened
import com.deathknell.vellumnovel.data.taste.ListedTitle
import com.deathknell.vellumnovel.data.taste.ReadTitleRepository
import com.deathknell.vellumnovel.data.taste.ReadingListParser
import com.deathknell.vellumnovel.data.taste.TagWords
import com.deathknell.vellumnovel.data.taste.TitleIndex
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.Segments
import com.deathknell.vellumnovel.ui.components.VellumSheet
import com.deathknell.vellumnovel.ui.screens.discover.Card
import com.deathknell.vellumnovel.ui.screens.discover.PlainField
import com.deathknell.vellumnovel.ui.screens.discover.PlainState
import com.deathknell.vellumnovel.ui.screens.discover.UndoRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.charset.Charset

private enum class Adding { WAYS, PASTE }

/** The novels Discover keeps away because the reader knows them already. */
@Composable
fun AlreadyReadScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val repo = container.readTitles
    val items by repo.items.collectAsStateWithLifecycle<List<ReadTitleEntity>?>(initialValue = null)
    val library by remember { container.database.novelDao().observeLibrary() }.collectAsStateWithLifecycle(initialValue = emptyList())

    var search by rememberSaveable { mutableStateOf("") }
    var showHidden by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf<Adding?>(null) }
    var pasted by rememberSaveable { mutableStateOf("") }
    // Taken off just now. They stay in their place with an undo until the page is left.
    var removed by remember { mutableStateOf<Map<String, ReadTitleEntity>>(emptyMap()) }

    fun add(titles: List<ListedTitle>, origin: String) {
        adding = null
        pasted = ""
        scope.launch {
            val n = repo.add(titles, origin)
            onMessage(when { n == 0 -> "These are all on your list already"; n == 1 -> "1 title added"; else -> "$n titles added" })
        }
    }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val text = readText(context, uri)
            if (text.isNullOrBlank()) onMessage("That file has no text the app can read") else {
                pasted = text
                adding = Adding.PASTE
            }
        }
    }

    val hidden = (items.orEmpty() + removed.values).any { it.origin == ReadTitleRepository.HIDDEN }
    val rows = remember(items, removed, search, showHidden, hidden) {
        val key = TagWords.compact(search)
        (items.orEmpty() + removed.values).distinctBy { it.titleKey }
            .filter { (it.origin == ReadTitleRepository.HIDDEN) == (showHidden && hidden) }
            .filter { key.isEmpty() || key in TagWords.compact(it.title) || key in TagWords.compact(it.author) }
            .sortedBy { it.title.lowercase().removePrefix("the ") }
    }
    val count = items.orEmpty().count { (it.origin == ReadTitleRepository.HIDDEN) == (showHidden && hidden) }

    BackPage(
        title = "Already read",
        onBack = onBack,
        actions = { IconButton(onClick = { adding = Adding.WAYS }) { Icon(Icons.Rounded.Add, contentDescription = "Add titles", tint = MaterialTheme.colorScheme.primary) } }
    ) {
        if (items == null) return@BackPage
        if (items.isNullOrEmpty() && removed.isEmpty()) {
            item(key = "empty") {
                PlainState("No titles yet", "Put the novels you know on this list and Discover leaves them out. You can paste a whole list at once.", "Add titles") { adding = Adding.WAYS }
            }
            return@BackPage
        }
        if (hidden) item(key = "kinds") {
            Segments(listOf("Already read", "Don't show"), if (showHidden) 1 else 0, { showHidden = it == 1 })
        }
        item(key = "search") { PlainField(search, { search = it }, if (count == 1) "Search 1 title" else "Search $count titles") }
        if (rows.isEmpty()) item(key = "none") {
            HelpText(if (search.isNotBlank()) "No title like that on this list." else "Nothing on this list.", Modifier.padding(vertical = 20.dp))
        }
        items(rows, key = { it.titleKey }, contentType = { "title" }) { item ->
            if (item.titleKey in removed) {
                UndoRow(item.title, "Taken off the list") {
                    removed = removed - item.titleKey
                    scope.launch { repo.putBack(item) }
                }
            } else TitleRow(item) {
                removed = removed + (item.titleKey to item)
                scope.launch { repo.remove(item.titleKey) }
            }
        }
    }

    when (adding) {
        Adding.WAYS -> VellumSheet("Add titles", onDismiss = { adding = null }) {
            AddWaysBody(
                finished = library.filter(::isFinished).size,
                all = library.size,
                onTitle = { add(listOf(ReadingListParser.parseLine(it) ?: ListedTitle(it)), ReadTitleRepository.MANUAL) },
                onPaste = { adding = Adding.PASTE },
                onFile = { runCatching { pickFile.launch(arrayOf("text/*")) }.onFailure { onMessage("This phone has no app to pick files with") } },
                onLibrary = { onlyFinished ->
                    add(
                        library.filter { !onlyFinished || isFinished(it) }.map { ListedTitle(it.title, it.author.takeUnless { a -> a == "Unknown Author" }.orEmpty()) },
                        ReadTitleRepository.LIBRARY
                    )
                }
            )
        }
        Adding.PASTE -> VellumSheet("Paste a list", onDismiss = { adding = null }) {
            val known by repo.index.collectAsStateWithLifecycle()
            PasteBody(pasted, { pasted = it }, known) { add(it, ReadTitleRepository.IMPORT) }
        }
        null -> Unit
    }
}

private fun isFinished(n: NovelEntity) = n.categoryId == Shelves.FINISHED || (n.wasOpened && n.totalChapters > 0 && n.unreadChapters == 0)

@Composable
private fun TitleRow(item: ReadTitleEntity, onRemove: () -> Unit) = Card {
    Row(modifier = Modifier.heightIn(min = 60.dp).padding(start = 18.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.author.isNotBlank()) Text(item.author, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Rounded.Close, contentDescription = "Take ${item.title} off the list", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ColumnScope.AddWaysBody(
    finished: Int,
    all: Int,
    onTitle: (String) -> Unit,
    onPaste: () -> Unit,
    onFile: () -> Unit,
    onLibrary: (onlyFinished: Boolean) -> Unit
) {
    var title by rememberSaveable { mutableStateOf("") }
    val margin = Modifier.padding(horizontal = Dimens.Page)
    PlainField(title, { title = it }, "Type one title", margin, onDone = { if (title.isNotBlank()) onTitle(title.trim()) })
    if (title.isNotBlank()) MainButton("Add this title", { onTitle(title.trim()) }, margin.fillMaxWidth().padding(top = 12.dp))
    Spacer(Modifier.height(16.dp))
    GroupCard {
        ListRow("Paste a list", subtitle = "One title on each line", icon = Icons.Rounded.ContentPaste, onClick = onPaste)
        RowDivider()
        ListRow("Open a text file", subtitle = "A .txt file with one title on each line", icon = Icons.Rounded.Description, onClick = onFile)
        if (finished > 0) {
            RowDivider()
            ListRow("Finished books in my library", subtitle = books(finished), icon = Icons.AutoMirrored.Rounded.LibraryBooks, onClick = { onLibrary(true) })
        }
        if (all > finished) {
            RowDivider()
            ListRow("Every book in my library", subtitle = books(all), icon = Icons.AutoMirrored.Rounded.LibraryBooks, onClick = { onLibrary(false) })
        }
    }
}

private fun books(n: Int) = if (n == 1) "1 book" else "$n books"

@Composable
internal fun ColumnScope.PasteBody(text: String, onText: (String) -> Unit, known: TitleIndex, onAdd: (List<ListedTitle>) -> Unit) {
    val found by produceState<Pair<List<ListedTitle>, Int>?>(null, text, known) {
        if (text.isBlank()) value = null else {
            delay(200) // while typing
            value = withContext(Dispatchers.Default) {
                val all = ReadingListParser.parse(text)
                val new = ReadTitleRepository.newOnes(all, known)
                new to all.size - new.size
            }
        }
    }
    val (new, there) = found ?: (emptyList<ListedTitle>() to 0)
    val line = when {
        text.isBlank() || found == null -> ""
        new.isEmpty() && there == 0 -> "No titles found in this text yet."
        new.isEmpty() -> "These are all on your list already."
        else -> "Reads as: " + new.take(3).joinToString(", ") { it.title } + (if (new.size > 3) ", and ${new.size - 3} more" else "") +
            "." + when (there) { 0 -> ""; 1 -> " One title is on your list already."; else -> " $there titles are on your list already." }
    }
    Column(modifier = Modifier.imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Dimens.Page), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PlainField(text, onText, "One title on each line. Numbers, dots and \"by author\" are fine.", lines = 7)
        if (line.isNotEmpty()) HelpText(line)
        MainButton(
            when (new.size) { 0 -> "Add titles"; 1 -> "Add 1 title"; else -> "Add ${new.size} titles" },
            { onAdd(new) }, Modifier.fillMaxWidth(), enabled = new.isNotEmpty()
        )
    }
}

private const val LARGEST_FILE = 2_000_000

/** Null when it is no text file. */
private suspend fun readText(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
    runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readNBytesUpTo(LARGEST_FILE) } ?: return@runCatching null
        decodeText(bytes)
    }.getOrNull()
}

private fun java.io.InputStream.readNBytesUpTo(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val part = ByteArray(16_384)
    while (out.size() < max) {
        val n = read(part)
        if (n < 0) break
        out.write(part, 0, n)
    }
    return out.toByteArray()
}

/** Notes saved on a computer are often not UTF-8. */
internal fun decodeText(bytes: ByteArray): String? {
    fun starts(vararg b: Int) = bytes.size >= b.size && b.indices.all { bytes[it] == b[it].toByte() }
    if (starts(0xFF, 0xFE)) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
    if (starts(0xFE, 0xFF)) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
    if (bytes.any { it == 0.toByte() }) return null
    val text = String(bytes, Charsets.UTF_8)
    return if ('\uFFFD' in text) String(bytes, Charset.forName("windows-1252")) else text
}
