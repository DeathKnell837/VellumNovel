package com.deathknell.vellumnovel.data.engine

import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

data class AutoFixReport(
    val mojibakeFixed: Int = 0,
    val boilerplateStripped: Int = 0,
    val hardWrapsJoined: Int = 0,
    val typographyFixes: Int = 0,
    val duplicateHeadersRemoved: Int = 0,
    val customRuleMatches: Int = 0,
    val htmlTagsCleaned: Int = 0
) {
    val totalFixes: Int
        get() = mojibakeFixed + boilerplateStripped + hardWrapsJoined +
            typographyFixes + duplicateHeadersRemoved + customRuleMatches + htmlTagsCleaned

    fun summaryLine(): String {
        val parts = mutableListOf<String>()
        if (mojibakeFixed > 0) parts += "$mojibakeFixed encoding"
        if (boilerplateStripped > 0) parts += "$boilerplateStripped boilerplate"
        if (hardWrapsJoined > 0) parts += "$hardWrapsJoined wraps"
        if (typographyFixes > 0) parts += "$typographyFixes typography"
        if (duplicateHeadersRemoved > 0) parts += "$duplicateHeadersRemoved dup headers"
        if (customRuleMatches > 0) parts += "$customRuleMatches rules"
        if (htmlTagsCleaned > 0) parts += "$htmlTagsCleaned html"
        return if (parts.isEmpty()) "Text is already clean" else "Fixed: ${parts.joinToString(" · ")}"
    }
}

data class AutoFixResult(
    val cleanedText: String,
    val report: AutoFixReport,
    val wordCount: Int
)

object AutoFixEngine {

    private val MOJIBAKE_MAP = linkedMapOf(
        "â€™" to "’",
        "â€˜" to "‘",
        "â€œ" to "“",
        "â€\u009D" to "”",
        "â€”" to "—",
        "â€“" to "–",
        "â€¦" to "…",
        "â€¢" to "•",
        "â€" to "”",
        "Ã©" to "é",
        "Ã¨" to "è",
        "Ãª" to "ê",
        "Ã«" to "ë",
        "Ã¡" to "á",
        "Ã " to "à",
        "Ã¢" to "â",
        "Ã¤" to "ä",
        "Ã³" to "ó",
        "Ã²" to "ò",
        "Ã¶" to "ö",
        "Ã´" to "ô",
        "Ãº" to "ú",
        "Ã¹" to "ù",
        "Ã¼" to "ü",
        "Ã±" to "ñ",
        "Ã§" to "ç",
        "Ã¯" to "ï",
        "Ã®" to "î",
        "Ã‰" to "É",
        "Ã“" to "Ó",
        "Ãœ" to "Ü",
        "Â " to " ",
        "Â«" to "«",
        "Â»" to "»"
    )

    private val ZERO_WIDTH_REGEX = Regex("[\u200B-\u200D\u2060\uFEFF]")
    private val HTML_DETECT_REGEX = Regex("<\\s*(p|div|br|html|body|h[1-6]|section|article|blockquote|span|table|script|style)\\b[^>]*>", RegexOption.IGNORE_CASE)

    private val GUTENBERG_START_REGEX = Regex("\\*{2,}\\s*START OF (THE|THIS) PROJECT GUTENBERG EBOOK.*?\\*{2,}", RegexOption.IGNORE_CASE)
    private val GUTENBERG_END_REGEX = Regex("\\*{2,}\\s*END OF (THE|THIS) PROJECT GUTENBERG EBOOK.*?\\*{2,}", RegexOption.IGNORE_CASE)

