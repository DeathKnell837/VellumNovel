package com.deathknell.vellumnovel.data.engine

import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity

data class SplitChapter(
    val title: String,
    val rawContent: String
)

object ChapterAutoSplitter {

    private const val MARKER = "(?:chapter|chap\\.?|ch\\.?|episode|book|part|act|volume|vol\\.?|canto|section)"
    private const val ROMAN = "(?=[ivxlcdm])m{0,3}(?:cm|cd|d?c{0,3})(?:xc|xl|l?x{0,3})(?:ix|iv|v?i{0,3})"
    private const val NUMBER_WORD = "(?:one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|" +
        "sixteen|seventeen|eighteen|nineteen|(?:twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety)(?:[- ](?:one|two|three|four|" +
        "five|six|seven|eight|nine))?|hundred|first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth|last|final)"

    // The word after "part" or "book" has to be a number, or "Part of him wanted to run" becomes a chapter.
    private val CHAPTER_HEADING_PATTERNS = listOf(
        Regex("^\\s*(?:$MARKER\\s*[0-9]+|$MARKER\\s+(?:$ROMAN|$NUMBER_WORD))(?![a-z0-9]).*$", RegexOption.IGNORE_CASE),
        Regex("^\\s*第\\s*[0-9零一二三四五六七八九十百千]+\\s*[章话話回].*$"),
        Regex("^\\s*(prologue|epilogue|preface|introduction|foreword|afterword|interlude)\\b.*$", RegexOption.IGNORE_CASE),
        Regex("^\\s*#{1,3}\\s+(.+)$"),
        Regex("^\\s*([IVXLCDM]{1,6})\\.?\\s*$")
    )
    private val SENTENCE_END = Regex("[.,;]\\s*$")

    private val GUTENBERG_START = Regex("\\*{2,}\\s*START OF (THE|THIS) PROJECT GUTENBERG EBOOK.*?\\*{2,}", RegexOption.IGNORE_CASE)
    private val GUTENBERG_END = Regex("\\*{2,}\\s*END OF (THE|THIS) PROJECT GUTENBERG EBOOK.*?\\*{2,}", RegexOption.IGNORE_CASE)

    fun split(rawText: String, fallbackTitle: String = "Chapter 1", maxWordsPerChunk: Int = 3000): List<SplitChapter> {
        var text = rawText.replace("\r\n", "\n").replace('\r', '\n')
        // Strip Gutenberg envelope before splitting so TOC/license doesn't become bogus chapters
        GUTENBERG_START.find(text)?.let { text = text.substring(it.range.last + 1) }
        GUTENBERG_END.find(text)?.let { text = text.substring(0, it.range.first) }
        text = text.trim()
        if (text.isEmpty()) return listOf(SplitChapter(fallbackTitle, ""))

        val lines = text.lines()
        val headingIndices = mutableListOf<Pair<Int, String>>()

        for (i in lines.indices) {
            val line = lines[i].trim()
            if (line.isEmpty() || line.length > 90) continue
            // Require surrounding whitespace or file boundary for standalone Roman numerals to avoid false hits
            val isRomanOnly = CHAPTER_HEADING_PATTERNS.last().matches(line)
            if (isRomanOnly) {
                val prevBlank = i == 0 || lines[i - 1].isBlank()
                val nextBlank = i == lines.lastIndex || lines[i + 1].isBlank()
                if (!prevBlank || !nextBlank) continue
            }
            val matched = CHAPTER_HEADING_PATTERNS.dropLast(1).any { it.matches(line) } || isRomanOnly
            // "Chapter 12 was where he had stopped reading the night before." is a sentence.
            if (matched && !(line.length > 45 && SENTENCE_END.containsMatchIn(line))) {
                val cleanTitle = line.removePrefix("###").removePrefix("##").removePrefix("#").trim()
                // Ignore very close duplicate headings (e.g. from Table of Contents block)
                headingIndices.add(i to cleanTitle)
            }
        }

        // Filter out TOC clusters where multiple headings appear within 2 lines of each other
        val realHeadings = headingIndices.filterIndexed { idx, (lineIdx, _) ->
            val next = headingIndices.getOrNull(idx + 1)?.first
            if (next != null && next - lineIdx <= 2) {
                false
            } else {
                true
            }
        }

        if (realHeadings.size >= 2) {
            val chapters = mutableListOf<SplitChapter>()
            // Text before the first heading is kept unless it is only a line or two.
            val preamble = lines.subList(0, realHeadings.first().first).joinToString("\n").trim()
            if (AutoFixEngine.countWords(preamble) >= 60) {
                chapters.add(SplitChapter("Opening", preamble))
            }
            for (idx in realHeadings.indices) {
                val startLine = realHeadings[idx].first + 1
                val endLine = realHeadings.getOrNull(idx + 1)?.first ?: lines.size
                val body = if (startLine < endLine) lines.subList(startLine, endLine).joinToString("\n").trim() else ""
                if (AutoFixEngine.countWords(body) >= 20) {
                    chapters.add(SplitChapter(realHeadings[idx].second, body))
                }
            }
            if (chapters.isNotEmpty()) return chapters
        }

        // Fallback: if single long text without headings (> 6000 words), split evenly on paragraph boundaries
        val totalWords = AutoFixEngine.countWords(text)
        if (totalWords <= maxWordsPerChunk * 2) {
            return listOf(SplitChapter(fallbackTitle, text))
        }

        val paragraphs = text.split(Regex("\\n\\s*\\n+"))
        val chunks = mutableListOf<SplitChapter>()
        val buffer = mutableListOf<String>()
        var currentWords = 0
        var partNum = 1
        for (p in paragraphs) {
            val w = AutoFixEngine.countWords(p)
            if (currentWords > 0 && currentWords + w > maxWordsPerChunk) {
                chunks.add(SplitChapter("Part $partNum", buffer.joinToString("\n\n")))
                buffer.clear()
                currentWords = 0
                partNum++
            }
            buffer.add(p)
            currentWords += w
        }
        if (buffer.isNotEmpty()) {
            chunks.add(SplitChapter("Part $partNum", buffer.joinToString("\n\n")))
        }
        return chunks
    }

    fun splitAndClean(
        rawText: String,
        fallbackTitle: String = "Chapter 1",
        config: AutoFixConfig = AutoFixConfig(),
        rules: List<ReplaceRuleEntity> = emptyList()
    ): List<Triple<String, String, AutoFixResult>> {
        return split(rawText, fallbackTitle).map { ch ->
            val cleaned = AutoFixEngine.cleanChapter(ch.rawContent, ch.title, config, rules)
            Triple(ch.title, ch.rawContent, cleaned)
        }
    }
}
