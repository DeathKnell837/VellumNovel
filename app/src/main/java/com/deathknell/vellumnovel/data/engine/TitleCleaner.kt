package com.deathknell.vellumnovel.data.engine

/**
 * Takes the name of a website off a book title: "The Quiet Door | SomeNovelSite" becomes
 * "The Quiet Door". It only removes a part that clearly names a site. Subtitles, volume numbers and
 * labels such as "(Web Novel)" stay, because they tell two books apart.
 */
object TitleCleaner {

    /** How sure the separator makes us. A " - " often belongs to a title, a "|" almost never does. */
    private enum class Join { DASH, BAR }

    private val I = RegexOption.IGNORE_CASE
    private const val DOMAIN_TEXT = "(?:https?://)?(?:www\\.)?[a-z0-9-]{2,}(?:\\.[a-z0-9-]{2,})?\\.(?:com|net|org|io|me|co|cc|info|site|xyz|online|app|top|vip|club|live|to)\\b/?"

    private val domain = Regex("(?<![\\w.])$DOMAIN_TEXT", I)
    private val separator = Regex("\\s*[|｜¦]\\s*|\\s+[-–—~•·»]+\\s*|\\s+::\\s*")
    private val endBracket = Regex("\\s*[(\\[{【]([^()\\[\\]{}【】]{2,60})[)\\]}】]\\s*$")
    private val startBracket = Regex("^\\s*[(\\[{【]([^()\\[\\]{}【】]{2,60})[)\\]}】]\\s*")
    private val fromDomain = Regex("\\s+(?:downloaded\\s+)?(?:from|at|on|by)\\s+$DOMAIN_TEXT\\s*$", I)
    private val fileEnding = Regex("\\.(?:epub|fb2|txt|pdf|mobi|azw3)$", I)
    private val fileWord = Regex("^(?:epub|pdf|mobi|azw3|fb2)$", I)
    private val readOnline = Regex("^read\\s+(.+?)\\s+(?:(?:light|web)\\s+)?novels?\\s+online(?:\\s+(?:for\\s+)?free)?$", I)
    private val onlineFree = Regex("\\s+(?:(?:(?:light|web)\\s+)?novels?\\s+(?:read\\s+)?|read\\s+)online\\s+(?:for\\s+)?free$", I)
    private val readPhrase = Regex("^read\\b.*\\b(?:online|for free|free)\\b.*$", I)
    private val siteWord = Regex("^[a-z0-9]*novels?[a-z0-9]*$", I)
    private val realWord = Regex("^(?:light|web|super)?novels?$|^(?:super)?novel(?:ist|la|le|ty|tie|ett|iz|is|la)[a-z]*$", I)
    private val group = Regex("\\b(?:translations?|novels|scans)$", I)
    private val spaces = Regex("\\s+")
    private val notWord = Regex("[^\\p{L}\\p{N}]+")
    private val trailingMarks = Regex("[\\s|｜¦\\-–—~•·»:,]+$")

    private val platforms = setOf(
        "royalroad", "royalroadl", "scribblehub", "webnovel", "wattpad", "inkitt", "wuxiaworld",
        "archiveofourown", "ao3", "fanfictionnet", "goodreads", "honeyfeed", "novelupdates"
    )
    private val siteVocabulary = setOf(
        "read", "light", "web", "novel", "novels", "online", "free", "full", "epub", "pdf", "book", "books",
        "download", "downloads", "updates", "hub", "pub", "world", "library", "best", "for", "the", "all"
    )
    private val strongWords = setOf("online", "free", "download", "downloads", "updates", "read")
    private val weakWords = strongWords + setOf("hub", "pub", "world", "library", "full", "epub", "pdf", "best", "all")

    fun clean(raw: String): String {
        val start = raw.replace(spaces, " ").trim()
        var title = start.replace(fileEnding, "").trim()
        // Each round takes one part off, so "X - Read X Online Free - site.com" needs a few.
        repeat(6) {
            val next = once(title)
            if (next == title) return keepIfReal(title, start)
            title = next
        }
        return keepIfReal(title, start)
    }

    private fun once(title: String): String {
        endBracket.find(title)?.let { m ->
            val inner = m.groupValues[1].trim()
            if (fileWord.matches(inner) || namesSite(inner, Join.BAR)) return tidyEnd(title.substring(0, m.range.first), title)
        }
        startBracket.find(title)?.let { m ->
            if (namesSite(m.groupValues[1].trim(), Join.BAR)) return tidyEnd(title.substring(m.range.last + 1), title)
        }
        separator.findAll(title).lastOrNull()?.let { m ->
            val tail = title.substring(m.range.last + 1).trim()
            val join = if (m.value.any { it in "|｜¦" }) Join.BAR else Join.DASH
            if (m.range.first > 0 && tail.isNotEmpty() && namesSite(tail, join)) {
                return tidyEnd(title.substring(0, m.range.first), title)
            }
        }
        fromDomain.find(title)?.let { return tidyEnd(title.substring(0, it.range.first), title) }
        readOnline.find(title)?.let { return tidyEnd(it.groupValues[1], title) }
        onlineFree.find(title)?.let { return tidyEnd(title.substring(0, it.range.first), title) }
        return title
    }

    private fun namesSite(part: String, join: Join): Boolean {
        val words = part.lowercase().split(notWord).filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > 14) return false
        if (words.size <= 6 && domain.containsMatchIn(part)) return true
        // "WebNovel" is a site, "Web Novel" is a kind of book.
        if (words.joinToString("") in platforms) return part.lowercase().replace(spaces, " ") != "web novel"
        if (words.size == 1) return siteWord.matches(words[0]) && !realWord.matches(words[0])
        if (readPhrase.matches(part)) return true
        val aboutBooks = words.any { it in setOf("novel", "novels", "epub", "book", "books") }
        val marks = if (join == Join.BAR) weakWords else strongWords
        if (aboutBooks && words.all { it in siteVocabulary } && words.any { it in marks }) return true
        return join == Join.BAR && words.size in 2..4 && group.containsMatchIn(part)
    }

    private fun tidyEnd(part: String, whole: String): String {
        val cut = part.replace(trailingMarks, "").trim()
        return if (cut.count { it.isLetterOrDigit() } >= 2) cut else whole
    }

    private fun keepIfReal(title: String, start: String): String =
        if (title.any { it.isLetterOrDigit() }) title else start
}
