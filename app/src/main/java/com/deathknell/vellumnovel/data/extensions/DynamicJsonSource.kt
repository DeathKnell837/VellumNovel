package com.deathknell.vellumnovel.data.extensions

import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.network.SiteAnswerException
import com.deathknell.vellumnovel.data.sources.NovelSource
import com.deathknell.vellumnovel.data.sources.RemoteChapterRef
import com.deathknell.vellumnovel.data.sources.RemoteNovelDetails
import com.deathknell.vellumnovel.data.sources.SourceFilterOption
import com.deathknell.vellumnovel.data.sources.SourceMeta
import com.deathknell.vellumnovel.data.sources.SourceTrial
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
        webUrl = spec.normalizedBaseUrl(),
        iconUrl = spec.resolvedIconUrl(),
        iconGlyph = spec.iconGlyph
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

        val title = selectText(doc, spec.detailTitleSelector)
            .ifBlank { doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim().orEmpty() }
            .ifBlank { novel.title }
        val author = selectText(doc, spec.detailAuthorSelector)
            .ifBlank { selectText(doc, "[itemprop=author], a[href*='/author/'], a[href*='/authors/'], [rel=author], .author") }
            .ifBlank { novel.author }
        val cover = selectImageUrl(doc, spec.detailCoverSelector)
            ?: selectImageUrl(doc, ".book img, .summary_image img, .book-cover img, .novel-cover img, .cover img, article img")
            ?: doc.selectFirst("meta[property=og:image]")?.attr("content")?.trim()?.takeIf { it.isNotBlank() && !isPlaceholderImage(it) }?.let { resolveImageUrl(it) }
            ?: novel.coverUrl
        val synopsis = selectText(doc, spec.detailSynopsisSelector)
            .ifBlank { selectText(doc, ".desc-text, .summary__content, .synopsis, .description, [itemprop=description]") }
            .ifBlank { doc.selectFirst("meta[property=og:description]")?.attr("content")?.trim().orEmpty() }
            .ifBlank { doc.selectFirst("meta[name=description]")?.attr("content")?.trim().orEmpty() }
            .ifBlank { novel.synopsis }
        val tagsCsv = selectTagList(doc, spec.detailTagsSelector)
            .ifEmpty { selectTagList(doc, "[itemprop=genre], a[href*='/genre/'], a[href*='/genres/'], .genres a, .tags a") }
            .ifEmpty { novel.tags }
            .joinToString(",")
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

        val rawChapters = parseChapters(chapterDoc).ifEmpty { laterChapters(doc, targetUrl) }
            // A link back to the novel's own page isn't a chapter.
            .filter { (_, link) -> link.substringBefore('#').trimEnd('/') != targetUrl.substringBefore('#').trimEnd('/') }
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
        return RemoteNovelDetails(
            novel = updatedNovel, chapters = indexed,
            trackingOnly = SourceTrial.saysItOnlyTracks(doc.body().text())
        )
    }

    /** Many WordPress novel sites send the chapter list a moment after the page. This asks for it the way the page does. */
    private suspend fun laterChapters(doc: org.jsoup.nodes.Document, novelUrl: String): List<Pair<String, String>> {
        if (doc.selectFirst("#manga-chapters-holder, .wp-manga-chapter, body.wp-manga-page, div[id^=manga-chapters]") == null) return emptyList()
        val html = try {
            httpClient.postForm(
                url = novelUrl.substringBefore('?').trimEnd('/') + "/ajax/chapters/",
                formFields = emptyMap(),
                sourceId = meta.id,
                sourceDisplayName = meta.displayName,
                headers = spec.headers + mapOf("X-Requested-With" to "XMLHttpRequest", "Referer" to novelUrl),
                checkUrl = novelUrl
            )
        } catch (e: SiteAnswerException) {
            return emptyList()
        }
        return parseChapters(Jsoup.parse(html, novelUrl))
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
                ?: selectImageUrl(card, "img, [style*='background-image']")
            val author = firstText(card, spec.listAuthorSelector)
                .ifBlank { firstText(card, "[class*=author], a[href*='/author/'], a[href*='/authors/']") }
                .ifBlank { "Unknown Author" }
            val synopsis = firstText(card, spec.listSynopsisSelector)
                .ifBlank { firstText(card, ".summary, .synopsis, .desc, .excerpt, p") }
            val tags = selectTagList(card, spec.listTagsSelector)
                .ifEmpty { selectTagList(card, "a[href*='/genre/'], a[href*='/tag/']") }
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
        if (spec.chapterItemSelector.isNotBlank()) {
            val primary = extractChaptersFromSelector(doc, spec.chapterItemSelector, applySkip = true)
            if (primary.isNotEmpty()) return primary
        }
        // Smart fallback 1: common chapter list containers
        val containerFallback = extractChaptersFromSelector(
            doc,
            "#list-chapter a, .list-chapter a, .chapter-list a, ul.chapters a, .wp-manga-chapter a, .eplister a, #chapterlist a",
            applySkip = false
        )
        if (containerFallback.isNotEmpty()) return containerFallback

        // Smart fallback 2: same-host links containing chapter/ch-/episode patterns
        val navNoise = Regex("\\b(next|prev|previous|first|last|latest|newest|login|sign in|register|comment)\\b", RegexOption.IGNORE_CASE)
        val seen = mutableSetOf<String>()
        return runCatching {
            doc.select("a[href*='chapter'], a[href*='/ch-'], a[href*='/ch_'], a[href*='episode']")
        }.getOrElse { emptyList() }.mapNotNull { linkEl ->
            val rawHref = (linkEl.absUrl("href").ifBlank { linkEl.attr("href") }).trim()
            if (rawHref.isBlank() || rawHref.startsWith("javascript:", ignoreCase = true) || rawHref == "#") return@mapNotNull null
            if (!matchesHost(rawHref)) return@mapNotNull null
            val title = linkEl.text().trim()
            if (title.isBlank() || title.length > 140 || navNoise.containsMatchIn(title)) return@mapNotNull null
            if (!seen.add(rawHref)) return@mapNotNull null
            title to rawHref
        }
    }

    private fun extractChaptersFromSelector(
        doc: org.jsoup.nodes.Document,
        selector: String,
        applySkip: Boolean
    ): List<Pair<String, String>> {
        val elements = runCatching { doc.select(selector) }.getOrElse { emptyList() }
        val seenUrls = mutableSetOf<String>()
        return elements.mapNotNull { el ->
            if (applySkip && spec.skipChapterSelector.isNotBlank()) {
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
        val el = firstMatch(root, selector) ?: return null
        val styleBg = Regex("url\\(['\"]?([^'\")]+)['\"]?\\)", RegexOption.IGNORE_CASE)
            .find(el.attr("style"))?.groupValues?.getOrNull(1).orEmpty()
        val candidates = listOf(
            el.absUrl("data-src").ifBlank { el.attr("data-src") },
            el.absUrl("data-lazy-src").ifBlank { el.attr("data-lazy-src") },
            el.absUrl("data-original").ifBlank { el.attr("data-original") },
            el.absUrl("data-ll-src").ifBlank { el.attr("data-ll-src") },
            el.absUrl("data-echo").ifBlank { el.attr("data-echo") },
            el.absUrl("data-cfsrc").ifBlank { el.attr("data-cfsrc") },
            el.absUrl("data-bg").ifBlank { el.attr("data-bg") },
            el.attr("srcset").split(',').firstOrNull()?.trim()?.substringBefore(' ').orEmpty(),
            el.absUrl("src").ifBlank { el.attr("src") },
            styleBg,
            el.attr("content")
        )
        return candidates.firstOrNull { raw ->
            raw.isNotBlank() && !isPlaceholderImage(raw)
        }?.let { resolveImageUrl(it) }
    }

    private fun isPlaceholderImage(raw: String): Boolean {
        val lower = raw.lowercase()
        return lower.startsWith("data:") ||
            lower.contains("blank.") ||
            lower.contains("loading.") ||
            lower.contains("placeholder") ||
            lower.contains("spinner") ||
            lower.contains("1x1")
    }

    private fun resolveImageUrl(raw: String): String = when {
        raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true) -> raw
        raw.startsWith("//") -> "https:$raw"
        raw.startsWith("/") -> "$baseUrl$raw"
        else -> "$baseUrl/$raw"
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
