package com.deathknell.vellumnovel.data.sources

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * Pure-Jsoup article extractor for summary-only RSS feeds and independent WordPress/Ghost/Substack web serials.
 */
object WebArticleExtractor {

    private val NOISE_SELECTORS = listOf(
        "script", "style", "noscript", "iframe", "svg", "form", "nav", "header", "footer", "aside",
        "#comments", ".comments", ".comment-respond", ".sharedaddy", ".jp-relatedposts", ".related-posts",
        ".post-navigation", ".nav-links", ".chapter-nav", ".sidebar", ".widget", ".social-share",
        ".patreon-widget", "[role=navigation]", "[aria-hidden=true]"
    ).joinToString(", ")

    private val FAST_PATH_SELECTORS = listOf(
        ".chapter-inner.chapter-content",
        "#chp_raw",
        ".entry-content",
        ".post-content",
        ".elementor-widget-theme-post-content",
        ".gh-content",
        ".body.markup",
        ".available-content",
        "article .prose",
        "article"
    )

    private val POSITIVE_CLASS_REGEX = Regex("article|content|chapter|entry|post|story|prose|body|text", RegexOption.IGNORE_CASE)
    private val NEGATIVE_CLASS_REGEX = Regex("comment|meta|footer|header|nav|sidebar|share|promo|sponsor|related|subscribe", RegexOption.IGNORE_CASE)

    fun extract(html: String, baseUrl: String = ""): String {
        val doc = Jsoup.parse(html, baseUrl)
        doc.select(NOISE_SELECTORS).remove()
        doc.select("[style*='display:none'], [style*='display: none'], [style*='visibility:hidden'], [style*='font-size:0']").remove()

        // 1. CMS & web-fiction fast path
        for (selector in FAST_PATH_SELECTORS) {
            val candidate = doc.selectFirst(selector) ?: continue
            val textLen = candidate.text().trim().length
            if (textLen >= 450 && linkDensity(candidate) < 0.28) {
                trimNavEdgeParagraphs(candidate)
                return candidate.html()
            }
        }

        // 2. Readability-style paragraph density scoring fallback
        var bestEl: Element? = null
        var bestScore = 0.0
        for (el in doc.select("article, main, section, div")) {
            val paragraphs = el.select("> p")
            if (paragraphs.size < 2 && el.select("p").size < 3) continue
            val pList = if (paragraphs.size >= 2) paragraphs else el.select("p")
            var score = 0.0
            for (p in pList) {
                val len = p.text().trim().length
                if (len < 25) continue
                score += 1.0 + p.text().count { it == ',' } + minOf(len / 100.0, 3.0)
            }
            if (score <= 0.0) continue
            val classId = "${el.className()} ${el.id()}"
            if (POSITIVE_CLASS_REGEX.containsMatchIn(classId)) score += 25.0
            if (NEGATIVE_CLASS_REGEX.containsMatchIn(classId)) score -= 30.0
            val density = linkDensity(el)
            if (density > 0.35) continue
            val weighted = score * (1.0 - density)
            if (weighted > bestScore) {
                bestScore = weighted
                bestEl = el
            }
        }
        val winner = bestEl ?: doc.body()
        trimNavEdgeParagraphs(winner)
        return winner.html()
    }

    private fun linkDensity(el: Element): Double {
        val totalLen = el.text().length
        if (totalLen == 0) return 0.0
        val linkLen = el.select("a").sumOf { it.text().length }
        return linkLen.toDouble() / totalLen.toDouble()
    }

    private fun trimNavEdgeParagraphs(container: Element) {
        val ps = container.select("> p")
        if (ps.size < 3) return
        val first = ps.first()
        if (first != null && first.text().length < 120 && linkDensity(first) > 0.65) {
            first.remove()
        }
        val last = ps.last()
        if (last != null && last != first && last.text().length < 120 && linkDensity(last) > 0.65) {
            last.remove()
        }
    }
}
