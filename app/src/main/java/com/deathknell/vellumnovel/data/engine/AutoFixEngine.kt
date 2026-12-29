package com.deathknell.vellumnovel.data.engine

import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity

data class AutoFixReport(
    val mojibakeFixed: Int = 0,
    val boilerplateStripped: Int = 0,
    val hardWrapsJoined: Int = 0,
    val typographyFixes: Int = 0,
    val duplicateHeadersRemoved: Int = 0,
    val customRuleMatches: Int = 0,
    val htmlTagsCleaned: Int = 0
) {
    /** What the reader would notice. Taking the text out of its page is not a fix. */
    val totalFixes: Int
        get() = mojibakeFixed + boilerplateStripped + hardWrapsJoined +
            typographyFixes + duplicateHeadersRemoved + customRuleMatches

    fun summaryLine(): String {
        fun part(n: Int, one: String, many: String) = if (n > 0) "$n ${if (n == 1) one else many}" else null
        val parts = listOfNotNull(
            part(mojibakeFixed, "broken character", "broken characters"),
            part(boilerplateStripped, "website line", "website lines"),
            part(hardWrapsJoined, "broken line", "broken lines"),
            part(typographyFixes, "space or punctuation mark", "spaces and punctuation marks"),
            part(duplicateHeadersRemoved, "repeated title", "repeated titles"),
            part(customRuleMatches, "swapped word", "swapped words")
        )
        return if (parts.isEmpty()) "Nothing to fix here" else "Fixed ${parts.joinToString(", ")}"
    }
}

data class AutoFixResult(
    val cleanedText: String,
    val report: AutoFixReport,
    val wordCount: Int
)

/**
 * Cleans a chapter for reading. It runs each time a chapter opens, so every step first checks
 * cheaply whether it has anything to do. It would rather leave a flaw than touch the story.
 */
object AutoFixEngine {
    private val BLANK_LINES = Regex("\\n[ \\t]*\\n[ \\t\\n]*")

    fun cleanChapter(
        rawText: String,
        chapterTitle: String = "",
        config: AutoFixConfig = AutoFixConfig(),
        rules: List<ReplaceRuleEntity> = emptyList()
    ): AutoFixResult {
        if (rawText.isBlank()) return AutoFixResult("", AutoFixReport(), 0)

        val (plain, wasPage) = ChapterHtml.toPlain(rawText)
        var text = sameLineEnds(plain)
        if (!config.autoFixEnabled) {
            text = text.replace('\u00A0', ' ').trim()
            return AutoFixResult(text, AutoFixReport(), countWords(text))
        }

        var letters = 0
        var siteLines = 0
        var joined = 0
        var marks = 0
        var titles = 0
        var swaps = 0

        if (config.fixMojibake) BrokenLetters.fix(text).let { (t, n) -> text = t; letters = n }
        text = text.replace('\u00A0', ' ')
        if (config.stripBoilerplate) SiteLines.remove(text).let { (t, n) -> text = t; siteLines = n }
        if (config.removeDuplicateTitle && chapterTitle.isNotBlank()) {
            RepeatedTitle.remove(text, chapterTitle).let { (t, n) -> text = t; titles = n }
        }
        if (config.unwrapHardLines) ParagraphBuilder.rebuild(text).let { (t, n) -> text = t; joined = n }
        if (config.polishTypography) Punctuation.tidy(text).let { (t, n) -> text = t; marks = n }
        if (config.applyReplaceRules && rules.isNotEmpty()) WordSwaps.apply(text, rules).let { (t, n) -> text = t; swaps = n }

        text = BLANK_LINES.replace(text, "\n\n").trim()
        val report = AutoFixReport(
            mojibakeFixed = letters,
            boilerplateStripped = siteLines,
            hardWrapsJoined = joined,
            typographyFixes = marks,
            duplicateHeadersRemoved = titles,
            customRuleMatches = swaps,
            htmlTagsCleaned = if (wasPage) 1 else 0
        )
        return AutoFixResult(text, report, countWords(text))
    }

    fun extractHtmlToText(html: String): String = ChapterHtml.extract(html).replace('\u00A0', ' ')

    private fun sameLineEnds(s: String): String =
        if (s.none { it == '\r' || it == '\u2028' || it == '\u2029' || it == '\u000B' || it == '\u000C' }) s
        else s.replace("\r\n", "\n").replace('\r', '\n').replace('\u2028', '\n').replace("\u2029", "\n\n")
            .replace('\u000B', '\n').replace('\u000C', '\n')

