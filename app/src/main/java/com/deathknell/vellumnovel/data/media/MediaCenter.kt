package com.deathknell.vellumnovel.data.media

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** A source with its switch, as the Media tab and the sources page show it. */
data class MediaSourceRow(val info: MediaSourceInfo, val on: Boolean, val fromRepo: String?)

/** What a search across all kinds found on one source. */
data class MediaSearchHit(val source: MediaSourceInfo, val items: List<MediaItem>, val failed: Boolean = false)

/** Everything the Media tab needs: sources and their switches, repos, browsing, saved items and progress. */
class MediaCenter(
    private val context: Context,
    private val scope: CoroutineScope,
    val store: MediaStore = MediaStore(context.filesDir.resolve("media/state.json"), scope),
    private val builtIn: MediaRepoFile = readBuiltIn(context)
) {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** Filled by browsing, read by the item page, so an item needs no second trip to the site. */
    private val items = ConcurrentHashMap<String, MediaItem>()
    private val pages = ConcurrentHashMap<String, List<MediaItem>>()
    private val partCache = ConcurrentHashMap<String, List<MediaPart>>()

    val sources: StateFlow<List<MediaSourceRow>> = store.state
        .map { rows(it.settings) }
        .stateIn(scope, SharingStarted.Eagerly, rows(store.state.value.settings))

    val builtInName: String get() = builtIn.name

    private fun rows(settings: MediaSettings): List<MediaSourceRow> {
        val seen = HashSet<String>()
        val out = ArrayList<MediaSourceRow>()
        builtIn.sources.forEach { s -> if (seen.add(s.id)) out += MediaSourceRow(s, allowed(s, settings) && (settings.switched[s.id] ?: s.onByDefault), null) }
        settings.repos.forEach { repo ->
            repo.sources.forEach { s ->
                val id = if (s.id in seen) "${Uri.parse(repo.url).host}:${s.id}" else s.id
                if (seen.add(id)) {
                    val info = s.copy(id = id)
                    out += MediaSourceRow(info, allowed(info, settings) && (settings.switched[id] ?: info.onByDefault), repo.name)
                }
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
        return sources.value.firstOrNull { it.info.id == item.sourceId }?.info?.mature != true
    }

    fun setShowMature(on: Boolean) = store.settings { it.copy(showMature = on) }

    fun source(id: String): MediaSourceInfo? = sources.value.firstOrNull { it.info.id == id }?.info
    fun onSources(kind: MediaKind): List<MediaSourceInfo> = sources.value.filter { it.on && it.info.mediaKind == kind }.map { it.info }

    fun setOn(id: String, on: Boolean) {
        val base = sources.value.firstOrNull { it.info.id == id }?.info ?: return
        store.settings { s -> s.copy(switched = if (on == base.onByDefault) s.switched - id else s.switched + (id to on)) }
    }

    fun adapter(info: MediaSourceInfo): MediaAdapter? = when (info.type) {
        MediaSourceInfo.TYPE_ARCHIVE -> ArchiveAdapter(info, http, json)
        MediaSourceInfo.TYPE_PEPPER -> PepperCarrotAdapter(info, http, json)
        MediaSourceInfo.TYPE_COMMONS -> CommonsAdapter(info, http, json)
        MediaSourceInfo.TYPE_YOUTUBE -> YouTubeAdapter(info, http, json) { store.state.value.settings.youtubeKey }
        else -> null
    }

    fun cached(sourceId: String): List<MediaItem>? = pages[sourceId]
    fun item(key: String): MediaItem? = items[key]
        ?: store.state.value.saved.firstOrNull { it.key == key }
        ?: store.state.value.progress.firstOrNull { it.item.key == key }?.item

    fun remember(list: List<MediaItem>) = list.forEach { items[it.key] = it }

    /** The first page of a source, or more of it with [page]. Kept for the session. */
    suspend fun browse(info: MediaSourceInfo, page: Int = 1): List<MediaItem> {
        val adapter = adapter(info) ?: return emptyList()
        val found = withContext(Dispatchers.IO) { adapter.list(page) }
        remember(found)
        pages[info.id] = if (page == 1) found else (pages[info.id].orEmpty() + found).distinctBy { it.key }
        return pages[info.id].orEmpty()
    }

    /** Only for the picture tests: what a source shows without asking it. */
    fun showForTest(sourceId: String, list: List<MediaItem>, parts: Map<String, List<MediaPart>> = emptyMap()) {
        remember(list); pages[sourceId] = list; partCache.putAll(parts)
    }

    suspend fun parts(item: MediaItem): List<MediaPart> {
        partCache[item.key]?.let { return it }
        val info = source(item.sourceId) ?: return emptyList()
        val adapter = adapter(info) ?: return emptyList()
        return withContext(Dispatchers.IO) { adapter.parts(item) }.also { partCache[item.key] = it }
    }

    suspend fun open(item: MediaItem, part: MediaPart): Playable {
        localFile(item, part)?.let { return Playable.Video(Uri.fromFile(it).toString()) }
        val info = source(item.sourceId) ?: error("This source is gone")
        val adapter = adapter(info) ?: return Playable.Web(item.pageUrl.ifBlank { info.url })
        return withContext(Dispatchers.IO) { adapter.open(item, part) }
    }

    /** Searches every source that is on, all kinds at once. Site sources answer with their own search page. */
    suspend fun searchAll(words: String): List<MediaSearchHit> = coroutineScope {
        val on = sources.value.filter { it.on }.map { it.info }
        on.filter { !it.opensSiteOnly }.map { info ->
            async(Dispatchers.IO) {
                val found = withTimeoutOrNull(20_000) { runCatching { adapter(info)?.search(words, 1).orEmpty() }.getOrNull() }
                if (found == null) MediaSearchHit(info, emptyList(), failed = true) else MediaSearchHit(info, found.also(::remember))
            }
        }.awaitAll()
    }

    fun siteSearch(info: MediaSourceInfo, words: String): String? =
        info.searchUrl.takeIf { it.contains("{q}") }?.replace("{q}", Uri.encode(words.trim()))

    // Repos added by link.

    sealed interface RepoAnswer {
        /** [leftOut] names each source that was skipped, with why. */
        data class Added(val name: String, val count: Int, val leftOut: List<String> = emptyList()) : RepoAnswer
        data class Failed(val reason: String) : RepoAnswer
    }

    suspend fun addRepo(link: String): RepoAnswer = withContext(Dispatchers.IO) {
        val url = link.trim().let { if (it.startsWith("http://")) "https://" + it.removePrefix("http://") else it }
        if (!url.startsWith("https://")) return@withContext RepoAnswer.Failed("The link has to start with https://")
        if (url == OFFICIAL_REPO || store.state.value.settings.repos.any { it.url == url }) return@withContext RepoAnswer.Failed("This repo is already added")
        val text = runCatching {
            http.newCall(Request.Builder().url(rawGitHub(url)).build()).execute().use { r ->
                if (!r.isSuccessful) error("The site answered ${r.code}")
                val body = r.body ?: error("Empty answer")
                if ((body.contentLength()) > MAX_REPO_BYTES) error("The file is too big for a repo")
                body.string().take(MAX_REPO_BYTES)
            }
        }.getOrElse { return@withContext RepoAnswer.Failed(it.message ?: "Could not open the link") }
        whyNotRepo(text)?.let { return@withContext RepoAnswer.Failed(it) }
        val all = runCatching { json.decodeFromString(MediaRepoFile.serializer(), text) }.getOrElse {
            return@withContext RepoAnswer.Failed("A source in the file is written wrongly: " + (it.message ?: "").lineSequence().first().take(160))
        }
        val leftOut = all.sources.mapNotNull { src -> whyNotSource(src)?.let { "${src.name.ifBlank { src.id.ifBlank { "A source" } }} $it" } }
        val repo = parseRepo(text) ?: return@withContext RepoAnswer.Failed("The repo needs a \"name\".")
        if (repo.sources.isEmpty()) return@withContext RepoAnswer.Failed("No source in the repo can be used. " + leftOut.take(3).joinToString(". ") + ".")
        store.settings { s -> s.copy(repos = s.repos + AddedMediaRepo(url, repo.name, repo.sources, System.currentTimeMillis())) }
        RepoAnswer.Added(repo.name, repo.sources.size, leftOut)
    }

    fun removeRepo(url: String) = store.settings { s ->
        val gone = s.repos.firstOrNull { it.url == url }?.sources?.map { it.id }.orEmpty().toSet()
        s.copy(repos = s.repos.filterNot { it.url == url }, switched = s.switched.filterKeys { it !in gone })
    }

    // Downloads, for sources whose licence allows keeping a copy.

    fun download(item: MediaItem, part: MediaPart, video: Playable.Video): Boolean {
        if (!video.downloadable || !video.url.startsWith("https://")) return false
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val name = (video.fileName.ifBlank { "${item.id}-${part.index}.mp4" }).replace(Regex("[^A-Za-z0-9._-]"), "_")
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: return false
        val file = File(dir, name)
        val id = runCatching {
            dm.enqueue(
                DownloadManager.Request(Uri.parse(video.url))
                    .addRequestHeader("User-Agent", MEDIA_USER_AGENT)
                    .setTitle(item.title)
                    .setDescription(part.title)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationUri(Uri.fromFile(file))
            )
        }.getOrElse { return false }
        store.update { s -> s.copy(downloads = s.downloads + ("${item.key}|${part.id}" to "$id|${file.path}")) }
        return true
    }

    fun localFile(item: MediaItem, part: MediaPart): File? {
        val entry = store.state.value.downloads["${item.key}|${part.id}"] ?: return null
        val id = entry.substringBefore('|').toLongOrNull() ?: return null
        val file = File(entry.substringAfter('|'))
        if (!file.exists()) return null
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val done = runCatching {
            dm.query(DownloadManager.Query().setFilterById(id)).use { c ->
                c.moveToFirst() && c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL
            }
        }.getOrDefault(file.length() > 0)
        return file.takeIf { done }
    }

    fun deleteDownload(item: MediaItem, part: MediaPart) {
        val key = "${item.key}|${part.id}"
        store.state.value.downloads[key]?.let { entry ->
            entry.substringBefore('|').toLongOrNull()?.let { id -> (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).remove(id) }
            File(entry.substringAfter('|')).delete()
        }
        store.update { s -> s.copy(downloads = s.downloads - key) }
    }

    companion object {
        const val OFFICIAL_REPO = "https://raw.githubusercontent.com/DeathKnell837/VellumNovel/main/repos/media.json"
        private const val MAX_REPO_BYTES = 512 * 1024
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
