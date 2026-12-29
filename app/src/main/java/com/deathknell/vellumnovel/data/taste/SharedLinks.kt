package com.deathknell.vellumnovel.data.taste

/** Finds the web addresses in a pasted or shared text, as in "Read this! https://example.org/a (so good)". */
object SharedLinks {
    private val link = Regex("(?:https?://|www\\.)[^\\s<>\"\\u201C\\u201D]+", RegexOption.IGNORE_CASE)
    private val bareLink = Regex("^[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.[a-z]{2,}/\\S+$", RegexOption.IGNORE_CASE)

    fun all(text: String): List<String> {
        val found = link.findAll(text).map { clean(it.value) }.filter { it.length > 10 }.toList()
        val whole = text.trim()
        return if (found.isEmpty() && bareLink.matches(whole)) listOf(clean(whole)) else found.distinct()
    }

    /** What is left to search for when a text has no address in it: its first line with words. */
    fun words(text: String): String =
        text.lineSequence().map { it.trim().trim('"', '\u201C', '\u201D') }.firstOrNull { l -> l.any(Char::isLetterOrDigit) }.orEmpty().take(120)

    private fun clean(raw: String): String {
        var t = raw
        while (t.isNotEmpty() && (t.last() in ".,;:!?'*\u2026" || t.last() == ')' && '(' !in t || t.last() == ']' && '[' !in t)) t = t.dropLast(1)
        return if (t.startsWith("http", ignoreCase = true)) t else "https://$t"
    }
}
