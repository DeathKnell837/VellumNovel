package com.deathknell.vellumnovel.data.extensions

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.sources.NovelSource
import com.deathknell.vellumnovel.data.sources.RemoteChapterRef
import com.deathknell.vellumnovel.data.sources.RemoteNovelDetails
import com.deathknell.vellumnovel.data.sources.SourceFilterOption
import com.deathknell.vellumnovel.data.sources.SourceMeta
import com.deathknell.vellumnovel.data.sources.WebArticleExtractor
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest

class DynamicJsonSource(
    val spec: VellumExtensionSpec,
    private val httpClient: ResilientHttpClient
) : NovelSource {

    override val meta: SourceMeta = SourceMeta(
        id = spec.normalizedId(),
        displayName = spec.name,
        shortName = spec.resolvedShortName(),
        badge = "Extension v${spec.version}",
        description = spec.description.ifBlank { "Custom source for ${spec.normalizedBaseUrl()}" },
        supportsAudio = false,
        supportsSearch = spec.searchUrl.isNotBlank() || spec.browseUrl.isNotBlank(),
        healthCheckUrl = spec.normalizedBaseUrl(),
        accentColorHex = spec.accentColorLong(),
        iconLabel = spec.resolvedIconLabel(),
        orderBys = spec.sorts.map { SourceFilterOption(it.label, it.value) },
        genreTags = spec.tags.map { SourceFilterOption(it.label, it.value) },
        supportsReviews = false,
        webUrl = spec.normalizedBaseUrl()
    )

    private val baseUrl = spec.normalizedBaseUrl()

    override suspend fun browse(page: Int): List<NovelEntity> =
        browseFiltered(page, spec.sorts.firstOrNull()?.value, null)

    override suspend fun browseFiltered(page: Int, orderBy: String?, tag: String?): List<NovelEntity> {
        val template = spec.browseUrl.ifBlank { baseUrl }
        val url = expandTemplate(
            template = template,
            page = page,
            query = "",
            sort = orderBy ?: spec.sorts.firstOrNull()?.value.orEmpty(),
            tag = tag.orEmpty()
        )
        val html = httpClient.getString(
            url = url,
            sourceId = meta.id,
            sourceDisplayName = meta.displayName,
            headers = spec.headers
        )
        return parseList(html, url)
    }

    override suspend fun search(query: String, page: Int): List<NovelEntity> {
        val trimmed = query.trim()
        if (trimmed.startsWith("http", ignoreCase = true) && matchesHost(trimmed)) {
            val stub = NovelEntity(
                id = "${meta.id}_${stableHash(trimmed)}",
                sourceId = meta.id,
                externalId = stableHash(trimmed),
                title = "Loading...",
                sourceUrl = trimmed
            )
            return listOf(loadDetails(stub).novel)
        }

        val template = spec.searchUrl.ifBlank { spec.browseUrl.ifBlank { baseUrl } }
        val url = expandTemplate(template, page = page, query = trimmed)
        val html = if (spec.searchMethod.equals("POST", ignoreCase = true)) {
            val form = spec.searchFormBody.mapValues { (_, v) ->
                expandTemplate(v, page = page, query = trimmed, asUrl = false)
            }
            httpClient.postForm(
                url = url,
                formFields = form,
                sourceId = meta.id,
                sourceDisplayName = meta.displayName,
                headers = spec.headers
            )
        } else {
            httpClient.getString(
                url = url,
                sourceId = meta.id,
                sourceDisplayName = meta.displayName,
                headers = spec.headers
            )
        }
        return parseList(html, url)
    }

    override suspend fun loadDetails(novel: NovelEntity): RemoteNovelDetails {
        val targetUrl = novel.sourceUrl.ifBlank { baseUrl }
        val html = httpClient.getString(
            url = targetUrl,
            sourceId = meta.id,
            sourceDisplayName = meta.displayName,
            headers = spec.headers
        )
        val doc = Jsoup.parse(html, targetUrl)

        val title = selectText(doc, spec.detailTitleSelector).ifBlank { novel.title }
        val author = selectText(doc, spec.detailAuthorSelector).ifBlank { novel.author }
        val cover = selectImageUrl(doc, spec.detailCoverSelector) ?: novel.coverUrl
        val synopsis = selectText(doc, spec.detailSynopsisSelector).ifBlank { novel.synopsis }
        val tagsCsv = selectTagList(doc, spec.detailTagsSelector).ifEmpty { novel.tags }.joinToString(",")
        val status = selectText(doc, spec.detailStatusSelector).ifBlank { novel.status }
        val rating = parseRating(selectText(doc, spec.detailRatingSelector)).takeIf { it > 0f } ?: novel.rating

        val chapterDoc = if (spec.chapterListUrl.isNotBlank()) {
            val slug = extractSlug(targetUrl)
            val chUrl = expandTemplate(
                template = spec.chapterListUrl,
                novelUrl = targetUrl,
                novelId = novel.externalId,
                slug = slug
            )
            val chHtml = if (spec.chapterListMethod.equals("POST", ignoreCase = true)) {
                httpClient.postForm(
                    url = chUrl,
                    formFields = emptyMap(),
                    sourceId = meta.id,
                    sourceDisplayName = meta.displayName,
                    headers = spec.headers
                )
            } else {
                httpClient.getString(
                    url = chUrl,
                    sourceId = meta.id,
                    sourceDisplayName = meta.displayName,
                    headers = spec.headers
                )
            }
            Jsoup.parse(chHtml, chUrl)
        } else {
            doc
        }

        val rawChapters = parseChapters(chapterDoc)
        val ordered = if (spec.reverseChapters) rawChapters.reversed() else rawChapters
        val indexed = ordered.mapIndexed { idx, (chTitle, chUrl) ->
            RemoteChapterRef(index = idx, title = chTitle, sourceUrl = chUrl)
        }

        val updatedNovel = novel.copy(
            title = title,
            author = author.ifBlank { "Unknown Author" },
            synopsis = synopsis,
            coverUrl = cover,
            tagsCsv = tagsCsv,
            status = status.ifBlank { "Ongoing" },
            rating = rating,
            totalChapters = maxOf(indexed.size, novel.totalChapters),
            sourceUrl = targetUrl
        )
        return RemoteNovelDetails(novel = updatedNovel, chapters = indexed)
    }

    override suspend fun fetchChapterRaw(novel: NovelEntity, chapter: ChapterEntity): String {
        val url = chapter.sourceUrl.ifBlank { error("Chapter URL is missing.") }
        val html = httpClient.getString(
            url = url,
            sourceId = meta.id,
            sourceDisplayName = meta.displayName,
            headers = spec.headers
        )
        val doc = Jsoup.parse(html, url)
        doc.select("script, style, noscript, iframe, form").remove()
        spec.removeSelectors.forEach { sel ->
            if (sel.isNotBlank()) runCatching { doc.select(sel).remove() }
        }
        if (spec.contentSelector.isNotBlank()) {
            val contentEl = runCatching { doc.selectFirst(spec.contentSelector) }.getOrNull()
            val contentHtml = contentEl?.html()?.trim().orEmpty()
            if (contentHtml.length >= 40) return contentHtml
        }
        return WebArticleExtractor.extract(html, url)
    }

    fun matchesHost(url: String): Boolean {
        val targetHost = runCatching { URI(url).host.orEmpty() }.getOrDefault("").lowercase().removePrefix("www.")
        val baseHost = runCatching { URI(baseUrl).host.orEmpty() }.getOrDefault("").lowercase().removePrefix("www.")
        return targetHost.isNotBlank() && baseHost.isNotBlank() &&
            (targetHost == baseHost || targetHost.endsWith(".$baseHost"))
    }

    private fun parseList(html: String, pageUrl: String): List<NovelEntity> {
        val doc = Jsoup.parse(html, pageUrl)
        if (spec.listItemSelector.isBlank()) return emptyList()
        val cards = runCatching { doc.select(spec.listItemSelector) }.getOrElse { emptyList() }
        val seen = mutableSetOf<String>()
        return cards.mapNotNull { card ->
            val linkEl = firstMatch(card, spec.listUrlSelector) ?: card.selectFirst("a[href]") ?: return@mapNotNull null
            val href = linkEl.absUrl("href").ifBlank { linkEl.attr("href") }.trim()
            if (href.isBlank() || href.startsWith("javascript:", ignoreCase = true) || href.startsWith("#")) {
                return@mapNotNull null
            }
            if (!seen.add(href)) return@mapNotNull null

            val title = firstText(card, spec.listTitleSelector)
                .ifBlank { linkEl.attr("title").trim() }
                .ifBlank { linkEl.text().trim() }
            if (title.isBlank()) return@mapNotNull null

            val extId = stableHash(href)
            val cover = selectImageUrl(card, spec.listCoverSelector)
            val author = firstText(card, spec.listAuthorSelector).ifBlank { "Unknown Author" }
            val synopsis = firstText(card, spec.listSynopsisSelector)
            val tags = selectTagList(card, spec.listTagsSelector)
            val rating = parseRating(firstText(card, spec.listRatingSelector))
            val chapterCount = parseChapterCount(firstText(card, spec.listChaptersSelector))
            val status = firstText(card, spec.listStatusSelector).ifBlank { "Ongoing" }

            NovelEntity(
                id = "${meta.id}_$extId",
                sourceId = meta.id,
                externalId = extId,
                title = title,
                author = author,
                synopsis = synopsis,
                coverUrl = cover,
                tagsCsv = tags.joinToString(","),
                status = status,
                totalChapters = chapterCount,
                sourceUrl = href,
                rating = rating
            )
        }
    }

    private fun parseChapters(doc: org.jsoup.nodes.Document): List<Pair<String, String>> {
        if (spec.chapterItemSelector.isBlank()) return emptyList()
        val elements = runCatching { doc.select(spec.chapterItemSelector) }.getOrElse { emptyList() }
        val seenUrls = mutableSetOf<String>()
        return elements.mapNotNull { el ->
            if (spec.skipChapterSelector.isNotBlank()) {
                val isSkipped = runCatching {
                    el.`is`(spec.skipChapterSelector) || el.selectFirst(spec.skipChapterSelector) != null
                }.getOrDefault(false)
                if (isSkipped) return@mapNotNull null
            }
            val linkEl = if (el.tagName().equals("a", ignoreCase = true)) {
                el
            } else {
                el.selectFirst("a[${spec.chapterUrlAttr}], a[href]") ?: return@mapNotNull null
            }
            val rawHref = if (spec.chapterUrlAttr.equals("href", ignoreCase = true)) {
                linkEl.absUrl("href").ifBlank { linkEl.attr("href") }
            } else {
                val attrVal = linkEl.attr(spec.chapterUrlAttr)
                if (attrVal.startsWith("http")) attrVal else doc.baseUri().trimEnd('/') + "/" + attrVal.trimStart('/')
            }.trim()
            if (rawHref.isBlank() || rawHref.startsWith("javascript:", ignoreCase = true) || rawHref == "#") {
                return@mapNotNull null
            }
            if (!seenUrls.add(rawHref)) return@mapNotNull null

            val title = if (spec.chapterTitleSelector.isNotBlank()) {
                firstText(el, spec.chapterTitleSelector).ifBlank { linkEl.text().trim() }
            } else {
                linkEl.text().trim().ifBlank { el.text().trim() }
            }.ifBlank { "Chapter" }

            title to rawHref
        }
    }

    private fun expandTemplate(
        template: String,
        page: Int = 1,
        query: String = "",
        sort: String = "",
        tag: String = "",
        novelUrl: String = "",
        novelId: String = "",
        slug: String = "",
        asUrl: Boolean = true
    ): String {
        val encodedQuery = runCatching { URLEncoder.encode(query, "UTF-8") }.getOrDefault(query)
        val encodedTag = runCatching { URLEncoder.encode(tag, "UTF-8") }.getOrDefault(tag)
        val resolved = template
            .replace("{baseUrl}", baseUrl)
            .replace("{page}", page.toString())
            .replace("{query}", encodedQuery)
            .replace("{rawQuery}", query)
            .replace("{sort}", sort)
            .replace("{tag}", encodedTag)
            .replace("{novelUrl}", novelUrl)
            .replace("{novelId}", novelId)
            .replace("{slug}", slug)
        if (!asUrl) return resolved
        return when {
            resolved.startsWith("http://", ignoreCase = true) || resolved.startsWith("https://", ignoreCase = true) -> resolved
            resolved.startsWith("/") -> "$baseUrl$resolved"
            else -> "$baseUrl/$resolved"
        }
    }

    private fun firstMatch(root: Element, selector: String): Element? {
        if (selector.isBlank()) return null
        return runCatching { root.selectFirst(selector) }.getOrNull()
    }

    private fun firstText(root: Element, selector: String): String {
        return firstMatch(root, selector)?.text()?.trim().orEmpty()
    }

    private fun selectText(doc: org.jsoup.nodes.Document, selector: String): String {
        return firstMatch(doc, selector)?.text()?.trim().orEmpty()
    }

    private fun selectTagList(root: Element, selector: String): List<String> {
        if (selector.isBlank()) return emptyList()
        return runCatching { root.select(selector) }
            .getOrElse { emptyList() }
            .map { it.text().trim() }
            .filter { it.isNotEmpty() && it.length <= 36 }
            .distinct()
            .take(16)
    }

    private fun selectImageUrl(root: Element, selector: String): String? {
        if (selector.isBlank()) return null
        val img = firstMatch(root, selector) ?: return null
        val candidates = listOf(
            img.absUrl("data-src").ifBlank { img.attr("data-src") },
            img.absUrl("data-lazy-src").ifBlank { img.attr("data-lazy-src") },
            img.absUrl("data-original").ifBlank { img.attr("data-original") },
            img.absUrl("data-cfsrc").ifBlank { img.attr("data-cfsrc") },
            img.attr("srcset").split(',').firstOrNull()?.trim()?.substringBefore(' ').orEmpty(),
            img.absUrl("src").ifBlank { img.attr("src") }
        )
        return candidates.firstOrNull { raw ->
            raw.isNotBlank() && !raw.startsWith("data:", ignoreCase = true)
        }?.let { raw ->
            when {
                raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true) -> raw
                raw.startsWith("//") -> "https:$raw"
                raw.startsWith("/") -> "$baseUrl$raw"
                else -> "$baseUrl/$raw"
            }
        }
    }

    private fun parseRating(text: String): Float {
        if (text.isBlank()) return 0f
        val num = Regex("(\\d+(?:\\.\\d+)?)").find(text)?.groupValues?.getOrNull(1)?.toFloatOrNull() ?: return 0f
        return when {
            num <= 0f -> 0f
            num > 5f && num <= 10f -> num / 2f
            num > 10f -> (num / 20f).coerceIn(0f, 5f)
            else -> num
        }
    }

    private fun parseChapterCount(text: String): Int {
        if (text.isBlank()) return 0
        return Regex("(\\d+)").find(text.replace(",", ""))?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun extractSlug(url: String): String =
        runCatching { URI(url).path.trim('/').substringAfterLast('/') }.getOrDefault("")

    private fun stableHash(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }
}
