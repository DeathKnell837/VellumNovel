package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.AppContainer
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import com.deathknell.vellumnovel.data.sources.SourceTrial
import com.deathknell.vellumnovel.data.extensions.AddedSource
import com.deathknell.vellumnovel.data.extensions.VellumExtensionSpec
import com.deathknell.vellumnovel.data.local.CustomFeedEntity
import com.deathknell.vellumnovel.data.local.ExtensionRepoEntity
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.sources.NovelSource
import com.deathknell.vellumnovel.data.sources.RssSerialSource
import com.deathknell.vellumnovel.ui.components.ConfirmDialog
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.Segments
import com.deathknell.vellumnovel.ui.components.VellumSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SheetColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
            .padding(start = Dimens.Page, end = Dimens.Page, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content
    )
}

@Composable
internal fun SourceSheet(
    source: NovelSource,
    status: SourceStatus,
    busy: Boolean,
    on: Boolean,
    onCheck: () -> Unit,
    onOpenSite: () -> Unit,
    onBrowse: () -> Unit,
    onRemove: (() -> Unit)?,
    onDismiss: () -> Unit,
    sourceFile: (() -> String)? = null
) = VellumSheet(title = source.meta.displayName, onDismiss = onDismiss) {
    SourceBody(source, status, busy, on, onCheck, onOpenSite, onBrowse, onRemove, sourceFile)
}

@Composable
internal fun SourceBody(
    source: NovelSource,
    status: SourceStatus,
    busy: Boolean,
    on: Boolean,
    onCheck: () -> Unit,
    onOpenSite: () -> Unit,
    onBrowse: () -> Unit,
    onRemove: (() -> Unit)?,
    sourceFile: (() -> String)? = null
) {
    val clipboard = LocalClipboardManager.current
    var askRemove by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    SheetColumn {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (source.meta.description.isNotBlank()) HelpText(source.meta.description)
            StatusLine(status, busy)
            if (!busy && status.detail.isNotEmpty()) HelpText(status.detail)
        }
        GroupCard {
            if (on) {
                ListRow(title = "Look through its novels", icon = Icons.Rounded.Explore, onClick = onBrowse)
                RowDivider()
            }
            ListRow(
                title = "Check now",
                subtitle = "Tries the list, a novel, its chapters and a real chapter",
                icon = Icons.Rounded.Refresh,
                onClick = { if (!busy) onCheck() }
            )
            RowDivider()
            ListRow(
                title = "Open site",
                subtitle = "Also when it wants to check you're human",
                icon = Icons.Rounded.Public,
                onClick = onOpenSite
            )
            if (sourceFile != null) {
                RowDivider()
                ListRow(
                    title = if (copied) "Copied" else "Copy for a friend",
                    subtitle = "They can save it as a file and add it",
                    icon = Icons.Rounded.ContentCopy,
                    onClick = {
                        clipboard.setText(AnnotatedString(sourceFile()))
                        copied = true
                    }
                )
            }
            if (onRemove != null) {
                RowDivider()
                ListRow(
                    title = "Remove",
                    icon = Icons.Rounded.DeleteOutline,
                    iconTint = MaterialTheme.colorScheme.error,
                    titleColor = MaterialTheme.colorScheme.error,
                    onClick = { askRemove = true }
                )
            }
        }
    }

    if (askRemove && onRemove != null) {
        ConfirmDialog(
            title = "Remove ${source.meta.displayName}?",
            text = "The source goes away. Novels you saved from it stay with all their saved chapters, but they get no new ones.",
            confirmLabel = "Remove",
            danger = true,
            onConfirm = { askRemove = false; onRemove() },
            onDismiss = { askRemove = false }
        )
    }
}

/** What one added list offers. [added] holds the ids and versions the reader already has. */
@Composable
internal fun SourceListSheet(
    list: ExtensionRepoEntity,
    offered: List<VellumExtensionSpec>,
    added: Map<String, Int>,
    onAdd: suspend (VellumExtensionSpec) -> Result<String>,
    onRefresh: suspend () -> String?,
    onRemove: () -> Unit,
    onDismiss: () -> Unit
) = VellumSheet(title = list.name, onDismiss = onDismiss) {
    SourceListBody(list, offered, added, onAdd, onRefresh, onRemove)
}

