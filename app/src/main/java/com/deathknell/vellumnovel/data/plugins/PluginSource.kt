package com.deathknell.vellumnovel.data.plugins

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.OpenedSites
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.sources.DiscoverPage
import com.deathknell.vellumnovel.data.sources.DiscoverQuery
import com.deathknell.vellumnovel.data.sources.DiscoverSort
import com.deathknell.vellumnovel.data.sources.NovelSource
import com.deathknell.vellumnovel.data.sources.PostedDates
import com.deathknell.vellumnovel.data.sources.RemoteChapterRef
import com.deathknell.vellumnovel.data.sources.RemoteNovelDetails
import com.deathknell.vellumnovel.data.sources.SourceFilterOption
import com.deathknell.vellumnovel.data.sources.SourceMeta
import com.deathknell.vellumnovel.data.sources.SourceTrial
import com.deathknell.vellumnovel.data.sources.normalizeStatus
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest

/** An added plugin as a source like any other. All of its code runs in its [PluginBox]. */
class PluginSource internal constructor(
    val plugin: InstalledPlugin,
    private val box: PluginBox,
    private val storage: PluginStorage,
    private val network: PluginNetwork,
    /** For a test before adding: one page of a long chapter list says enough, and spares the site. */
    private val shortLook: Boolean = false
) : NovelSource {
    private val site: String = plugin.site

    override val meta: SourceMeta = SourceMeta(
        id = plugin.sourceId,
        displayName = plugin.name,
        shortName = plugin.name,
        badge = "Plugin v${plugin.version}",
        description = "Added plugin for ${site.toHttpUrlOrNull()?.host ?: site}",
        healthCheckUrl = site,
        webUrl = site,
        iconUrl = PluginPictures.marked(plugin.iconUrl.takeIf(network::mayOpen).orEmpty(), plugin.id),
        orderBys = sortFilter()?.let { f ->
            // The first one is what a list starts with.
            f.choices.sortedBy { it.value != (f.value as? JsonPrimitive)?.contentOrNull }.map { SourceFilterOption(it.label, "${f.key}=${it.value}") }
        }.orEmpty() + SourceFilterOption("Latest", LATEST),
        genreTags = tagFilter()?.let { f -> f.choices.filter { it.value.isNotBlank() }.map { SourceFilterOption(it.label.trim(), "${f.key}=${it.value}") } }.orEmpty()
    )

    /** Everything the site can be asked for, for a full filter sheet. */
    val filters: List<PluginOption> get() = plugin.filters

    /** Headers for this plugin's covers, see [PluginPictures]. */
    val pictureHeaders: Map<String, String> get() = plugin.pictureHeaders

    fun matchesHost(url: String): Boolean {
        val there = url.trim().toHttpUrlOrNull() ?: return false
        return site.toHttpUrlOrNull()?.let { OpenedSites.siteOf(it) == OpenedSites.siteOf(there) } == true
    }

    /** Down to a real chapter, as for every other source. */
    suspend fun tryOut(): SourceTrial = SourceTrial.run(this)

    override suspend fun browse(page: Int): List<NovelEntity> = browseWith(page)

    override suspend fun latest(): List<NovelEntity> = browseWith(1, latest = true)

    /** [values] holds only what differs from the filters' own start values, by the filter's key. */
    suspend fun browseWith(page: Int, latest: Boolean = false, values: Map<String, JsonElement> = emptyMap()): List<NovelEntity> =
        novels(box.call("popular", buildJsonObject { put("page", page); put("latest", latest); put("filters", JsonObject(values)) }, mustFind = true))

    override suspend fun browseFiltered(page: Int, orderBy: String?, tag: String?): List<NovelEntity> {
        val values = HashMap<String, JsonElement>()
        if (orderBy != null && orderBy != LATEST) choose(orderBy)?.let { values += it }
        if (tag != null) choose(tag)?.let { values += it }
        return browseWith(page, orderBy == LATEST, values)
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val words = query.trim()
        if (words.startsWith("http", ignoreCase = true) && matchesHost(words)) {
            return listOf(loadDetails(stub(pathOf(words), words, "")).novel)
        }
        return novels(box.call("search", buildJsonObject { put("words", words); put("page", page) }, mustFind = true))
    }

    override suspend fun discover(query: DiscoverQuery): DiscoverPage {
        // Plugins show novels that have all chosen tags, and here any tag may match. So only a single one can be handed on.
        val tag = query.anyTags.singleOrNull()?.let { wanted -> meta.genreTags.firstOrNull { it.label.equals(wanted, ignoreCase = true) } }
        val found = browseFiltered(query.page, if (query.sort == DiscoverSort.NEWEST) LATEST else null, tag?.value)
        return DiscoverPage(found, if (tag != null) setOf("tags") else emptySet(), hasMore = found.isNotEmpty())
    }

    /** What the site suggests while the reader types into a filter with [PluginOption.suggests]. */
    suspend fun suggest(filterKey: String, words: String): List<PluginChoice> =
        (box.call("suggest", buildJsonObject { put("key", filterKey); put("words", words) }) as? JsonArray).orEmpty().mapNotNull {
            val o = it as? JsonObject ?: return@mapNotNull null
            PluginChoice(o.text("label"), o.text("value")).takeIf { c -> c.label.isNotBlank() }
        }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val path = pathOf(novel.sourceUrl)
        val got = box.call("novel", buildJsonObject { put("path", path) }, mustFind = true) as? JsonObject
            ?: throw PlainException("${plugin.name} sent a page the plugin can't read. Open the site to look at this novel there.", PlainError.Kind.SITE_CHANGED)
        val chapters = ArrayList(chapters(got["chapters"]))
        val pages = (got["totalPages"] as? JsonPrimitive)?.intOrNull ?: 0
        if ((got["pages"] as? JsonPrimitive)?.booleanOrNull == true && pages > (if (chapters.isEmpty()) 0 else 1)) {
            if (pages > MAX_PAGES && !shortLook) throw PlainException("This novel has more pages of chapters than the app can load.")
            // A page that fails ends it all: with a gap in the list, saved chapters would move to wrong places.
            for (page in (if (chapters.isEmpty()) 1 else 2)..(if (shortLook) 1 else pages)) {
                chapters += chapters(box.call("page", buildJsonObject { put("path", path); put("page", page.toString()) }, mustFind = true))
            }
        }
        val list = inOrder(chapters.distinctBy { it.path }).mapIndexed { i, c -> RemoteChapterRef(i, c.name.ifBlank { "Chapter ${i + 1}" }, c.url, postedAt = c.posted) }
        val summary = got.text("summary").let { if ('<' in it) Jsoup.parse(it).wholeText().trim() else it.trim() }
        val tags = got.text("genres").split(',').map { it.trim() }.filter { it.isNotEmpty() && it.length <= 60 }.distinct().take(40)
        val updated = novel.copy(
            title = got.text("name").trim().ifEmpty { novel.title },
            author = got.text("author").trim().ifEmpty { novel.author }.ifEmpty { "Unknown Author" },
            synopsis = summary.ifEmpty { novel.synopsis },
            coverUrl = picture(got.text("cover")) ?: novel.coverUrl,
            tagsCsv = tags.joinToString(",").ifEmpty { novel.tagsCsv },
            status = normalizeStatus(got.text("status")).ifBlank { "Ongoing" },
            totalChapters = maxOf(list.size, novel.totalChapters),
            sourceUrl = novel.sourceUrl.ifBlank { address(path, null) }
        )
        return RemoteNovelDetails(updated, list)
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        if (chapter.sourceUrl.isBlank()) throw PlainException("This chapter has no address. Load the novel's chapters again.")
        val html = (box.call("chapter", buildJsonObject { put("path", pathOf(chapter.sourceUrl)) }, mustFind = true) as? JsonPrimitive)?.contentOrNull.orEmpty()
        val body = Jsoup.parse(html, chapter.sourceUrl).body()
        body.select("script, style, noscript, iframe, frame, object, embed, form, link, meta, base").remove()
        body.select("img, source, video, audio").forEach { el ->
            val from = el.absUrl("src")
            if (from.isNotEmpty() && !network.mayOpen(from)) el.remove()
        }
        if (body.text().isBlank() && body.selectFirst("img") == null) {
            throw PlainException("This chapter has no text the app can show. It may be locked. Open it on ${plugin.name} to see.", PlainError.Kind.SITE_CHANGED)
        }
        return body.html()
    }

    // ---- settings ----

    /** The plugin's own settings with their values now. */
    fun settings(): List<PluginOption> = plugin.settings.map { it.copy(value = stored(it.key) ?: it.value) }

    /** The plugin starts anew afterwards, because many read their settings only once. */
    suspend fun setSetting(key: String, value: JsonElement) {
        if (plugin.settings.none { it.key == key }) return
        storage.put(key, buildJsonObject { put("created", java.time.Instant.now().toString()); put("value", value) }.toString())
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { storage.save() }
        box.restart()
    }

    private fun stored(key: String): JsonElement? = storage.get(key)?.let { text ->
        runCatching { (kotlinx.serialization.json.Json.parseToJsonElement(text) as JsonObject)["value"] }.getOrNull()
    }

    internal suspend fun close() = box.close()
    internal val closed: Boolean get() = box.gone

    /** The same running plugin with newer facts about it, such as switched on or off. */
    internal fun with(facts: InstalledPlugin) = PluginSource(facts, box, storage, network)
    internal fun sharesBoxWith(other: PluginSource) = box === other.box

    // ---- from the plugin's words to the app's ----

    private class Chapter(val name: String, val path: String, val url: String, val number: Double?, val posted: Long)

    private fun chapters(list: JsonElement?): List<Chapter> = (list as? JsonArray).orEmpty().mapNotNull {
        val o = it as? JsonObject ?: return@mapNotNull null
        val path = o.text("path").ifBlank { return@mapNotNull null }
        Chapter(o.text("name").trim(), path, address(path, o.text("url")), (o["number"] as? JsonPrimitive)?.doubleOrNull, PostedDates.read(o.text("date")))
    }

    /** Plugins give the first chapter first. The few that don't show it by their own numbers. */
    private fun inOrder(list: List<Chapter>): List<Chapter> {
        val numbers = list.map { it.number ?: return list }
        val backwards = numbers.size > 1 && numbers.zipWithNext().all { (a, b) -> a >= b } && numbers.first() > numbers.last()
        return if (backwards) list.reversed() else list
    }

    private fun novels(list: JsonElement): List<NovelEntity> = (list as? JsonArray).orEmpty().mapNotNull {
        val o = it as? JsonObject ?: return@mapNotNull null
        val path = o.text("path").ifBlank { return@mapNotNull null }
        val name = o.text("name").trim().ifEmpty { return@mapNotNull null }
        stub(path, address(path, o.text("url")), name).copy(coverUrl = picture(o.text("cover")))
    }.distinctBy { it.id }

    private fun stub(path: String, url: String, title: String): NovelEntity {
        val key = MessageDigest.getInstance("SHA-256").digest(path.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
        return NovelEntity(id = "${meta.id}_$key", sourceId = meta.id, externalId = key, title = title, status = "Ongoing", sourceUrl = url)
    }

    private fun picture(raw: String): String? {
        val url = if (raw.startsWith("http", ignoreCase = true)) raw else if (raw.isBlank()) return null else site.toHttpUrlOrNull()?.resolve(raw)?.toString()
        return url?.takeIf(network::mayOpen)?.let { PluginPictures.marked(it, plugin.id) }
    }

    /**
     * A plugin knows its pages by a path that only it understands, and the app keeps a web address a reader
     * can open. Where the path can't be told from the address, it is written behind a "#", which no site sees.
     */
    private fun address(path: String, shown: String?): String {
        val url = shown?.takeIf { it.toHttpUrlOrNull()?.let { u -> u.scheme == "http" || u.scheme == "https" } == true && network.mayOpen(it) }
            ?: if (path.startsWith("http://") || path.startsWith("https://")) path else site + path
        return if (pathOf(url) == path) url else url.substringBefore('#') + MARK + URLEncoder.encode(path, "UTF-8")
    }

    private fun pathOf(url: String): String = when {
        MARK in url -> URLDecoder.decode(url.substringAfter(MARK), "UTF-8")
        url.startsWith(site) -> url.removePrefix(site)
        else -> {
            // Pasted by hand, or saved before the site moved to another address.
            val there = url.toHttpUrlOrNull()
            val path = there?.let { it.encodedPath + it.encodedQuery?.let { q -> "?$q" }.orEmpty() }
            when {
                path == null || !matchesHost(url) -> url
                site.endsWith("/") -> path.removePrefix("/")
                else -> path
            }
        }
    }

    // ---- filters ----

    private fun sortFilter(): PluginOption? = plugin.filters.filter { it.kind == PluginOption.Kind.PICK && it.choices.isNotEmpty() }
        .let { all -> all.firstOrNull { SORT.containsMatchIn(it.key) } ?: all.firstOrNull { SORT.containsMatchIn(it.label) } }

    private fun tagFilter(): PluginOption? {
        val sort = sortFilter()
        val groups = plugin.filters.filter { it !== sort && it.choices.isNotEmpty() && it.kind != PluginOption.Kind.TEXT }
        return listOf("genre", "categor", "tag").firstNotNullOfOrNull { word ->
            groups.firstOrNull { (word in it.key.lowercase() || word in it.label.lowercase()) && it.choices.size > 2 }
        }
    }

    private fun choose(option: String): Pair<String, JsonElement>? {
        val filter = plugin.filters.firstOrNull { option.startsWith("${it.key}=") } ?: return null
        val value = JsonPrimitive(option.removePrefix("${filter.key}="))
        return filter.key to when (filter.kind) {
            PluginOption.Kind.CHECKS, PluginOption.Kind.WORDS -> buildJsonArray { add(value) }
            PluginOption.Kind.PLUS_MINUS -> buildJsonObject {
                (filter.value as? JsonObject)?.forEach { (k, v) -> put(k, v) }
                put("include", buildJsonArray { add(value) })
            }
            else -> value
        }
    }

    private companion object {
        const val LATEST = "@latest"
        const val MARK = "#vellum-path="
        const val MAX_PAGES = 1_000
        val SORT = Regex("sort|order", RegexOption.IGNORE_CASE)
    }
}

internal fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
