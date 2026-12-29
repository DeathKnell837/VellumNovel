package com.deathknell.vellumnovel.data.extensions

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.jsoup.Jsoup
import java.net.URI

object ExtensionRepoParser {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encodeSpec(spec: VellumExtensionSpec): String = json.encodeToString(spec)

    fun decodeSpec(rawJson: String): Result<VellumExtensionSpec> = runCatching {
        val parsed = json.decodeFromString<VellumExtensionSpec>(rawJson)
        parsed.copy(id = parsed.normalizedId(), baseUrl = parsed.normalizedBaseUrl())
    }

    fun parseRepoPayload(rawJson: String, fallbackName: String = "Custom Repo"): Result<ExtensionRepoIndex> = runCatching {
        val trimmed = rawJson.trim()
        require(trimmed.isNotEmpty()) { "JSON payload is empty." }

        val element = json.parseToJsonElement(trimmed)
        when (element) {
            is JsonArray -> {
                // Detect Tachiyomi/Mihon APK extension repos clearly
                val firstObj = element.firstOrNull { it is JsonObject }?.jsonObject
                if (firstObj != null && (firstObj.containsKey("apk") || firstObj.containsKey("pkg"))) {
                    throw IllegalArgumentException(
                        "That looks like a Tachiyomi/Mihon APK repo. VellumNovel uses safe, lightweight JSON source repos (no APK installs). Use '+ Custom' to add a site directly or import a VellumNovel JSON repo."
                    )
                }
                // Detect LNReader JS plugin repos clearly
                if (firstObj != null && (firstObj.containsKey("pluginUrl") ||
                        (firstObj.containsKey("site") && firstObj["url"]?.toString()?.contains(".js") == true))
                ) {
                    throw IllegalArgumentException(
                        "That looks like an LNReader JavaScript plugin repo. VellumNovel uses declarative JSON specs (no JS execution). Use '+ Custom' (Auto-Detect / Madara preset) or a VellumNovel JSON repo."
                    )
                }
                val specs = json.decodeFromString<List<VellumExtensionSpec>>(trimmed)
                val valid = sanitizeSpecs(specs)
                require(valid.isNotEmpty()) { "No valid VellumNovel sources found in JSON array." }
                ExtensionRepoIndex(name = fallbackName, sources = valid)
            }
            is JsonObject -> {
                when {
                    element.containsKey("sources") -> {
                        val idx = json.decodeFromString<ExtensionRepoIndex>(trimmed)
                        val valid = sanitizeSpecs(idx.sources)
                        require(valid.isNotEmpty()) { "Repository index has no valid sources." }
                        idx.copy(
                            name = idx.name.ifBlank { fallbackName },
                            sources = valid
                        )
                    }
                    element.containsKey("baseUrl") && element.containsKey("name") -> {
                        val single = json.decodeFromString<VellumExtensionSpec>(trimmed)
                        val valid = sanitizeSpecs(listOf(single))
                        require(valid.isNotEmpty()) { "Source spec is missing a valid name or URL." }
                        ExtensionRepoIndex(
                            name = single.name.ifBlank { fallbackName },
                            description = single.description,
                            sources = valid
                        )
                    }
                    else -> {
                        throw IllegalArgumentException(
                            "Unrecognized JSON format. Expected a VellumNovel repo index ({ \"sources\": [...] }), a source array, or a single source spec."
                        )
                    }
                }
            }
            else -> throw IllegalArgumentException("Invalid JSON root element.")
        }
    }

    private fun sanitizeSpecs(specs: List<VellumExtensionSpec>): List<VellumExtensionSpec> =
        specs.mapNotNull { spec ->
            val name = spec.name.trim()
            val base = spec.normalizedBaseUrl()
            val specUrl = spec.specUrl.trim()
            if (name.isBlank() || (base.isBlank() && specUrl.isBlank())) {
                null
            } else {
                spec.copy(
                    id = spec.normalizedId(),
                    name = name,
                    baseUrl = base,
                    specUrl = specUrl
                )
            }
        }.distinctBy { it.id }
}