    fun countWords(text: String): Int {
        var count = 0
        var inWord = false
        for (c in text) {
            val space = c.isWhitespace()
            if (!space && !inWord) count++
            inWord = !space
        }
        return count
    }

    /** Made-up text with one of every flaw, for the Text fixes page. */
    const val DEMO_BROKEN_SAMPLE: String = "Chapter 7: The Lantern\n\n" +
        "Read the latest chapters at example.com\n\n" +
        "Itâ€™s raining again,  thought Clara.She lifted the lantern and\n" +
        "looked down the empty lane...\n\n" +
        "[Lantern Oil: 40%]\n\n" +
        "Next Chapter"
    const val DEMO_BROKEN_TITLE: String = "Chapter 7: The Lantern"
}

/** The app shows the chapter title itself, so the same title at the start of the text goes. */
internal object RepeatedTitle {
    private val NUMBERED = Regex("^(?:(?:volume|vol|book|arc|part)\\s*\\d+\\s+)?(?:chapter|chap|ch|episode|ep)?\\s*(\\d{1,5})\\b\\s*(.*)$")

    private class Heading(s: String) {
        val norm: String = normalize(s)
        private val numbered = NUMBERED.find(norm)
        val number: String? = numbered?.groupValues?.get(1)?.trimStart('0')
        val name: String = numbered?.groupValues?.get(2) ?: norm
        val endsLikeSentence: Boolean = s.trimEnd().lastOrNull()?.let { it in SENTENCE_END } ?: false
    }

    private const val SENTENCE_END = ".!?…\"”,;"

    private fun normalize(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            if (c.isLetterOrDigit()) sb.append(c.lowercaseChar())
            else if (c != '\'' && c != '’' && sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
        }
        return sb.toString().trimEnd()
    }

    fun remove(text: String, chapterTitle: String): Pair<String, Int> {
        val title = Heading(chapterTitle)
        if (title.norm.isEmpty()) return text to 0
        var at = 0
        var removed = 0
        var numberGone = false
        while (removed < 4) {
            while (at < text.length && text[at].isWhitespace()) at++
            var end = text.indexOf('\n', at)
            if (end < 0 || at >= text.length) break // never the last line: a chapter is not empty
            val line = text.substring(at, end)
            if (line.length > chapterTitle.length + 24) break
            val head = Heading(line)
            val sameNumber = head.number != null && head.number == title.number
            val same = when {
                head.norm.isEmpty() -> false
                head.norm == title.norm -> title.number != null || !head.endsLikeSentence || line.trim() == chapterTitle.trim() && !line.trim().endsWith('"')
                sameNumber -> head.name.isEmpty() || head.name == title.name
                head.number == null && head.name == title.name -> numberGone || !head.endsLikeSentence
                else -> false
            }
            if (!same) break
            if (sameNumber) numberGone = true
            at = end
            removed++
        }
        return if (removed == 0) text to 0 else text.substring(at).trimStart() to removed
    }
}

/** Spaces and punctuation. Boxes and scene breaks are left as they are. */
internal object Punctuation {
    private val SPACES = Regex("[ \\t\\u2000-\\u200A\\u202F\\u3000]{2,}")
    private val DASHES = Regex("(?<!-)--(?!-)")
    private val DOTS = Regex("\\.{3,}|\\.(?: \\.){2,}")
    private val DOUBLE_SINGLE = Regex("(?<!')''(?!')")
    private val TICK = Regex("(?<=\\p{L})[`\u00B4](?=\\p{L})")
    private val SPACE_BEFORE = Regex("(?<=[\\p{L}\\p{N}]) +(?=[,;!?](?:\\s|[\"”’]|$))")
    private val GLUED_SENTENCE = Regex("([.!?])(\\p{Lu}[\\p{Ll}’']|(?<=\\p{Ll}[.!?])I\\b)")
    private val GLUED_COMMA = Regex("(?<=\\p{Ll}),(?=\\p{L}\\p{Ll})")
    private val GLUED_OPENING = Regex("(?<=[.!?,…])(?=“\\p{L})")
    private val GLUED_CLOSING = Regex("(?<=[.!?,…]”)(?=\\p{L})")
    private val GLUED_STRAIGHT = Regex("(?<=[.!?,…])\"(?=\\p{L})")
    private val WIDE = mapOf('，' to ", ", '。' to ". ", '！' to "! ", '？' to "? ", '：' to ": ", '；' to "; ")
    private val SHORT_FORMS = setOf(
        "mr.", "mrs.", "ms.", "dr.", "prof.", "st.", "sr.", "jr.", "ph.", "ph.d.", "u.s.", "u.k.", "e.g.", "i.e.", "lv.", "lvl.", "no.",
        "ch.", "vol.", "ep.", "hp.", "mp.", "mt.", "vs.", "etc.", "capt.", "sgt.", "lt.", "gen.", "col."
    )

