package com.deathknell.vellumnovel.data.media

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.plugins.PluginPictures
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** A source with its switch, as the Media tab and the sources page show it. */
data class MediaSourceRow(val info: MediaSourceInfo, val on: Boolean, val fromRepo: String?)

/** What a search across all kinds found on one source. */
data class MediaSearchHit(val source: MediaSourceInfo, val items: List<MediaItem>, val failed: Boolean = false)

/** Everything the Media tab needs: sources and their switches, repos, plugins, browsing, covers, saved items and progress. */
class MediaCenter(
    private val context: Context,
    private val scope: CoroutineScope,
    val store: MediaStore = MediaStore(context.filesDir.resolve("media/state.json"), scope),
    private val builtIn: MediaRepoFile = readBuiltIn(context),
    val mediaPlugins: MediaPluginManager? = null,
    val covers: MediaCoverStore = MediaCoverStore(context.filesDir.resolve("media/covers"), scope),
    /** Hears how far downloads are, for the notification. Null when there is nothing to do. */
    private val onWork: (com.deathknell.vellumnovel.data.work.WorkText?) -> Unit = {},
    private val onDownloadsEnded: (List<MediaDownload>) -> Unit = {}
) {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** Filled by browsing, read by the item page, so an item needs no second trip to the site. */
    private val items = ConcurrentHashMap<String, MediaItem>()
    private val pages = ConcurrentHashMap<String, List<MediaItem>>()
    private val mixPages = ConcurrentHashMap<String, List<MediaItem>>()
    private val partCache = ConcurrentHashMap<String, List<MediaPart>>()
    private val adapterCache = ConcurrentHashMap<String, MediaAdapter>()
    private val testStubs = ConcurrentHashMap.newKeySet<String>()

    val sources: StateFlow<List<MediaSourceRow>> = combine(
        store.state,
        mediaPlugins?.installed ?: flowOf(emptyList())
    ) { state, plugins -> rows(state.settings, plugins) }
        .stateIn(scope, SharingStarted.Eagerly, rows(store.state.value.settings, mediaPlugins?.installed?.value.orEmpty()))

    val builtInName: String get() = builtIn.name

    private fun rows(settings: MediaSettings, plugins: List<InstalledMediaPlugin>): List<MediaSourceRow> {
        val seen = HashSet<String>()
        val out = ArrayList<MediaSourceRow>()
        builtIn.sources.forEach { s ->
            if (seen.add(s.id)) out += MediaSourceRow(s, allowed(s, settings) && (settings.switched[s.id] ?: s.onByDefault), null)
        }
        settings.repos.forEach { repo ->
            repo.sources.forEach { s ->
                val id = if (s.id in seen) "${Uri.parse(repo.url).host}:${s.id}" else s.id
                if (seen.add(id)) {
                    val info = s.copy(id = id)
                    out += MediaSourceRow(info, allowed(info, settings) && (settings.switched[id] ?: info.onByDefault), repo.name)
                }
            }
        }
        plugins.forEach { p ->
            val info = p.toSourceInfo()
            if (seen.add(info.id)) {
                out += MediaSourceRow(info, p.enabled && (settings.switched[info.id] ?: true), "Plugin")
            }
        }
        return out
    }

    /** 18+ sources count as off, wherever they are listed, while 18+ is off. */
    private fun allowed(info: MediaSourceInfo, settings: MediaSettings) = !info.mature || settings.showMature

    /** Whether an item from history or Saved may be shown now. Titles from 18+ sources hide while 18+ is off. */
    fun mayShow(item: MediaItem): Boolean {
        val settings = store.state.value.settings
        if (settings.showMature) return true
        return !isMature(item)
    }

    fun isMature(item: MediaItem): Boolean = sources.value.firstOrNull { it.info.id == item.sourceId }?.info?.mature == true

    fun setShowMature(on: Boolean) = store.settings { it.copy(showMature = on) }

    fun source(id: String): MediaSourceInfo? = sources.value.firstOrNull { it.info.id == id }?.info
    fun onSources(kind: MediaKind): List<MediaSourceInfo> = sources.value.filter { it.on && it.info.mediaKind == kind }.map { it.info }

    fun setOn(id: String, on: Boolean) {
        val base = sources.value.firstOrNull { it.info.id == id }?.info ?: return
        store.settings { s -> s.copy(switched = if (on == base.onByDefault) s.switched - id else s.switched + (id to on)) }
    }

    fun adapter(info: MediaSourceInfo): MediaAdapter? {
        if (info.type == MediaSourceInfo.TYPE_PLUGIN) return mediaPlugins?.adapter(info.id)
        if (info.type !in MediaSourceInfo.TYPES || info.opensSiteOnly) return null
        val key = "${info.id}|${info.type}|${info.query}|${info.channelId}"
        return adapterCache.getOrPut(key) {
            when (info.type) {
                MediaSourceInfo.TYPE_ARCHIVE -> ArchiveAdapter(info, http, json)
                MediaSourceInfo.TYPE_PEPPER -> PepperCarrotAdapter(info, http, json)
                MediaSourceInfo.TYPE_COMMONS -> CommonsAdapter(info, http, json)
                MediaSourceInfo.TYPE_YOUTUBE -> YouTubeAdapter(info, http, json) { store.state.value.settings.youtubeKey }
                else -> return null
            }
        }
    }

    fun cached(sourceId: String): List<MediaItem>? = pages[sourceId]
    fun cachedMix(key: String): List<MediaItem>? = mixPages[key]

    fun item(key: String): MediaItem? = items[key]
        ?: store.state.value.saved.firstOrNull { it.key == key }
        ?: store.state.value.progress.firstOrNull { it.item.key == key }?.item
        ?: downloads.itemOf(key)

    fun remember(list: List<MediaItem>) = list.forEach { items[it.key] = it }

    /** Saves/unsaves an item and prefetches its cover so it opens fast next time. */
    fun toggleSaved(item: MediaItem) {
        val wasSaved = store.state.value.saved.any { it.key == item.key }
        val knownIds = partCache[item.key]?.map { it.id }?.toSet().orEmpty()
        store.toggleSaved(item, knownPartIds = knownIds)
        if (!wasSaved) covers.prefetch(item, coverCallFactory())
    }

    /** Clears any "new" badge on [item] when the user opens it. */
    fun markOpened(item: MediaItem) {
        val cachedParts = partCache[item.key]
        if (!cachedParts.isNullOrEmpty()) store.recordPartsSeen(item.key, cachedParts.map { it.id })
        else store.clearNewMark(item.key)
        covers.prefetch(item, coverCallFactory())
    }

    /** Records the latest loaded parts as seen so new badge clears and future checks compare from here. */
    fun markSeen(item: MediaItem, parts: List<MediaPart>) {
        if (parts.isNotEmpty()) store.recordPartsSeen(item.key, parts.map { it.id })
    }

    /**
     * Checks saved comics and shows for new chapters/episodes.
     * Rate-limited to once every 30 minutes per item unless [force] is true.
     */
    suspend fun checkSavedUpdates(section: MediaSection? = null, force: Boolean = false): Int = coroutineScope {
        val now = System.currentTimeMillis()
        val state = store.state.value
        val targets = state.saved.filter { item ->
            val kind = MediaKind.of(item.kind) ?: return@filter false
            if (section != null && kind.section != section) return@filter false
            if (!mayShow(item)) return@filter false
            if (item.sourceId in testStubs) return@filter false
            val src = source(item.sourceId) ?: return@filter false
            if (src.opensSiteOnly) return@filter false
            val lastCheck = state.updates[item.key]?.checkedAt ?: 0L
            force || (now - lastCheck) >= UPDATE_CHECK_GAP_MS
        }
        if (targets.isEmpty()) return@coroutineScope state.updates.values.count { it.newCount > 0 }

        targets.map { item ->
            async(Dispatchers.IO) {
                val src = source(item.sourceId) ?: return@async
                val adapter = adapter(src) ?: return@async
                val fresh = withTimeoutOrNull(15_000) { runCatching { adapter.parts(item) }.getOrNull() } ?: return@async
                if (fresh.isNotEmpty()) {
                    partCache[item.key] = fresh
                    store.recordPartsChecked(item.key, fresh.map { it.id }, now)
                }
            }
        }.awaitAll()
        covers.prune(state.saved.map { it.key }.toSet() + state.progress.map { it.item.key }.toSet() + downloads.list.value.map { it.item.key })
        store.state.value.updates.values.count { it.newCount > 0 }
    }

    /** Looks at all saved titles and gives back those that got something since the last look, with how much. */
    suspend fun newlyFound(): List<Pair<MediaItem, Int>> {
        val before = store.state.value.updates
        checkSavedUpdates(force = true)
        val after = store.state.value
        return after.saved.filter(::mayShow).mapNotNull { item ->
            val more = (after.updates[item.key]?.newCount ?: 0) - (before[item.key]?.newCount ?: 0)
            if (more > 0) item to more else null
        }
    }

    /** The first page of a source, or more of it with [page]. Kept for the session. */
    suspend fun browse(info: MediaSourceInfo, page: Int = 1): List<MediaItem> {
        if (info.id in testStubs) return if (page == 1) pages[info.id].orEmpty() else emptyList()
        val adapter = adapter(info) ?: return emptyList()
        val found = withContext(Dispatchers.IO) { adapter.list(page) }
        remember(found)
        pages[info.id] = if (page == 1) found else (pages[info.id].orEmpty() + found).distinctBy { it.key }
        return pages[info.id].orEmpty()
    }

    /**
     * Fetches a mixed page from all enabled non-site sources concurrently, interleaving results
     * round-robin so Browse opens on variety from every source. Returns items and failed source names.
     */
    suspend fun browseMix(mixKey: String, sourceList: List<MediaSourceInfo>, page: Int = 1): Pair<List<MediaItem>, List<String>> = coroutineScope {
        val active = sourceList.filter { !it.opensSiteOnly }
        if (active.isEmpty()) return@coroutineScope emptyList<MediaItem>() to emptyList()
        val turns = Semaphore(AT_ONCE)
        val results = active.map { s ->
            async(Dispatchers.IO) {
                val list = turns.withPermit { ask { withTimeoutOrNull(15_000) { browse(s, page) } } }
                Triple(s, list, list == null)
            }
        }.awaitAll()
        val failed = results.filter { it.third }.map { it.first.name }
        val lists = results.mapNotNull { it.second?.takeIf { l -> l.isNotEmpty() } }
        val mixed = ArrayList<MediaItem>()
        val maxLen = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            for (l in lists) {
                if (i < l.size) mixed += l[i]
            }
        }
        val combined = if (page == 1) mixed.distinctBy { it.key }
        else (mixPages[mixKey].orEmpty() + mixed).distinctBy { it.key }
        mixPages[mixKey] = combined
        combined to failed
    }

    /** Only for the picture tests: what a source shows without asking it. */
    fun showForTest(sourceId: String, list: List<MediaItem>, parts: Map<String, List<MediaPart>> = emptyMap()) {
        testStubs += sourceId
        mixPages.clear()
        remember(list); pages[sourceId] = list; partCache.putAll(parts)
    }

    suspend fun parts(item: MediaItem): List<MediaPart> {
        partCache[item.key]?.let { return it }
        downloads.loaded()
        // Without a connection, or when the source is gone, the list from the day of the download still opens what is here.
        val kept = downloads.partsOf(item.key)
        val adapter = source(item.sourceId)?.let(::adapter) ?: return kept
        return try {
            withContext(Dispatchers.IO) { adapter.parts(item) }.also { partCache[item.key] = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            kept.ifEmpty { throw e }
        }
    }

    suspend fun open(item: MediaItem, part: MediaPart): Playable {
        downloads.loaded()
        withContext(Dispatchers.IO) { downloads.copyOf(item, part) }?.let { return it }
        return fromSource(item, part)
    }

    private suspend fun fromSource(item: MediaItem, part: MediaPart): Playable {
        val info = source(item.sourceId) ?: error("This source is gone")
        val adapter = adapter(info) ?: return Playable.Web(item.pageUrl.ifBlank { info.url })
        return withContext(Dispatchers.IO) { adapter.open(item, part) }
    }

    /** The sources of [section] a search asks. Site sources answer with their own search page instead. */
    fun searched(section: MediaSection): List<MediaSourceInfo> =
        sources.value.filter { it.on && !it.info.opensSiteOnly && it.info.mediaKind?.section == section }.map { it.info }

    /** Searches [among] and hands over each answer the moment it comes in, so one slow site doesn't hold up the rest. */
    fun search(words: String, among: List<MediaSourceInfo>): Flow<MediaSearchHit> = channelFlow {
        val turns = Semaphore(AT_ONCE)
        among.forEach { info ->
            launch(Dispatchers.IO) {
                val found = turns.withPermit { ask { withTimeoutOrNull(20_000) { adapter(info)?.search(words, 1).orEmpty() } } }
                send(if (found == null) MediaSearchHit(info, emptyList(), failed = true) else MediaSearchHit(info, found.also(::remember)))
            }
        }
    }

    /** Null when the site gave an error. Being stopped is passed on, it is no error of the site. */
    private suspend fun <T> ask(what: suspend () -> T?): T? = try {
        what()
    } catch (e: TimeoutCancellationException) {
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    fun siteSearch(info: MediaSourceInfo, words: String): String? =
        info.searchUrl.takeIf { it.contains("{q}") }?.replace("{q}", Uri.encode(words.trim()))

    private fun coverCallFactory(): Call.Factory = Call.Factory { req ->
        if (PluginPictures.pluginOf(req.url) != null && mediaPlugins != null) {
            val plugin = PluginPictures.pluginOf(req.url)?.removePrefix(InstalledMediaPlugin.PICTURE_PREFIX)?.let(mediaPlugins::pluginById)
            val own = plugin?.site?.toHttpUrlOrNull()?.host == req.url.host
            val clean = req.newBuilder().header("Referer", "${req.url.scheme}://${req.url.host}/")
            plugin?.pictureHeaders?.forEach { (k, v) -> if (own || k.equals("Referer", ignoreCase = true)) runCatching { clean.header(k, v) } }
            mediaPlugins.network.pictureClient.newCall(clean.removeHeader("Cookie").build())
        } else {
            http.newCall(req)
        }
    }

    // Repos added by link.

    sealed interface RepoAnswer {
        /** [leftOut] names each source that was skipped, with why. */
        data class Added(val name: String, val count: Int, val leftOut: List<String> = emptyList()) : RepoAnswer
        data class Failed(val reason: String) : RepoAnswer
    }

    suspend fun addRepo(link: String): RepoAnswer = withContext(Dispatchers.IO) {
        val url = link.trim().let { if (it.startsWith("http://")) "https://" + it.removePrefix("http://") else it }
        if (!url.startsWith("https://")) return@withContext RepoAnswer.Failed("The link has to start with https://")
        if (url == OFFICIAL_REPO || store.state.value.settings.repos.any { it.url == url }) return@withContext RepoAnswer.Failed("This list is already added")
        readRepo(url)
    }

    /** Adds one of [MediaPicks]. They live in a list of their own, which has no address to look for news at. */
    fun addPick(pick: MediaSourceInfo) = store.settings { s ->
        val old = s.repos.firstOrNull { it.url == PICKS_LIST }
        val now = AddedMediaRepo(PICKS_LIST, "Recommended", (old?.sources.orEmpty().filterNot { it.id == pick.id } + pick), Long.MAX_VALUE)
        s.copy(repos = if (old == null) s.repos + now else s.repos.map { if (it.url == PICKS_LIST) now else it }, switched = s.switched - pick.id)
    }

    fun removePick(id: String) {
        val left = store.state.value.settings.repos.firstOrNull { it.url == PICKS_LIST }?.sources.orEmpty().filterNot { it.id == id }
        if (left.isEmpty()) removeRepo(PICKS_LIST)
        else store.settings { s -> s.copy(repos = s.repos.map { if (it.url == PICKS_LIST) it.copy(sources = left) else it }, switched = s.switched - id) }
    }

    /** The recommended sources, tried on this phone. */
    val picks: MediaPickTester by lazy { MediaPickTester(context.filesDir.resolve("media/picks.json"), scope, this) }

    /** Gets the newest version of an added list. What the reader switched on or off stays. */
    suspend fun refreshRepo(url: String): RepoAnswer = withContext(Dispatchers.IO) { readRepo(url) }

    private fun readRepo(url: String): RepoAnswer {
        val text = runCatching {
            http.newCall(Request.Builder().url(rawGitHub(url)).build()).execute().use { r ->
                if (!r.isSuccessful) error("The site answered ${r.code}")
                val body = r.body ?: error("Empty answer")
                if ((body.contentLength()) > MAX_REPO_BYTES) error("The file is too big for a repo")
                body.string().take(MAX_REPO_BYTES)
            }
        }.getOrElse { return RepoAnswer.Failed(if (it is IllegalStateException) it.message.orEmpty() else PlainError.of(it)) }
        whyNotRepo(text)?.let { return RepoAnswer.Failed(it) }
        val all = runCatching { json.decodeFromString(MediaRepoFile.serializer(), text) }.getOrElse {
            return RepoAnswer.Failed("A source in the file is written wrongly: " + (it.message ?: "").lineSequence().first().take(160))
        }
        val leftOut = all.sources.mapNotNull { src -> whyNotSource(src)?.let { "${src.name.ifBlank { src.id.ifBlank { "A source" } }} $it" } }
        val repo = parseRepo(text) ?: return RepoAnswer.Failed("The repo needs a \"name\".")
        if (repo.sources.isEmpty()) return RepoAnswer.Failed("No source in the repo can be used. " + leftOut.take(3).joinToString(". ") + ".")
        val now = AddedMediaRepo(url, repo.name, repo.sources, System.currentTimeMillis())
        store.settings { s ->
            s.copy(repos = if (s.repos.any { it.url == url }) s.repos.map { if (it.url == url) now else it } else s.repos + now)
        }
        return RepoAnswer.Added(repo.name, repo.sources.size, leftOut)
    }

    fun removeRepo(url: String) = store.settings { s ->
        val gone = s.repos.firstOrNull { it.url == url }?.sources?.map { it.id }.orEmpty().toSet()
        s.copy(repos = s.repos.filterNot { it.url == url }, switched = s.switched.filterKeys { it !in gone })
    }

    // Downloads, for sources whose licence allows keeping a copy.

    val downloads: MediaDownloads by lazy {
        MediaDownloads(
            context.filesDir.resolve("media/downloads.json"),
            folder = { (context.getExternalFilesDir(null) ?: context.filesDir).resolve("media").also { it.mkdirs() } },
            scope = scope,
            open = { item, part -> fromSource(item, part) },
            pictures = ::coverCallFactory,
            videos = { item -> if (item.sourceId.startsWith(InstalledMediaPlugin.SOURCE_PREFIX)) pluginVideoClient else videoClient },
            onWork = onWork, onEnded = onDownloadsEnded,
            nameOf = { if (isMature(it)) "a title" else it.title }
        ).also(::bringOver)
    }

    /** Films are big, so a slow line must not count as a dead one. No cookies go along. */
    private val videoClient: OkHttpClient by lazy { http.newBuilder().readTimeout(60, TimeUnit.SECONDS).build() }

    /** A plugin picks its own addresses, so they go through the client that only reaches the open internet. */
    private val pluginVideoClient: OkHttpClient by lazy { mediaPlugins?.network?.pictureClient?.newBuilder()?.readTimeout(60, TimeUnit.SECONDS)?.build() ?: videoClient }

    /**
     * Whether a copy of this may be kept: only what has a licence that allows it, from a source that says so.
     * Everything else gets no download button at all.
     */
    fun mayKeep(item: MediaItem): Boolean {
        if (item.licence.isBlank()) return false
        val info = source(item.sourceId) ?: return false
        return when (info.type) {
            MediaSourceInfo.TYPE_ARCHIVE, MediaSourceInfo.TYPE_PEPPER, MediaSourceInfo.TYPE_COMMONS -> true
            MediaSourceInfo.TYPE_PLUGIN -> mediaPlugins?.adapter(info.id)?.saysKeep != false
            else -> false
        }
    }

    fun download(item: MediaItem, wanted: List<MediaPart>, all: List<MediaPart>) {
        covers.prefetch(item, coverCallFactory())
        downloads.add(item, wanted, all)
    }

    /** Files from before 2.5.4 were fetched by the phone's own downloader. They join the list, and nothing is fetched again. */
    private fun bringOver(to: MediaDownloads) {
        scope.launch(Dispatchers.IO) {
            to.loaded()
            val old = store.state.value.downloads
            if (old.isEmpty()) return@launch
            val done = HashSet<String>()
            for ((key, entry) in old) {
                val file = File(entry.substringAfter('|'))
                if (!finishedOld(entry, file)) {
                    if (!file.exists() && stateOfOld(entry) == null) done += key
                    continue
                }
                val itemKey = key.substringBeforeLast('|')
                val item = item(itemKey) ?: MediaItem(
                    itemKey.substringBefore('|'), itemKey.substringAfter('|'), file.nameWithoutExtension.replace('_', ' ').replace('-', ' '), MediaKind.MOVIE.key
                )
                val partId = key.substringAfterLast('|')
                to.adopt(item, MediaPart(partId, if (partId == item.id || !partId.contains('.')) "Play" else partId.substringBeforeLast('.').replace('_', ' '), 0), file)
                done += key
            }
            if (done.isNotEmpty()) store.update { s -> s.copy(downloads = s.downloads - done) }
        }
    }

    private fun stateOfOld(entry: String): Int? {
        val id = entry.substringBefore('|').toLongOrNull() ?: return null
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        return runCatching {
            dm.query(DownloadManager.Query().setFilterById(id)).use { c ->
                if (c.moveToFirst()) c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) else null
            }
        }.getOrNull()
    }

    /** When the phone's downloader forgot about it, a file with something in it is a finished one. */
    private fun finishedOld(entry: String, file: File): Boolean =
        file.length() > 0L && (stateOfOld(entry) ?: DownloadManager.STATUS_SUCCESSFUL) == DownloadManager.STATUS_SUCCESSFUL

    companion object {
        const val PICKS_LIST = "vellum:recommended"
        const val DAY_MS = 24 * 60 * 60_000L
        const val OFFICIAL_REPO = "https://raw.githubusercontent.com/DeathKnell837/VellumNovel/main/repos/media.json"
        private const val AT_ONCE = 8
        private const val MAX_REPO_BYTES = 512 * 1024
        private const val UPDATE_CHECK_GAP_MS = 30 * 60_000L
        val json = Json { ignoreUnknownKeys = true; isLenient = true }

        fun readBuiltIn(context: Context): MediaRepoFile = runCatching {
            context.assets.open("media/official.json").bufferedReader().use { parseRepo(it.readText()) }
        }.getOrNull() ?: MediaRepoFile("Official and open sources")

        /** Keeps only sources the app knows how to open, on https pages. */
        fun parseRepo(text: String): MediaRepoFile? = runCatching {
            val repo = json.decodeFromString(MediaRepoFile.serializer(), text)
            repo.copy(sources = repo.sources.filter { whyNotSource(it) == null }.take(300))
        }.getOrNull()?.takeIf { it.name.isNotBlank() }

        /** Why one source of a repo can't be used, in plain words, or null when it can. */
        fun whyNotSource(s: MediaSourceInfo): String? = when {
            s.id.isBlank() -> "has no \"id\""
            s.name.isBlank() -> "has no \"name\""
            s.type !in MediaSourceInfo.TYPES -> "has the type \"${s.type}\"; it has to be one of ${MediaSourceInfo.TYPES.joinToString(", ")}"
            s.mediaKind == null -> "has the kind \"${s.kind}\"; it has to be manga, manhwa, anime or movie"
            !s.url.startsWith("https://") -> "needs a \"url\" that starts with https://"
            s.searchUrl.isNotBlank() && !s.searchUrl.startsWith("https://") -> "needs a \"searchUrl\" that starts with https://"
            s.type == MediaSourceInfo.TYPE_YOUTUBE && !s.channelId.startsWith("UC") -> "needs the channel's \"channelId\", which starts with UC"
            s.type == MediaSourceInfo.TYPE_COMMONS && s.query.isBlank() -> "needs a \"query\" with the Commons category name"
            else -> null
        }

        /**
         * Why a file is not a repo for this app, in words that say what to fix, or null when it looks like one.
         * Extension lists of other reader apps are named as such, since those hold app code, not sources.
         */
        fun whyNotRepo(text: String): String? {
            val t = text.trimStart()
            if (t.isEmpty()) return "The link gave an empty file."
            if (t.startsWith("<")) return "The link opens a web page, not a repo file. On GitHub, open the file and copy its Raw link."
            val root = runCatching { Json.parseToJsonElement(t) }.getOrNull()
                ?: return "The file is not JSON, so it can't be read as a repo. Look for a missing comma, bracket or quote."
            if (root is JsonArray) {
                val first = root.firstOrNull() as? JsonObject
                if (first != null && ("pkg" in first || "apk" in first)) {
                    return "This is a Tachiyomi, Mihon or Aniyomi extension list. Those lists hold add-on apps for other readers, which can't run here. " +
                        "A repo for VellumNovel is one file with a \"name\" and a \"sources\" list, like the starter repo."
                }
                return "The file is a list. A repo starts with { and has a \"name\" and a \"sources\" list."
            }
            val o = root as? JsonObject ?: return "A repo starts with { and has a \"name\" and a \"sources\" list."
            if ((o["name"] as? JsonPrimitive)?.contentOrNull.isNullOrBlank()) return "The repo has no \"name\"."
            val list = o["sources"] ?: return "The repo has no \"sources\" list."
            if (list !is JsonArray) return "\"sources\" has to be a list, written in [ ]."
            if (list.isEmpty()) return "The repo's \"sources\" list is empty."
            return null
        }

        /** A github.com file link opens as its raw file. */
        fun rawGitHub(url: String): String {
            val m = Regex("^https://github\\.com/([^/]+)/([^/]+)/blob/(.+)$").find(url) ?: return url
            return "https://raw.githubusercontent.com/${m.groupValues[1]}/${m.groupValues[2]}/${m.groupValues[3]}"
        }
    }
}
