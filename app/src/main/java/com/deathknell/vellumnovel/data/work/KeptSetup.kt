package com.deathknell.vellumnovel.data.work

import android.content.Context
import android.os.Build
import android.os.Environment
import com.deathknell.vellumnovel.BuildConfig
import com.deathknell.vellumnovel.data.engine.BackupLine
import com.deathknell.vellumnovel.data.engine.BackupManifest
import com.deathknell.vellumnovel.data.engine.BackupReader
import com.deathknell.vellumnovel.data.engine.BackupSource
import com.deathknell.vellumnovel.data.engine.BackupVisitor
import com.deathknell.vellumnovel.data.engine.BackupWriter
import com.deathknell.vellumnovel.data.engine.LibraryBackupManager
import com.deathknell.vellumnovel.data.engine.RestoreMode
import com.deathknell.vellumnovel.data.local.PreferencesStore
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.media.MediaPluginEntry
import com.deathknell.vellumnovel.data.media.MediaPluginList
import com.deathknell.vellumnovel.data.media.MediaPluginManager
import com.deathknell.vellumnovel.data.media.MediaStore
import com.deathknell.vellumnovel.data.migration.DirectStorageScanner
import com.deathknell.vellumnovel.data.plugins.PluginEntry
import com.deathknell.vellumnovel.data.plugins.PluginList
import com.deathknell.vellumnovel.data.plugins.PluginManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** The plugins and repos on this phone, without their code. It is fetched again from where it came from. */
@Serializable
data class PluginSetup(
    val plugins: List<PluginEntry> = emptyList(),
    /** Plugin id to the list it came from. */
    val from: Map<String, String> = emptyMap(),
    val off: Set<String> = emptySet(),
    val lists: List<PluginList> = emptyList(),
    val mediaPlugins: List<MediaPluginEntry> = emptyList(),
    val mediaFrom: Map<String, String> = emptyMap(),
    val mediaOff: Set<String> = emptySet(),
    val mediaLists: List<MediaPluginList> = emptyList()
) {
    val count: Int get() = plugins.size + mediaPlugins.size
    val isEmpty: Boolean get() = count == 0 && lists.isEmpty() && mediaLists.isEmpty()

    companion object {
        /** Its name among the settings of a backup file. */
        const val BACKUP_KEY = "plugins.setup"
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

        fun read(text: String?): PluginSetup? = text?.let { runCatching { json.decodeFromString<PluginSetup>(it.substringAfter(':')) }.getOrNull() }
        fun write(setup: PluginSetup): String = "m:" + json.encodeToString(setup)

        suspend fun of(novels: PluginManager, media: MediaPluginManager): PluginSetup {
            novels.loaded()
            media.loaded()
            val mine = novels.installed.value
            val watched = media.installed.value
            // What a list offers changes all the time and is loaded again when it is opened.
            return PluginSetup(
                plugins = mine.map { PluginEntry(it.id, it.name, it.site, it.lang, it.listedVersion.ifEmpty { it.version }, it.url, it.iconUrl) },
                from = mine.associate { it.id to it.listId },
                off = mine.filterNot { it.enabled }.mapTo(LinkedHashSet()) { it.id },
                lists = novels.lists.value.filter { it.id != PluginManager.OWN_LIST.id }.map { it.copy(entries = emptyList(), loadedAt = 0L) },
                mediaPlugins = watched.map { MediaPluginEntry(it.id, it.name, it.kind, it.site, it.lang, it.listedVersion.ifEmpty { it.version }, it.url, it.iconUrl, it.format, it.sampleQuery) },
                mediaFrom = watched.associate { it.id to it.listId },
                mediaOff = watched.filterNot { it.enabled }.mapTo(LinkedHashSet()) { it.id },
                mediaLists = media.lists.value.filterNot { MediaPluginManager.isBuiltInList(it.id) }.map { it.copy(entries = emptyList(), loadedAt = 0L) }
            )
        }
    }
}

/**
 * Keeps a small copy of the reader's sources, repos, pins and settings where removing the app does not delete it:
 * Documents/VellumNovel on the phone. After the app is put back it finds the file there and offers it once. The file
 * is an ordinary backup without books, and it names none of them.
 */