    fun tidy(text: String): Pair<String, Int> {
        var fixes = 0
        var inBox = false
        val lines = text.split('\n').map { raw ->
            val line = raw.trimEnd()
            val wasInBox = inBox
            inBox = line.isNotEmpty() && (wasInBox || line[0] == '[' || line[0] == '【') && ']' !in line && '】' !in line
            if (line.isEmpty() || wasInBox || ParagraphBuilder.isSceneBreak(line) || ParagraphBuilder.isBoxLine(line)) return@map line
            val (fixed, n) = tidyLine(line)
            fixes += n
            fixed
        }
        return lines.joinToString("\n") to fixes
    }

    private fun tidyLine(line: String): Pair<String, Int> {
        var s = line
        var n = 0
        fun swap(r: Regex, with: String) {
            s = r.replace(s) { n++; with }
        }
        if (s.any { it in WIDE }) s = plainMarks(s).also { if (it != s) n++ }
        if (s.contains("  ") || s.any { it == '\t' || it == '\u3000' || it in '\u2000'..'\u200A' }) swap(SPACES, " ")
        if (s.contains("--")) swap(DASHES, "—")
        if (s.contains("...") || s.contains(". .")) swap(DOTS, "…")
        if (s.contains("''")) swap(DOUBLE_SINGLE, "\"")
        if (s.indexOf('`') >= 0 || s.indexOf('\u00B4') >= 0) swap(TICK, "’")
        if (s.contains(" ,") || s.contains(" ;") || s.contains(" !") || s.contains(" ?")) swap(SPACE_BEFORE, "")
        if (hasGluedMark(s)) {
            s = GLUED_SENTENCE.replace(s) { m ->
                if (leaveGlued(s, m.range.first)) m.value else {
                    n++
                    "${m.groupValues[1]} ${m.groupValues[2]}"
                }
            }
            s = GLUED_COMMA.replace(s) { m ->
                if (inAddress(s, m.range.first)) "," else {
                    n++
                    ", "
                }
            }
            if (s.indexOf('“') >= 0) swap(GLUED_OPENING, " ")
            if (s.indexOf('”') >= 0) swap(GLUED_CLOSING, " ")
            if (s.indexOf('"') >= 0 && s.count { it == '"' } % 2 == 0) {
                s = GLUED_STRAIGHT.replace(s) { m ->
                    n++
                    val opens = s.substring(0, m.range.first).count { it == '"' } % 2 == 0
                    if (opens) " \"" else "\" "
                }
            }
        }
        return s to n
    }

    private fun hasGluedMark(s: String): Boolean {
        for (i in 0 until s.length - 1) {
            if (s[i] in ".!?,…" && (s[i + 1].isLetter() || s[i + 1] in "\"“”")) return true
        }
        return false
    }

    /** The word around [at], from the space before it to the space after it. */
    private fun wordAround(s: String, at: Int): String {
        val from = s.lastIndexOf(' ', at) + 1
        val to = s.indexOf(' ', at).let { if (it < 0) s.length else it }
        return s.substring(from, to)
    }

    private fun inAddress(s: String, at: Int): Boolean {
        val word = wordAround(s, at)
        return "://" in word || "www." in word || '@' in word || '/' in word || '_' in word
    }

    private fun leaveGlued(s: String, mark: Int): Boolean {
        if (inAddress(s, mark)) return true
        if (s[mark] != '.') return false
        val from = s.lastIndexOf(' ', mark) + 1
        val before = s.substring(from, mark + 1).trimStart('"', '“', '\'', '‘', '(', '[').lowercase()
        if (SHORT_FORMS.any { before == it || before.endsWith("—$it") }) return true
        val after = s.substring(mark + 1).takeWhile { it.isLetter() }.lowercase()
        return after == "com" || after == "net" || after == "org"
    }

    /** Wide Chinese marks right after plain letters become normal ones. */
    private fun plainMarks(s: String): String {
        val sb = StringBuilder(s.length + 8)
        for (i in s.indices) {
            val plain = WIDE[s[i]]
            val prev = sb.lastOrNull()
            if (plain == null || prev == null || prev.code >= 0x2E80) sb.append(s[i])
            else if (i == s.lastIndex || s[i + 1] in " \"”’)]" || s[i + 1] in WIDE) sb.append(plain[0])
            else sb.append(plain)
        }
        return sb.toString()
    }
}