object ExtensionPresets {

    fun slugId(name: String, baseUrl: String): String {
        val host = runCatching { URI(baseUrl).host.orEmpty() }.getOrDefault("")
            .removePrefix("www.")
            .substringBefore('.')
        val seed = host.ifBlank { name }
        val clean = seed.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "custom" }
        return if (clean.startsWith("ext_")) clean else "ext_$clean"
    }

    fun madaraPreset(name: String, baseUrl: String): VellumExtensionSpec {
        val base = baseUrl.trim().trimEnd('/')
        val resolvedName = name.trim().ifBlank { hostToTitle(base) }
        return VellumExtensionSpec(
            id = slugId(resolvedName, base),
            name = resolvedName,
            accentColor = "#8B5CF6",
            version = 1,
            lang = "en",
            description = "WordPress / Madara web-novel template (free chapters only).",
            baseUrl = base,
            browseUrl = "{baseUrl}/novel/page/{page}/?m_orderby={sort}",
            searchUrl = "{baseUrl}/page/{page}/?s={query}&post_type=wp-manga",
            listItemSelector = ".c-tabs-item__content, .page-item-detail, .manga__item",
            listTitleSelector = ".post-title h3 a, .post-title a, h3 a, h4 a",
            listUrlSelector = ".post-title a, h3 a, a",
            listCoverSelector = "img",
            listAuthorSelector = ".mg_author .summary-content, .author-content",
            listSynopsisSelector = ".summary__content p, .mg_summary",
            listTagsSelector = ".mg_genres a, .genres-content a",
            listRatingSelector = ".score, .post-total-rating .score",
            listChaptersSelector = ".chapter-item a, .latest-chap a",
            listStatusSelector = ".mg_status .summary-content",
            detailTitleSelector = ".post-title h1, h1",
            detailAuthorSelector = ".author-content a, .author-content",
            detailCoverSelector = ".summary_image img",
            detailSynopsisSelector = ".summary__content, .description-summary .summary__content",
            detailTagsSelector = ".genres-content a, .tags-content a",
            detailStatusSelector = ".post-status .summary-content",
            detailRatingSelector = "#averagerate, .score",
            chapterItemSelector = "li.wp-manga-chapter, .listing-chapters_wrap li",
            chapterTitleSelector = "a",
            skipChapterSelector = ".locked, .premium-block, .coin, svg.fa-lock, i.fa-lock",
            reverseChapters = true,
            contentSelector = ".reading-content .text-left, .reading-content",
            removeSelectors = listOf(".ad", ".ads", ".code-block", ".sharedaddy", ".c-ads"),
            sorts = listOf(
                ExtensionFilterSpec("Latest", "latest"),
                ExtensionFilterSpec("Popular", "views"),
                ExtensionFilterSpec("Rating", "rating"),
                ExtensionFilterSpec("New", "new-manga")
            )
        )
    }

    fun novelCatalogPreset(name: String, baseUrl: String): VellumExtensionSpec {
        val base = baseUrl.trim().trimEnd('/')
        val resolvedName = name.trim().ifBlank { hostToTitle(base) }
        return VellumExtensionSpec(
            id = slugId(resolvedName, base),
            name = resolvedName,
            accentColor = "#3B82F6",
            version = 1,
            lang = "en",
            description = "General web-novel catalog template with readability fallback.",
            baseUrl = base,
            browseUrl = "{baseUrl}/?page={page}",
            searchUrl = "{baseUrl}/?s={query}",
            listItemSelector = ".novel-item, .book-item, .list-novel .row, article.novel, article",
            listTitleSelector = ".novel-title a, .title a, h2 a, h3 a, a",
            listUrlSelector = ".novel-title a, .title a, h2 a, h3 a, a",
            listCoverSelector = "img",
            listAuthorSelector = ".author, .byline",
            listSynopsisSelector = ".excerpt, .summary, p",
            listTagsSelector = ".genres a, .tags a, .tag",
            listRatingSelector = ".rating, .score",
            listChaptersSelector = ".chapter-count, .chapters",
            detailTitleSelector = "h1.title, .novel-title, h1",
            detailAuthorSelector = ".author a, .author, [rel=author]",
            detailCoverSelector = ".book-cover img, .cover img, article img",
            detailSynopsisSelector = ".desc-text, .synopsis, .summary, .description",
            detailTagsSelector = ".categories a, .genres a, .tags a, [rel=tag]",
            detailStatusSelector = ".status, .info .status",
            chapterItemSelector = ".list-chapter li a, .chapter-list li a, .chapters a",
            chapterTitleSelector = "",
            skipChapterSelector = ".locked, .vip, .paid, svg.lock",
            reverseChapters = false,
            contentSelector = "" // Empty triggers WebArticleExtractor readability fallback
        )
    }

    fun blogSerialPreset(name: String, baseUrl: String): VellumExtensionSpec {
        val base = baseUrl.trim().trimEnd('/')
        val resolvedName = name.trim().ifBlank { hostToTitle(base) }
        return VellumExtensionSpec(
            id = slugId(resolvedName, base),
            name = resolvedName,
            accentColor = "#10B981",
            version = 1,
            lang = "en",
            description = "Blog / WordPress / Ghost web serial using smart article extraction.",
            baseUrl = base,
            browseUrl = "{baseUrl}/page/{page}/",
            searchUrl = "{baseUrl}/?s={query}",
            listItemSelector = "article, .post, .gh-card",
            listTitleSelector = "h2 a, h3 a, .entry-title a, .gh-card-title, a",
            listUrlSelector = "h2 a, h3 a, .entry-title a, a",
            listCoverSelector = "img",
            listAuthorSelector = ".author, .byline, [rel=author]",
            listSynopsisSelector = ".entry-summary, .excerpt, p",
            listTagsSelector = "[rel=tag], .tags a",
            detailTitleSelector = "h1.entry-title, h1",
            detailAuthorSelector = ".author, [rel=author]",
            detailCoverSelector = "article img, .wp-post-image",
            detailSynopsisSelector = ".entry-content p, .post-content p",
            chapterItemSelector = ".entry-content a[href*='/chapter'], .table-of-contents a, article ul li a",
            contentSelector = "" // Smart WebArticleExtractor fallback
        )
    }

    fun extractFaviconUrl(doc: org.jsoup.nodes.Document, baseUrl: String): String {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val candidates = listOf(
            "link[rel='apple-touch-icon']",
            "link[rel='apple-touch-icon-precomposed']",
            "link[rel='icon'][sizes='192x192']",
            "link[rel='icon'][sizes='128x128']",
            "link[rel='icon'][sizes='96x96']",
            "link[rel='icon']",
            "link[rel='shortcut icon']"
        )
        for (sel in candidates) {
            val link = runCatching { doc.selectFirst(sel) }.getOrNull() ?: continue
            val href = link.absUrl("href").ifBlank { link.attr("href") }.trim()
            if (href.isNotBlank() && !href.startsWith("data:", ignoreCase = true)) {
                return resolveUrl(href, cleanBase)
            }
        }
        return if (cleanBase.startsWith("http", ignoreCase = true)) "$cleanBase/favicon.ico" else ""
    }

    private fun detectSearchUrl(doc: org.jsoup.nodes.Document, baseUrl: String): String? {
        val forms = doc.select("form")
        val paramNames = setOf("keyword", "q", "s", "search", "query", "k")
        for (form in forms) {
            val inputs = form.select("input[name]")
            val queryInput = inputs.firstOrNull { inp ->
                val name = inp.attr("name").lowercase()
                val type = inp.attr("type").lowercase()
                name in paramNames && type != "hidden" && type != "submit"
            } ?: continue
            val actionRaw = form.absUrl("action").ifBlank { form.attr("action") }.ifBlank { "$baseUrl/" }
            val action = resolveUrl(actionRaw, baseUrl)
            val param = queryInput.attr("name")
            val sep = if (action.contains('?')) "&" else "?"
            return "$action$sep$param={query}"
        }
        return null
    }

    private fun resolveUrl(raw: String, baseUrl: String): String = when {
        raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true) -> raw
        raw.startsWith("//") -> "https:$raw"
        raw.startsWith("/") -> "$baseUrl$raw"
        else -> "$baseUrl/$raw"
    }

    fun autoDetectSpec(siteUrl: String, html: String): Pair<VellumExtensionSpec, String> {
        val base = siteUrl.trim().trimEnd('/')
        val doc = Jsoup.parse(html, base)
        val rawTitle = doc.title().substringBefore(" - ").substringBefore(" | ").substringBefore(" — ").trim()
        val inferredName = rawTitle.take(28).ifBlank { hostToTitle(base) }
        val favicon = extractFaviconUrl(doc, base)
        val detectedSearch = detectSearchUrl(doc, base)

        val isMadara = html.contains("wp-manga", ignoreCase = true) ||
            doc.select(".c-tabs-item__content, .page-item-detail, li.wp-manga-chapter").isNotEmpty()
        if (isMadara) {
            val spec = madaraPreset(inferredName, base).copy(
                iconUrl = favicon,
                searchUrl = detectedSearch ?: "{baseUrl}/page/{page}/?s={query}&post_type=wp-manga"
            )
            val count = runCatching { doc.select(spec.listItemSelector).size }.getOrDefault(0)
            return spec to if (count > 0) "Madara / WordPress ($count items)" else "Madara / WordPress Novel"
        }

        // Score candidate list-item selectors live against the fetched HTML
        val catalogCandidates = listOf(
            ".list-novel .row",
            ".novel-item",
            ".book-item",
            ".novel-list .item",
            ".series-list .item",
            ".col-novel-main .list .row",
            ".card-body",
            "article.novel",
            "article.post",
            ".gh-card",
            ".item",
            "article"
        )
        var bestSel = ""
        var bestCount = 0
        for (sel in catalogCandidates) {
            val count = runCatching {
                doc.select(sel).count { el -> el.selectFirst("a[href]") != null }
            }.getOrDefault(0)
            if (count in 3..60 && count > bestCount) {
                bestCount = count
                bestSel = sel
            }
        }

        val isBlog = html.contains("wp-content", ignoreCase = true) ||
            html.contains("ghost", ignoreCase = true) ||
            doc.select(".entry-content, .gh-card").isNotEmpty()
        if (isBlog && (bestSel.isBlank() || bestSel == "article" || bestSel == ".gh-card" || bestSel == "article.post")) {
            val spec = blogSerialPreset(inferredName, base).copy(
                iconUrl = favicon,
                listItemSelector = bestSel.ifBlank { "article, .post, .gh-card" },
                searchUrl = detectedSearch ?: "{baseUrl}/?s={query}"
            )
            return spec to if (bestCount > 0) "Blog / Web Serial ($bestCount items)" else "Blog / Web Serial"
        }

        val spec = novelCatalogPreset(inferredName, base).copy(
            iconUrl = favicon,
            listItemSelector = bestSel.ifBlank { novelCatalogPreset(inferredName, base).listItemSelector },
            searchUrl = detectedSearch ?: "{baseUrl}/?s={query}"
        )
        val label = if (bestCount > 0) "Novel Catalog ($bestCount items)" else "Generic Template"
        return spec to label
    }

    /**
     * Inspects a single sample novel detail page to auto-discover working cover, author,
     * synopsis, tags, and chapter-list CSS selectors.
     */
    fun autoDetectFromNovelPage(
        novelUrl: String,
        html: String,
        baseSpec: VellumExtensionSpec
    ): Pair<VellumExtensionSpec, String> {
        val doc = Jsoup.parse(html, novelUrl)
        val found = mutableListOf<String>()

        val coverSel = listOf(
            ".book img", ".summary_image img", ".book-cover img", ".novel-cover img",
            ".cover img", "[itemprop=image]", ".books img", "article img"
        ).firstOrNull { sel ->
            val el = runCatching { doc.selectFirst(sel) }.getOrNull() ?: return@firstOrNull false
            el.attr("data-src").isNotBlank() || el.attr("src").isNotBlank() || el.attr("content").isNotBlank()
        } ?: baseSpec.detailCoverSelector
        if (coverSel.isNotBlank() && coverSel != baseSpec.detailCoverSelector) found.add("cover")

        val authorSel = listOf(
            "[itemprop=author]", ".author-content a", ".author a", ".info a[href*='/author/']",
            "a[href*='/author/']", "a[href*='/authors/']", "[rel=author]", ".author"
        ).firstOrNull { sel ->
            runCatching { doc.selectFirst(sel)?.text()?.trim() }.getOrNull().orEmpty().isNotBlank()
        } ?: baseSpec.detailAuthorSelector
        if (authorSel.isNotBlank() && authorSel != baseSpec.detailAuthorSelector) found.add("author")

        val synopsisSel = listOf(
            ".desc-text", ".summary__content", ".synopsis", ".description", ".novel-summary",
            "[itemprop=description]", ".entry-content"
        ).firstOrNull { sel ->
            runCatching { doc.selectFirst(sel)?.text()?.trim()?.length ?: 0 }.getOrDefault(0) >= 40
        } ?: baseSpec.detailSynopsisSelector
        if (synopsisSel.isNotBlank() && synopsisSel != baseSpec.detailSynopsisSelector) found.add("synopsis")

        val tagsSel = listOf(
            ".genres-content a", ".info a[href*='/genre/']", "a[href*='/genre/']",
            "a[href*='/genres/']", ".tags a", ".categories a", "[rel=tag]"
        ).firstOrNull { sel ->
            runCatching { doc.select(sel).size }.getOrDefault(0) >= 1
        } ?: baseSpec.detailTagsSelector
        if (tagsSel.isNotBlank()) found.add("tags")

        val chapterCandidates = listOf(
            "li.wp-manga-chapter a",
            ".list-chapter li a",
            "#list-chapter li a",
            ".chapter-list li a",
            "#chapterlist li a",
            ".eplister li a",
            "ul.chapters li a",
            ".chapters a",
            "a[href*='chapter']",
            "a[href*='/ch-']",
            "a[href*='/ch_']"
        )
        var bestChSel = baseSpec.chapterItemSelector
        var bestChCount = 0
        for (sel in chapterCandidates) {
            val count = runCatching { doc.select(sel).size }.getOrDefault(0)
            if (count > bestChCount) {
                bestChCount = count
                bestChSel = sel
            }
        }
        if (bestChCount > 0) found.add("$bestChCount chapters")

        val updated = baseSpec.copy(
            detailCoverSelector = coverSel,
            detailAuthorSelector = authorSel,
            detailSynopsisSelector = synopsisSel,
            detailTagsSelector = tagsSel,
            chapterItemSelector = bestChSel,
            iconUrl = baseSpec.iconUrl.ifBlank { extractFaviconUrl(doc, baseSpec.normalizedBaseUrl()) }
        )
        val summary = if (found.isEmpty()) "No extra fields detected — adjust selectors or use Test Live."
        else "Detected ${found.joinToString(", ")}."
        return updated to summary
    }

    private fun hostToTitle(url: String): String {
        val host = runCatching { URI(url).host.orEmpty() }.getOrDefault("")
            .removePrefix("www.")
            .substringBefore('.')
        return host.replace(Regex("[-_]+"), " ")
            .split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
            .ifBlank { "Custom Source" }
    }
}