class SetupKeeper(
    private val context: Context,
    private val db: VellumDatabase,
    private val preferences: PreferencesStore,
    private val novels: PluginManager,
    private val media: MediaPluginManager,
    private val mediaStore: MediaStore,
    private val scope: CoroutineScope,
    private val folder: File = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), if (BuildConfig.TEST_APP) "VellumNovel test" else "VellumNovel"),
    private val mayUseFiles: () -> Boolean = { Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && runCatching { DirectStorageScanner.hasAllFilesPermission(context) }.getOrDefault(false) }
) {
    /** A copy of an earlier install. */
    data class Found(val sources: Int, val repos: Int, val savedAt: Long)

    data class State(
        val on: Boolean = true,
        val canUseFiles: Boolean = false,
        val keptAt: Long = 0L,
        /** Something from before that isn't in the app now. */
        val found: Found? = null,
        val bringing: Boolean = false
    )

    private val notes = context.getSharedPreferences("setup_keeper", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(State(on = notes.getBoolean(ON, true), keptAt = notes.getLong(KEPT_AT, 0L)))
    val state: StateFlow<State> = _state.asStateFlow()

    private val file get() = File(folder, "vellumnovel-sources.zip")
    private val before get() = File(folder, "vellumnovel-sources-before.zip")
    private val turn = Mutex()
    private var lastWritten = notes.getString(LAST, "").orEmpty()

    @OptIn(FlowPreview::class)
    fun start() {
        scope.launch(Dispatchers.IO) {
            look()
            combine(novels.installed, novels.lists, media.installed, media.lists, combine(preferences.preferencesFlow, mediaStore.state) { p, m -> p.hashCode() to m.settings.hashCode() }) { _, _, _, _, _ -> }
                // Adding a hundred plugins is one change, not a hundred.
                .debounce(WAIT_MS).collect { keep() }
        }
    }

    /** Also when the reader comes back from Android's settings, where file access is given. */
    fun refresh() { scope.launch(Dispatchers.IO) { look(); if (_state.value.keptAt == 0L) keep() } }

    fun setOn(on: Boolean) {
        notes.edit().putBoolean(ON, on).apply()
        _state.value = _state.value.copy(on = on)
        if (on) { lastWritten = ""; scope.launch(Dispatchers.IO) { keep() } }
    }

    private suspend fun look() = turn.withLock {
        val can = mayUseFiles()
        val found = if (!can || notes.getBoolean(ANSWERED, false)) null else runCatching { earlier()?.let { foundIn(it) } }.getOrNull()
        _state.value = _state.value.copy(canUseFiles = can, found = found)
    }

    /** The file of an earlier install: the main one as long as this install has not written its own. */
    private fun earlier(): File? = listOfNotNull(file.takeIf { !notes.getBoolean(MINE, false) }, before).firstOrNull { it.isFile }

    private suspend fun foundIn(f: File): Found? {
        var settings = emptyMap<String, String>()
        var own = 0
        var repos = 0
        val summary = BackupReader.visit(source(f), object : BackupVisitor {
            override suspend fun settings(values: Map<String, String>) { settings = values }
            override suspend fun line(line: BackupLine) { if (line.ownSource != null || line.feed != null) own++; if (line.repo != null) repos++ }
        })
        val kept = PluginSetup.read(settings[PluginSetup.BACKUP_KEY]) ?: PluginSetup()
        val now = PluginSetup.of(novels, media)
        val have = now.plugins.mapTo(HashSet()) { it.id }
        val haveMedia = now.mediaPlugins.mapTo(HashSet()) { it.id }
        val missing = kept.plugins.count { it.id !in have } + kept.mediaPlugins.count { it.id !in haveMedia }
        val mediaRepos = MediaStore.reposIn(settings[MediaStore.BACKUP_KEY]?.substringAfter(':')).count { url -> mediaStore.state.value.settings.repos.none { it.url == url } }
        val lists = kept.lists.count { l -> now.lists.none { it.id == l.id } } + kept.mediaLists.count { l -> now.mediaLists.none { it.id == l.id } }
        return Found(missing + own, repos + lists + mediaRepos, summary.createdAt).takeIf { missing + own + lists + mediaRepos + repos > 0 }
    }

    /** Puts everything from the earlier copy back. What is in the app already stays as it is. */
    fun bringBack(onDone: (String) -> Unit) {
        if (_state.value.bringing) return
        _state.value = _state.value.copy(bringing = true)
        scope.launch(Dispatchers.IO) {
            val text = try {
                turn.withLock {
                    val from = earlier() ?: error("no file")
                    val source = source(from)
                    val summary = LibraryBackupManager.check(source)
                    val result = LibraryBackupManager.restore(db, context.filesDir, source, summary, RestoreMode.ADD)
                    preferences.importAll(result.settings)
                    result.settings[MediaStore.BACKUP_KEY]?.let { MediaStore.importFrom(context.filesDir, it.substringAfter(':'), withSettings = true) }
                    val setup = PluginSetup.read(result.settings[PluginSetup.BACKUP_KEY])
                    if (setup != null) restore(setup)
                    answered()
                    if (setup == null || setup.count == 0) "Your settings are back" else "Your settings are back. Getting your sources now"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "That copy could not be read. Use a backup file under More, Backup."
            }
            _state.value = _state.value.copy(bringing = false)
            onDone(text)
        }
    }

    suspend fun restore(setup: PluginSetup) {
        novels.bringBack(setup.plugins, setup.from, setup.off, setup.lists)
        media.bringBack(setup.mediaPlugins, setup.mediaFrom, setup.mediaOff, setup.mediaLists)
    }

    /** The reader doesn't want it. The file itself stays where it is. */
    fun dismiss() { scope.launch { turn.withLock { answered() } } }

    private fun answered() {
        notes.edit().putBoolean(ANSWERED, true).apply()
        _state.value = _state.value.copy(found = null)
    }

    /** Writes the copy when something in it changed. */
    private suspend fun keep() = turn.withLock {
        val can = mayUseFiles()
        _state.value = _state.value.copy(canUseFiles = can)
        if (!can || !_state.value.on) return@withLock
        try {
            val settings = preferences.exportAll().filterKeys(::isPlain) +
                listOfNotNull(MediaStore.settingsFor(mediaStore.state.value)?.let { MediaStore.BACKUP_KEY to "m:$it" })
            val setup = PluginSetup.of(novels, media)
            val lines = buildList {
                db.customFeedDao().getAllOnce().forEach { add(BackupLine(feed = it.copy(password = ""))) }
                db.extensionRepoDao().getAllOnce().forEach { add(BackupLine(repo = it)) }
                db.installedExtensionDao().getAllOnce().forEach { add(BackupLine(ownSource = it)) }
            }
            // An app that was just put back has nothing to keep yet, and must not write over what was kept before.
            if (setup.isEmpty && lines.isEmpty() && !notes.getBoolean(MINE, false)) return@withLock
            val whole = settings.toSortedMap() + (PluginSetup.BACKUP_KEY to PluginSetup.write(setup))
            val key = "${whole.hashCode()}|${lines.hashCode()}"
            if (key == lastWritten && file.isFile) return@withLock
            withContext(Dispatchers.IO) {
                folder.mkdirs()
                val half = File(folder, file.name + ".part")
                half.outputStream().use { out ->
                    BackupWriter(out).use { w ->
                        w.start(BackupManifest(createdAt = System.currentTimeMillis(), appVersion = BuildConfig.VERSION_NAME, withBookText = false), whole, emptyList(), emptyList())
                        w.finish(lines.asSequence())
                    }
                }
                // Another install wrote that one. It waits under another name until the reader decided about it.
                if (!notes.getBoolean(MINE, false) && file.isFile) file.renameTo(before)
                check(half.renameTo(file)) { "rename" }
            }
            lastWritten = key
            val now = System.currentTimeMillis()
            notes.edit().putBoolean(MINE, true).putLong(KEPT_AT, now).putString(LAST, key).apply()
            _state.value = _state.value.copy(keptAt = now)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            File(folder, file.name + ".part").delete()
        }
    }

    private fun source(f: File) = object : BackupSource {
        override val sizeBytes: Long get() = f.length()
        override fun open() = f.inputStream()
    }

    companion object {
        private const val ON = "on"
        private const val ANSWERED = "answered"
        private const val MINE = "mine"
        private const val KEPT_AT = "kept_at"
        private const val LAST = "last"
        private const val WAIT_MS = 5_000L

        /** Only how the app looks and works. Titles and taste stay out of a file other apps may read. */
        internal fun isPlain(name: String): Boolean =
            !name.startsWith("novel_edit:") && !name.startsWith("taste_") && name != "library_choices" && name != "content_view"
    }
}
