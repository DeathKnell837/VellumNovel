package com.deathknell.vellumnovel.data.engine

/** Turns the subject lines of a book file into short, clean tags. */
object BookTags {
    const val SERIES_PREFIX = "Series: "
    private const val MAX_TAGS = 30
    private const val MAX_LENGTH = 40

    private val splitter = Regex("[,;/|\\\\\\n>]+|\\s+--\\s+")
    /** M/M, F/F and the like are one tag and not two. */
    private val pairing = Regex("(?i)(?<![A-Za-z])([MFX])/([MFX])(?:/([MFX]))?(?![A-Za-z])")
    private val url = Regex("(?i)https?:|www\\.|\\.(?:com|net|org|io|me)\\b")
    private val noLetters = Regex("^[^\\p{L}]*$")
    private val ageMark = Regex("(?i)^r?-?\\s?1[5-9]\\+?$")
    private val dated = Regex("(?i)^(?:last updated?|updated|published|packaged|words|chapters|language)\\b.*\\d.*")
    private val spaces = Regex("\\s+")

    /** Says nothing about what is in the book. */
    private val junk = setOf(
        "local", "epub", "ebook", "ebooks", "e-book", "txt", "fb2", "html", "htm", "md", "pdf", "book", "books",
        "novel", "novels", "general", "unknown", "none", "n a", "other", "null", "undefined", "imported",
        "quicknovel", "neoqn", "tracked", "calibre", "fanficfare", "webtoepub", "web to epub", "lncrawl",
        "lightnovel crawler", "chapters", "english", "en", "default", "tags", "genre", "genres"
    )

    fun isJunk(tag: String): Boolean {
        val t = tag.trim().lowercase()
        if (ageMark.matches(t)) return false
        return t.isEmpty() || t in junk || t.replace('-', ' ') in junk || t.startsWith("provider:") ||
            noLetters.matches(t) || url.containsMatchIn(t) || dated.matches(t)
    }

    fun tidy(raw: List<String>): List<String> {
        val out = linkedMapOf<String, String>()
        for (line in raw) {
            if (line.startsWith(SERIES_PREFIX)) {
                out.putIfAbsent(line.lowercase(), line.replace(',', ' ').replace(spaces, " ").trim())
                continue
            }
            val held = pairing.replace(line) { m -> m.groupValues.drop(1).filter { it.isNotEmpty() }.joinToString("\u0001").uppercase() }
            for (piece in held.split(',', ';').filterNot { url.containsMatchIn(it) }.flatMap { it.split(splitter) }) {
                val tag = piece.replace('\u0001', '/').replace('_', ' ').trim(' ', '.', '#', '"', '\'', '[', ']', '(', ')', ':', '•', '*')
                    .replace(spaces, " ")
                if (tag.length > MAX_LENGTH || isJunk(tag)) continue
                out.putIfAbsent(tag.lowercase(), withCapitals(tag))
            }
        }
        return out.values.take(MAX_TAGS)
    }

    fun csv(raw: List<String>): String = tidy(raw).joinToString(",")

    private fun withCapitals(tag: String): String {
        val shouting = tag.length > 5 && tag.none { it.isLowerCase() }
        return (if (shouting) tag.lowercase() else tag).split(' ').mapIndexed { i, word ->
            if (word.any { it.isUpperCase() } || (i > 0 && word in SMALL_WORDS)) word else word.replaceFirstChar { it.uppercase() }
        }.joinToString(" ")
    }

    private val SMALL_WORDS = setOf("of", "and", "the", "to", "in", "a", "for", "or")
}