    private val BOILERPLATE_LINE_PATTERNS = listOf(
        Regex("^\\s*\\[?\\s*(previous|next)\\s+chapter\\b.*\\b(next\\s+chapter|table of contents|toc|index)?\\s*\\]?\\s*$", RegexOption.IGNORE_CASE),
        Regex("^\\s*(←|<-|«)\\s*prev(ious)?.*next\\s*(→|->|»)\\s*$", RegexOption.IGNORE_CASE),
        Regex("^\\s*produced by .+ online distributed proofreading.*$", RegexOption.IGNORE_CASE),
        Regex("^\\s*transcriber'?s? note\\s*:.*$", RegexOption.IGNORE_CASE),
        Regex("^\\s*end of the project gutenberg.*$", RegexOption.IGNORE_CASE),
        Regex("^\\s*sponsored by .*$", RegexOption.IGNORE_CASE),
        Regex("^\\s*support the author on patreon.*$", RegexOption.IGNORE_CASE),
        Regex("^\\s*this chapter was updated.*$", RegexOption.IGNORE_CASE),
        Regex("^\\s*click here to read.*$", RegexOption.IGNORE_CASE),
        Regex("^\\s*edit\\s*$", RegexOption.IGNORE_CASE)
    )

    private val SCENE_BREAK_REGEX = Regex("^\\s*([*#=~—–\\-•·]\\s*){3,}\\s*$")
    private val MULTI_SPACE_REGEX = Regex("[ \\t]{2,}")
    private val DOUBLE_HYPHEN_REGEX = Regex("(?<!-)--(?!-)")
    private val TRIPLE_DOT_REGEX = Regex("\\.{3,}")
    private val MISSING_SPACE_AFTER_PUNCT = Regex("([.!?])([A-Z][a-z])")
    private val MULTI_BLANK_LINES = Regex("\\n{3,}")
    private val NON_ABBR_EXCLUSION = setOf("Mr.", "Mrs.", "Ms.", "Dr.", "Prof.", "St.", "Sr.", "Jr.", "Ph.D.", "U.S.", "U.K.", "e.g.", "i.e.")

