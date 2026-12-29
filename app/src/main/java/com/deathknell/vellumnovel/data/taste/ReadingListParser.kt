package com.deathknell.vellumnovel.data.taste

data class ListedTitle(val title: String, val author: String = "")

/** Reads a pasted list of novels, one a line, in the shapes people write them. */
object ReadingListParser {
    private val mark = Regex("^(?:[-*+>\\u2022\\u2023\\u25AA\\u25CF\\u25E6\\u2013\\u2014\\u2713\\u2714\\u2705]+\\s*|\\[[ xX]?]\\s*|#?\\d{1,4}\\s*[.):\\]]\\s+|#\\d{1,4}\\s+)")
    private val score = Regex("[\\s,|:\\u2013\\u2014-]*(?:\\(?\\d{1,2}(?:[.,]\\d+)?\\s*/\\s*(?:5|10|100)\\)?|[\\u2605\\u2606\\u2B50\\uFE0F]+)\\s*$")
    private val quotes = charArrayOf('"', '\u201C', '\u201D', '\u00AB', '\u00BB')
    private val by = Regex("^(.+?)(?:\\s*[,\\u2013\\u2014-])?\\s+by:?\\s+([^,]+)$", RegexOption.IGNORE_CASE)
    private val doneBy = Regex("(?:ed|en|ght|orn|ost|ade)$", RegexOption.IGNORE_CASE)
    private val words = Regex("\\s+")

    fun parse(text: String): List<ListedTitle> = text.lineSequence()
        .mapNotNull(::parseLine)
        .distinctBy { ReadTitleMatcher.keyOf(it.title) }
        .toList()

    fun parseLine(raw: String): ListedTitle? {
        var line = raw.replace('\uFEFF', ' ').replace('\u00A0', ' ').trim()
        val heading = line.startsWith("# ") || line.startsWith("##")
        repeat(3) { line = line.replaceFirst(mark, "").trim() }
        line = line.replace("**", "").replace("__", "").replace(score, "").trim()
        if (heading || line.endsWith(":") || line.length !in 2..160) return null
        if (line.contains("://") || line.none { it.isLetterOrDigit() }) return null

        val (title, author) = cutAuthor(line)
        val clean = title.trim(*quotes).trim().trimEnd(',', ';').trim(*quotes).trim()
        return if (ReadTitleMatcher.keyOf(clean).isEmpty()) null else ListedTitle(clean, author.trim(*quotes).trim())
    }

    /** "Title by Author" loses the author, but "Raised by Wolves" and "Chosen by the Abyss" stay whole. */
    private fun cutAuthor(line: String): Pair<String, String> {
        val m = by.find(line) ?: return line to ""
        // The last "by" is the one before a name.
        val at = line.lastIndexOf(" by ", ignoreCase = true).takeIf { it > 0 } ?: return m.groupValues[1] to m.groupValues[2]
        val title = line.substring(0, at).trimEnd(' ', ',', '-', '\u2013', '\u2014')
        val name = line.substring(at + 4).trim()
        val quoted = title.length > 2 && title.first() in quotes && title.last() in quotes
        val nameWords = name.split(words)
        val looksLikeName = nameWords.size <= 4 && nameWords.first().lowercase() !in setOf("the", "a", "an", "my", "his", "her", "their", "your") &&
            name.first().let { it.isUpperCase() || it.isDigit() || !it.isLetter() || nameWords.size == 1 }
        val lastWord = title.split(words).last()
        val partOfTitle = !quoted && nameWords.size == 1 && (title.split(words).size == 1 || doneBy.containsMatchIn(lastWord)) && !lastWord.endsWith(")") && !lastWord.endsWith("]")
        return if (looksLikeName && !partOfTitle) title to name else line to ""
    }
}
