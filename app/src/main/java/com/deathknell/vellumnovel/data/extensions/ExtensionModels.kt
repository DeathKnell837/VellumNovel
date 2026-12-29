package com.deathknell.vellumnovel.data.extensions

import kotlinx.serialization.Serializable

@Serializable
data class ExtensionFilterSpec(
    val label: String,
    val value: String
)

/**
 * Declarative, sandboxed JSON source specification (no arbitrary remote APK/DEX/JS execution).
 * All network requests go through ResilientHttpClient and all HTML parsing uses Jsoup.
 */
@Serializable
data class VellumExtensionSpec(
    val id: String,
    val name: String,
    val shortName: String = "",
    val iconLabel: String = "",
    val iconUrl: String = "",
    val iconGlyph: String = "auto",
    val accentColor: String = "#7C6CF0",
    val version: Int = 1,
    val lang: String = "en",
    val description: String = "",
    val baseUrl: String,
    val specUrl: String = "",
    val headers: Map<String, String> = emptyMap(),

    // Browse & Search
    val browseUrl: String = "",
    val searchUrl: String = "",
    val searchMethod: String = "GET", // "GET" or "POST"
    val searchFormBody: Map<String, String> = emptyMap(),
    val listItemSelector: String = "",
    val listTitleSelector: String = "a",
    val listUrlSelector: String = "a",
    val listCoverSelector: String = "img",
    val listAuthorSelector: String = "",
    val listSynopsisSelector: String = "",
    val listTagsSelector: String = "",
    val listRatingSelector: String = "",
    val listChaptersSelector: String = "",
    val listStatusSelector: String = "",

    // Details & Chapter List
    val detailTitleSelector: String = "h1",
    val detailAuthorSelector: String = "",
    val detailCoverSelector: String = "",
    val detailSynopsisSelector: String = "",
    val detailTagsSelector: String = "",
    val detailStatusSelector: String = "",
    val detailRatingSelector: String = "",
    val chapterListUrl: String = "",
    val chapterListMethod: String = "GET",
    val chapterItemSelector: String = "",
    val chapterTitleSelector: String = "",
    val chapterUrlAttr: String = "href",
    val skipChapterSelector: String = "",
    val reverseChapters: Boolean = false,

    // Reader Content & Filters
    val contentSelector: String = "",
    val removeSelectors: List<String> = emptyList(),
    val sorts: List<ExtensionFilterSpec> = emptyList(),
    val tags: List<ExtensionFilterSpec> = emptyList(),
    val supportsPagination: Boolean = true
) {
    /** Sanitizes ID and enforces `ext_` prefix so extensions can never shadow built-in sources. */
    fun normalizedId(): String {
        val raw = id.lowercase()
            .replace(Regex("[^a-z0-9_]+"), "_")
            .trim('_')
            .ifBlank {
                name.lowercase().replace(Regex("[^a-z0-9_]+"), "_").trim('_').ifBlank { "custom" }
            }
        return if (raw.startsWith("ext_")) raw else "ext_$raw"
    }

    fun normalizedBaseUrl(): String = baseUrl.trim().trimEnd('/')

    fun resolvedIconUrl(): String =
        iconUrl.trim().ifBlank {
            normalizedBaseUrl().takeIf { it.startsWith("http", ignoreCase = true) }?.let { "$it/favicon.ico" }.orEmpty()
        }

    fun accentColorLong(): Long {
        val cleaned = accentColor.trim().removePrefix("#")
        val parsed = when (cleaned.length) {
            6 -> cleaned.toLongOrNull(16)?.or(0xFF000000L)
            8 -> cleaned.toLongOrNull(16)
            else -> null
        }
        return parsed ?: 0xFF7C6CF0L
    }

    fun resolvedShortName(): String = shortName.trim().ifBlank {
        name.trim().take(14)
    }

    fun resolvedIconLabel(): String {
        val explicit = iconLabel.trim()
        if (explicit.isNotEmpty()) return explicit.take(3).uppercase()
        val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return when {
            words.size >= 2 -> "${words[0].first()}${words[1].first()}".uppercase()
            words.size == 1 -> words[0].take(2).uppercase()
            else -> "EX"
        }
    }

    fun isPointerOnly(): Boolean =
        specUrl.isNotBlank() && listItemSelector.isBlank() && chapterItemSelector.isBlank()
}

@Serializable
data class ExtensionRepoIndex(
    val name: String = "Custom Repo",
    val description: String = "",
    val sources: List<VellumExtensionSpec> = emptyList()
)

data class ExtensionTestReport(
    val success: Boolean,
    val browseCount: Int,
    val sampleTitles: List<String>,
    val coversFound: Int = 0,
    val sampleChapterCount: Int = 0,
    val latencyMs: Long = 0L,
    val message: String
)