    fun cleanChapter(
        rawText: String,
        chapterTitle: String = "",
        config: AutoFixConfig = AutoFixConfig(),
        rules: List<ReplaceRuleEntity> = emptyList()
    ): AutoFixResult {
        if (rawText.isBlank()) {
            return AutoFixResult("", AutoFixReport(), 0)
        }
        if (!config.autoFixEnabled) {
            val plain = if (HTML_DETECT_REGEX.containsMatchIn(rawText)) extractHtmlToText(rawText) else rawText
            val normalized = plain.replace("\r\n", "\n").replace('\r', '\n').trim()
            return AutoFixResult(normalized, AutoFixReport(), countWords(normalized))
        }

        var text = rawText
        var mojibakeCount = 0
        var boilerplateCount = 0
        var hardWrapCount = 0
        var typographyCount = 0
        var dupHeaderCount = 0
        var ruleCount = 0
        var htmlCount = 0

        // Stage 1: HTML-to-clean-text extraction
        if (HTML_DETECT_REGEX.containsMatchIn(text)) {
            val beforeLen = text.length
            text = extractHtmlToText(text)
            if (text.length != beforeLen) htmlCount++
        }

        // Normalize line endings and non-breaking spaces
        text = text.replace("\r\n", "\n").replace('\r', '\n').replace('\u00A0', ' ')

        // Stage 2: Mojibake & zero-width stealth character healer
        if (config.fixMojibake) {
            val zwMatches = ZERO_WIDTH_REGEX.findAll(text).count()
            if (zwMatches > 0) {
                text = ZERO_WIDTH_REGEX.replace(text, "")
                mojibakeCount += zwMatches
            }
            for ((garbled, fixed) in MOJIBAKE_MAP) {
                if (text.contains(garbled)) {
                    val occurrences = text.windowed(garbled.length).count { it == garbled }
                    text = text.replace(garbled, fixed)
                    mojibakeCount += occurrences.coerceAtLeast(1)
                }
            }
            // Stray replacement char cleanup when isolated around spaces/words
            if (text.contains('\uFFFD')) {
                val c = text.count { it == '\uFFFD' }
                text = text.replace("\uFFFD", "")
                mojibakeCount += c
            }
        }

        // Stage 3: Boilerplate stripper (Gutenberg headers/footers & web nav clutter)
        if (config.stripBoilerplate) {
            val startMatch = GUTENBERG_START_REGEX.find(text)
            if (startMatch != null) {
                text = text.substring(startMatch.range.last + 1)
                boilerplateCount++
            }
            val endMatch = GUTENBERG_END_REGEX.find(text)
            if (endMatch != null) {
                text = text.substring(0, endMatch.range.first)
                boilerplateCount++
            }
            val filteredLines = mutableListOf<String>()
            for (line in text.lines()) {
                val matched = BOILERPLATE_LINE_PATTERNS.any { it.matches(line) }
                if (matched) {
                    boilerplateCount++
                } else {
                    filteredLines.add(line)
                }
            }
            text = filteredLines.joinToString("\n")
        }

        // Stage 4: Hard line-wrap reconstructor
        if (config.unwrapHardLines) {
            val (unwrapped, joined) = unwrapHardWrappedText(text)
            text = unwrapped
            hardWrapCount += joined
        }

        // Stage 5: Smart typography polish
        if (config.polishTypography) {
            val (polished, fixes) = polishTypography(text)
            text = polished
            typographyCount += fixes
        }

        // Stage 6: Remove duplicate chapter title at top of chapter body
        if (config.removeDuplicateTitle && chapterTitle.isNotBlank()) {
            val (deduped, removed) = removeDuplicateHeading(text, chapterTitle)
            text = deduped
            dupHeaderCount += removed
        }

        // Stage 7: Apply user Find & Replace / Regex rules safely
        if (config.applyReplaceRules && rules.isNotEmpty()) {
            for (rule in rules.filter { it.enabled && it.pattern.isNotEmpty() }) {
                try {
                    if (rule.isRegex) {
                        val opts = if (rule.ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
                        val regex = Regex(rule.pattern, opts)
                        val count = regex.findAll(text).count()
                        if (count > 0) {
                            text = regex.replace(text, rule.replacement)
                            ruleCount += count
                        }
                    } else {
                        val regex = Regex(
                            Regex.escape(rule.pattern),
                            if (rule.ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
                        )
                        val count = regex.findAll(text).count()
                        if (count > 0) {
                            text = regex.replace(text, Regex.escapeReplacement(rule.replacement))
                            ruleCount += count
                        }
                    }
                } catch (_: Exception) {
                    // Never crash on an invalid user regex
                }
            }
        }

        text = MULTI_BLANK_LINES.replace(text, "\n\n").trim()

        val report = AutoFixReport(
            mojibakeFixed = mojibakeCount,
            boilerplateStripped = boilerplateCount,
            hardWrapsJoined = hardWrapCount,
            typographyFixes = typographyCount,
            duplicateHeadersRemoved = dupHeaderCount,
            customRuleMatches = ruleCount,
            htmlTagsCleaned = htmlCount
        )
        return AutoFixResult(text, report, countWords(text))
    }

    fun extractHtmlToText(html: String): String {
        val doc: Document = Jsoup.parse(html)
        // Strip non-content elements and Wikisource/Gutenberg navigation chrome
        doc.select(
            "script, style, nav, footer, header, noscript, iframe, svg, form, button, " +
                ".mw-editsection, .ws-noexport, .gen_header, .headertemplate, .footertemplate, " +
                ".noprint, .toc, .navbox, .chapter-nav, .post-navigation, .sharedaddy, .ad, .ads"
        ).remove()

        doc.select("br").append("\n")
        val body = doc.body()
        val blocks = mutableListOf<String>()

        fun emitElement(el: Element) {
            val tag = el.tagName().lowercase()
            when (tag) {
                "p", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "li", "pre" -> {
                    val content = el.text().replace('\u00A0', ' ').trim()
                    if (content.isNotEmpty()) {
                        blocks.add(if (tag == "li") "• $content" else content)
                    }
                }
                "hr" -> blocks.add("* * *")
                "div", "section", "article", "main", "body", "center", "span", "ul", "ol", "table", "tbody", "tr", "td" -> {
                    val hasBlockChildren = el.children().any {
                        it.tagName().lowercase() in setOf(
                            "p", "div", "section", "article", "h1", "h2", "h3", "h4", "h5", "h6",
                            "blockquote", "ul", "ol", "li", "hr", "table", "pre"
                        )
                    }
                    if (!hasBlockChildren) {
                        val content = el.wholeText()
                            .replace('\u00A0', ' ')
                            .lines()
                            .joinToString("\n") { it.trim() }
                            .trim()
                        if (content.isNotEmpty()) blocks.add(content)
                    } else {
                        for (child in el.childNodes()) {
                            when (child) {
                                is Element -> emitElement(child)
                                is TextNode -> {
                                    val t = child.text().trim()
                                    if (t.isNotEmpty()) blocks.add(t)
                                }
                            }
                        }
                    }
                }
                else -> {
                    val t = el.text().trim()
                    if (t.isNotEmpty()) blocks.add(t)
                }
            }
        }

        emitElement(body)
        return if (blocks.isEmpty()) {
            doc.body().text().trim()
        } else {
            blocks.joinToString("\n\n")
        }
    }

    private fun unwrapHardWrappedText(text: String): Pair<String, Int> {
        val rawParagraphs = text.split(Regex("\\n\\s*\\n+"))
        var joinedCount = 0
        val resultParagraphs = rawParagraphs.map { block ->
            val lines = block.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
            if (lines.size <= 1) {
                return@map lines.joinToString("") { it.trim() }
            }
            // Detect whether this block is hard-wrapped prose (most non-last lines ~45-95 chars)
            val nonLastLines = lines.dropLast(1)
            val avgLen = nonLastLines.map { it.trim().length }.average()
            val looksHardWrapped = avgLen in 42.0..105.0 &&
                nonLastLines.count { it.trim().length >= 38 } >= (nonLastLines.size * 0.55)

            if (!looksHardWrapped) {
                // Keep poetry / dialogue lists / structured lines intact
                return@map lines.joinToString("\n") { it.trim() }
            }

            val builder = StringBuilder()
            for (i in lines.indices) {
                val line = lines[i].trim()
                if (i == 0) {
                    builder.append(line)
                    continue
                }
                val prev = lines[i - 1].trim()
                val isSceneBreak = SCENE_BREAK_REGEX.matches(line) || SCENE_BREAK_REGEX.matches(prev)
                val isDialogueStart = line.startsWith("\"") || line.startsWith("“") || line.startsWith("—")
                val prevShortEnded = prev.length < 44 && (prev.endsWith(".") || prev.endsWith("!") || prev.endsWith("?") || prev.endsWith("”") || prev.endsWith("\""))
                val isIndented = lines[i].startsWith("  ") || lines[i].startsWith("\t")

                if (isSceneBreak || prevShortEnded || (isDialogueStart && prevShortEnded) || isIndented) {
                    builder.append("\n\n").append(line)
                } else {
                    if (prev.endsWith("-") && !prev.endsWith("--") && prev.length >= 2 && prev[prev.length - 2].isLetter() && line.firstOrNull()?.isLowerCase() == true) {
                        builder.deleteCharAt(builder.length - 1)
                        builder.append(line)
                    } else {
                        builder.append(" ").append(line)
                    }
                    joinedCount++
                }
            }
            builder.toString()
        }
        return resultParagraphs.filter { it.isNotBlank() }.joinToString("\n\n") to joinedCount
    }

    private fun polishTypography(text: String): Pair<String, Int> {
        var fixes = 0
        var out = text

        val multiSpaces = MULTI_SPACE_REGEX.findAll(out).count()
        if (multiSpaces > 0) {
            out = MULTI_SPACE_REGEX.replace(out, " ")
            fixes += multiSpaces
        }

        val dashes = DOUBLE_HYPHEN_REGEX.findAll(out).count()
        if (dashes > 0) {
            out = DOUBLE_HYPHEN_REGEX.replace(out, "—")
            fixes += dashes
        }

        val ellipses = TRIPLE_DOT_REGEX.findAll(out).count()
        if (ellipses > 0) {
            out = TRIPLE_DOT_REGEX.replace(out, "…")
            fixes += ellipses
        }

        // Repair missing space after sentence-ending punctuation (sparing URLs, decimals, and common abbreviations)
        val sb = StringBuilder()
        var lastIndex = 0
        for (match in MISSING_SPACE_AFTER_PUNCT.findAll(out)) {
            val start = match.range.first
            val end = match.range.last + 1
            var tokenStart = start
            while (tokenStart > 0 && !out[tokenStart - 1].isWhitespace()) tokenStart--
            val tokenPrefix = out.substring(tokenStart, start + 1)
            val isUrlOrDomain = tokenPrefix.contains("://") || tokenPrefix.contains("www.") || tokenPrefix.endsWith("e.g.", ignoreCase = true) || tokenPrefix.endsWith("i.e.", ignoreCase = true)
            val isAbbr = NON_ABBR_EXCLUSION.any { tokenPrefix.endsWith(it, ignoreCase = true) }
            sb.append(out.substring(lastIndex, start))
            if (!isUrlOrDomain && !isAbbr) {
                sb.append(match.groupValues[1]).append(' ').append(match.groupValues[2])
                fixes++
            } else {
                sb.append(match.value)
            }
            lastIndex = end
        }
        if (lastIndex < out.length) {
            sb.append(out.substring(lastIndex))
        }
        out = sb.toString()

        // Trim trailing whitespace on every line
        val lines = out.lines().map { it.trimEnd() }
        out = lines.joinToString("\n")
        return out to fixes
    }

    private fun removeDuplicateHeading(text: String, chapterTitle: String): Pair<String, Int> {
        val normTitle = normalizeHeading(chapterTitle)
        if (normTitle.isEmpty()) return text to 0
        val paragraphs = text.split(Regex("\\n\\s*\\n+")).toMutableList()
        if (paragraphs.size <= 1) return text to 0
        val firstNorm = normalizeHeading(paragraphs[0])
        if (firstNorm == normTitle || (firstNorm.length <= normTitle.length + 8 && firstNorm.startsWith(normTitle))) {
            paragraphs.removeAt(0)
            return paragraphs.joinToString("\n\n") to 1
        }
        return text to 0
    }

    private fun normalizeHeading(s: String): String =
        s.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

    fun countWords(text: String): Int {
        if (text.isBlank()) return 0
        return text.trim().split(Regex("\\s+")).count { it.isNotBlank() }
    }

    const val DEMO_BROKEN_SAMPLE: String = """*** START OF THE PROJECT GUTENBERG EBOOK DEMO SAMPLE ***
Chapter 1: The Lantern in the Rain

Chapter 1: The Lantern in the Rain

It was a cold${'\u200B'} November evening when Clara discovered the brassâ€”no, copperâ€”lantern resting upon the stone doorstep.She paused beneath the dripping eaves, listening to the distant harbor bell toll across the fog.

"Who left this here?" she whispered.â€œSurely not the watchman.â€

The wind swept down the narrow lane, carrying the scent of salt and
pine.Clara lifted the glass door carefully and struck a match; the tiny
flame trembled for a moment, then bloomed into a warm amber glow that
seemed to push back the shadows far more brightly than any ordinary oil
wick had a right to do...Inside the rim, faint letters had been etched
into the metal--almost invisible unless held at an angle.

[Previous Chapter | Table of Contents | Next Chapter]
*** END OF THE PROJECT GUTENBERG EBOOK DEMO SAMPLE ***"""
}
