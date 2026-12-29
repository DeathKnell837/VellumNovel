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

    fun autoDetectSpec(siteUrl: String, html: String): Pair<VellumExtensionSpec, String> {
        val base = siteUrl.trim().trimEnd('/')
        val doc = Jsoup.parse(html, base)
        val rawTitle = doc.title().substringBefore(" - ").substringBefore(" | ").substringBefore(" — ").trim()
        val inferredName = rawTitle.take(28).ifBlank { hostToTitle(base) }

        val isMadara = html.contains("wp-manga", ignoreCase = true) ||
            doc.select(".c-tabs-item__content, .page-item-detail, li.wp-manga-chapter").isNotEmpty()
        if (isMadara) {
            return madaraPreset(inferredName, base) to "Madara / WordPress Novel"
        }

        val isCatalog = doc.select(".novel-item, .book-item, .list-novel, .novel-list, .series-list").isNotEmpty()
        if (isCatalog) {
            return novelCatalogPreset(inferredName, base) to "Novel Catalog"
        }

        val isBlog = html.contains("wp-content", ignoreCase = true) ||
            html.contains("ghost", ignoreCase = true) ||
            doc.select("article, .entry-content, .gh-card").isNotEmpty()
        if (isBlog) {
            return blogSerialPreset(inferredName, base) to "Blog / Web Serial"
        }

        return novelCatalogPreset(inferredName, base) to "Generic Template"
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