@Composable
internal fun SourceListBody(
    list: ExtensionRepoEntity,
    offered: List<VellumExtensionSpec>,
    added: Map<String, Int>,
    onAdd: suspend (VellumExtensionSpec) -> Result<String>,
    onRefresh: suspend () -> String?,
    onRemove: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var busyId by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var askRemove by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.padding(horizontal = Dimens.Page).padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (list.description.isNotBlank()) HelpText(list.description)
        problem?.let { Notice(text = it, isError = true) }
        if (offered.isEmpty()) {
            HelpText("Nothing to pick from yet. Look again to load the list.")
        } else {
            GroupCard(modifier = Modifier.weight(1f, fill = false)) {
                LazyColumn {
                    items(offered, key = { it.id }, contentType = { "source" }) { spec ->
                        val have = added[spec.normalizedId()]
                        ListRow(
                            title = spec.name,
                            subtitle = spec.description.ifBlank { null },
                            trailing = {
                                when {
                                    busyId == spec.id -> Text("Adding", style = MaterialTheme.typography.labelLarge)
                                    have != null && have >= spec.version ->
                                        Text("Added", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    else -> TextButton(
                                        enabled = busyId == null,
                                        onClick = {
                                            busyId = spec.id
                                            problem = null
                                            scope.launch {
                                                onAdd(spec).onFailure { problem = PlainError.of(it) }
                                                busyId = null
                                            }
                                        }
                                    ) { Text(if (have != null) "Update" else "Add") }
                                }
                            }
                        )
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SecondButton(
                text = if (refreshing) "Looking" else "Look again",
                enabled = !refreshing,
                onClick = {
                    refreshing = true
                    scope.launch {
                        problem = onRefresh()
                        refreshing = false
                    }
                },
                modifier = Modifier.weight(1f)
            )
            SecondButton(text = "Remove list", danger = true, onClick = { askRemove = true }, modifier = Modifier.weight(1f))
        }
    }

    if (askRemove) {
        ConfirmDialog(
            title = "Remove this list?",
            text = "Only the list goes away. Sources you added from it, and your novels, stay.",
            confirmLabel = "Remove",
            danger = true,
            onConfirm = { askRemove = false; onRemove() },
            onDismiss = { askRemove = false }
        )
    }
}

@Composable
internal fun AddSourceSheet(
    startAddress: String,
    onAdd: suspend (address: String, anyway: Boolean) -> Result<AddedSource>,
    onPickFile: () -> Unit,
    onOneAdded: (String) -> Unit,
    onListAdded: (Long) -> Unit,
    onDismiss: () -> Unit
) = VellumSheet(title = "Add a source", onDismiss = onDismiss) {
    AddSourceBody(startAddress, onAdd, onPickFile, onOneAdded, onListAdded)
}

@Composable
internal fun AddSourceBody(
    startAddress: String,
    onAdd: suspend (address: String, anyway: Boolean) -> Result<AddedSource>,
    onPickFile: () -> Unit,
    onOneAdded: (String) -> Unit,
    onListAdded: (Long) -> Unit
) {
    val scope = rememberCoroutineScope()
    var address by rememberSaveable { mutableStateOf(startAddress) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var doubt by remember { mutableStateOf<AddedSource.Doubtful?>(null) }
    fun add(anyway: Boolean) {
        busy = true
        problem = null
        scope.launch {
            onAdd(address, anyway).onSuccess {
                when (it) {
                    is AddedSource.One -> onOneAdded(it.name)
                    is AddedSource.Several -> onListAdded(it.listId)
                    is AddedSource.Doubtful -> doubt = it
                }
            }.onFailure { problem = PlainError.of(it) }
            busy = false
        }
    }
    SheetColumn {
        HelpText("Paste the address of a source file. The address of a free novel site often works too.")
        Field("Web address", address, { address = it; problem = null; doubt = null }, KeyboardType.Uri, placeholder = "https://")
        problem?.let { Notice(text = it, isError = true) }
        doubt?.let { TrialResult(it) }
        if (doubt == null || busy) {
            MainButton(
                text = if (busy) "Trying a novel and a chapter" else "Add",
                enabled = !busy && address.isNotBlank(),
                onClick = { add(anyway = false) },
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            SecondButton(
                text = if (doubt?.trial?.trackingOnly == true) "Add it for tracking only" else "Add it anyway",
                onClick = { add(anyway = true) },
                modifier = Modifier.fillMaxWidth()
            )
        }
        GroupCard {
            ListRow(
                title = "Pick a file on this phone",
                subtitle = "A source file someone sent you",
                icon = Icons.Rounded.FolderOpen,
                onClick = onPickFile
            )
        }
        HelpText("Only add sites that share novels with their writers' okay.")
    }

}

/** What worked on a site and what didn't, one line for each part. */
@Composable
internal fun TrialResult(found: AddedSource.Doubtful) {
    val trial = found.trial
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            if (trial.trackingOnly) "${found.name}: tracking only" else "${found.name}: not everything works",
            style = MaterialTheme.typography.titleMedium
        )
        HelpText(trial.inWords())
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SourceTrial.Step.entries.forEach { step ->
                val name = when (step) {
                    SourceTrial.Step.LIST -> "List of novels"
                    SourceTrial.Step.BOOK -> "A novel's page"
                    SourceTrial.Step.CHAPTERS -> "The chapter list"
                    SourceTrial.Step.TEXT -> "A chapter's text"
                }
                val at = trial.failedAt ?: SourceTrial.Step.CHAPTERS
                val (icon, tint, word) = when {
                    step < at -> Triple(Icons.Rounded.CheckCircle, MaterialTheme.colorScheme.primary, "works")
                    step == at -> Triple(Icons.Rounded.ErrorOutline, MaterialTheme.colorScheme.error, "doesn't work")
                    else -> Triple(Icons.Rounded.RemoveCircleOutline, MaterialTheme.colorScheme.onSurfaceVariant, "wasn't tried")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("$name $word", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

internal data class FeedDraft(val catalog: Boolean, val address: String, val name: String, val user: String, val password: String)

@Composable
internal fun AddFeedSheet(
    onAdd: suspend (FeedDraft) -> Result<String>,
    onAdded: (String) -> Unit,
    onDismiss: () -> Unit
) = VellumSheet(title = "Add a feed", onDismiss = onDismiss) {
    AddFeedBody(onAdd, onAdded)
}

@Composable
internal fun AddFeedBody(
    onAdd: suspend (FeedDraft) -> Result<String>,
    onAdded: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var kind by rememberSaveable { mutableStateOf(0) }
    var address by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val catalog = kind == 1
    SheetColumn {
        Segments(options = listOf("Story feed", "Book catalog"), selectedIndex = kind, onSelect = { kind = it; problem = null })
        HelpText(
            if (catalog) "Your own book collection on the web, such as Calibre or Kavita. It shows whole books you can save."
            else "Many writers have a feed on their own site. It shows new chapters as they come out."
        )
        Field("Web address", address, { address = it; problem = null }, KeyboardType.Uri, placeholder = "https://")
        Field("Name (you can leave this empty)", name, { name = it })
        if (catalog) {
            Field("User name, if it needs one", user, { user = it })
            Field("Password, if it needs one", password, { password = it }, KeyboardType.Password, hidden = true)
        }
        problem?.let { Notice(text = it, isError = true) }
        MainButton(
            text = if (busy) "Looking at it" else "Add",
            enabled = !busy && address.isNotBlank(),
            onClick = {
                busy = true
                problem = null
                scope.launch {
                    onAdd(FeedDraft(catalog, address, name, user, password)).onSuccess(onAdded).onFailure { problem = PlainError.of(it) }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
    }

}

@Composable
internal fun FeedSheet(
    feed: CustomFeedEntity,
    onBrowse: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit
) = VellumSheet(title = feed.name, onDismiss = onDismiss) {
    FeedBody(feed, onBrowse, onRemove)
}

@Composable
internal fun FeedBody(
    feed: CustomFeedEntity,
    onBrowse: () -> Unit,
    onRemove: () -> Unit
) {
    var askRemove by remember { mutableStateOf(false) }
    SheetColumn {
        HelpText(if (feed.isCatalog) "Book catalog" else "Story feed")
        GroupCard {
            ListRow(title = "Open in Discover", icon = Icons.Rounded.Explore, onClick = onBrowse)
            RowDivider()
            ListRow(
                title = "Remove",
                icon = Icons.Rounded.DeleteOutline,
                iconTint = MaterialTheme.colorScheme.error,
                titleColor = MaterialTheme.colorScheme.error,
                onClick = { askRemove = true }
            )
        }
    }

    if (askRemove) {
        ConfirmDialog(
            title = "Remove ${feed.name}?",
            text = "It no longer shows in Discover. Books and chapters you saved from it stay.",
            confirmLabel = "Remove",
            danger = true,
            onConfirm = { askRemove = false; onRemove() },
            onDismiss = { askRemove = false }
        )
    }
}

/** Reads the feed once before keeping it, so a wrong address is noticed right away. */
internal suspend fun addFeed(container: AppContainer, draft: FeedDraft): Result<String> = withContext(Dispatchers.IO) {
    try {
        val registry = container.sourceRegistry
        val typed = draft.address.trim()
        val url = if ("://" in typed) typed else "https://$typed"
        val host = url.substringAfter("://").substringBefore('/').removePrefix("www.")
        val feed: CustomFeedEntity = if (draft.catalog) {
            val raw = container.httpClient.getString(
                url, sourceDisplayName = host,
                basicAuthUser = draft.user.trim().takeIf { it.isNotEmpty() }, basicAuthPass = draft.password, maxRetries = 1
            )
            if (registry.opds.parseOpdsEntries(raw, url, host).isEmpty() && registry.opds.sections(raw, url).isEmpty()) {
                throw PlainException("There is no book catalog at that address. Look for the catalog address in your collection's settings.")
            }
            CustomFeedEntity(name = draft.name.trim().ifEmpty { host }, url = url, feedType = "OPDS", username = draft.user.trim(), password = draft.password)
        } else {
            val address = RssSerialSource.normalizeFeedUrl(url)
            val raw = container.httpClient.getString(address, sourceDisplayName = host, maxRetries = 1)
            val (novel, chapters) = registry.rssSerial.parseSerialFeed(raw, address, host)
            if (chapters.isEmpty()) throw PlainException("There is no story feed at that address. Look for a link called feed on the writer's site.")
            CustomFeedEntity(name = draft.name.trim().ifEmpty { novel.title }, url = address, feedType = "RSS")
        }
        val dao = container.database.customFeedDao()
        if (dao.getAllOnce().any { it.url == feed.url && it.feedType == feed.feedType }) throw PlainException("You already added this one.")
        dao.insert(feed)
        Result.success(feed.name)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}

@Composable
internal fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    keyboard: KeyboardType = KeyboardType.Text,
    placeholder: String = "",
    hidden: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = { if (placeholder.isNotEmpty()) Text(placeholder) },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth()
    )
}
