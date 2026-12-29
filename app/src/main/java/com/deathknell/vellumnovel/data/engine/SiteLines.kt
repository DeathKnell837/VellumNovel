package com.deathknell.vellumnovel.data.engine

import java.text.Normalizer

/**
 * Finds lines that came from a website and not from the story: page links, "read more at" lines and
 * translator credits. When a line could be story, it stays.
 */
internal object SiteLines {
    private const val TOP_LINES = 6
    private const val BOTTOM_LINES = 8
    private const val LONGEST = 260

    private val BOOK_START = Regex("\\*{2,}\\s*START OF (THE|THIS) PROJECT GUTENBERG EBOOK[^\\n]*?\\*{2,}", RegexOption.IGNORE_CASE)
    private val BOOK_END = Regex("\\*{2,}\\s*END OF (THE|THIS) PROJECT GUTENBERG EBOOK[^\\n]*?\\*{2,}", RegexOption.IGNORE_CASE)

    private val PAGE_LINKS = Regex(
        "(?:prev(?:ious)?(?:chapter)?|next(?:chapter)?|tableofcontents|toc|index|home|contents|chapterlist|bookmark|reportchapter|reporterror){2,8}"
    )
    private val LONE_LINKS = setOf(
        "nextchapter", "previouschapter", "prevchapter", "tableofcontents", "chapterlist", "reportchapter", "backtotop", "sharethis"
    )
    private val ALWAYS_ADS = setOf("advertisement", "advertisements", "sponsoredcontent", "removeads")

    private val AD_OPENING = Regex(
        "^\\W*(?:please|kindly|for|if you|to (?:read|get|continue)|read|visit|check|find|search|get|continue|follow|support|enjoy|discover|" +
            "explore|experience|stay|join|go to|bookmark|you(?:'re| are| can)|the source|source|this (?:chapter|content|novel|story)|the (?:latest|most|newest)|" +
            "all (?:the )?(?:latest|chapters)|latest|new|updated?|updates|uploaded|published|posted|translated|translation|brought to you|chapters?|" +
            "more|thank you for reading|content|original|hosted|access|download)\\b"
    )
    private val AD_WORDS = Regex(
        "\\b(?:read|reading|chapters?|novels?|stories|story|updates?|updated|latest|newest|source|official|websites?|sites?|visit|version|content|" +
            "published|uploaded|posted|hosted|translated|translations?|free|faster|experience|errors?|support|releases?|original)\\b"
    )
    private val STORY_WORDS = Regex("\\b(?:he|she|his|her|hers|him|they|them|their|i|my|me|we|our|said|asked|told|replied|himself|herself)\\b")
    private val SHORT_AD = Regex("^\\W*(?:visit|read (?:more )?(?:at|on|from)|source|via|from|updated (?:by|at|on|from)|translated (?:by|at)|follow|more at|credits?(?: to)?)\\W")

    private val WHOLE_LINE_ADS = listOf(
        "if you find any errors\\b.*\\b(?:let us know|report)\\b.*",
        "(?:tips?\\W+)?you can use (?:the )?(?:left|arrow).*\\bkeys?\\b.*\\bchapters?\\W*",
        "(?:tips?\\W+)?(?:use|press) (?:the )?(?:arrow|left|right).{0,40}\\bkeys?\\b.{0,40}\\b(?:chapters?|prev|next)\\b.{0,20}",
        "new (?:novel )?chapters are (?:published|updated|released) (?:on|at)\\b.{0,60}",
        "(?:the )?source of (?:this|the) (?:content|chapter|novel) is\\b.{0,60}",
        "(?:find|read|get|discover|enjoy|follow|explore) (?:the )?(?:latest|newest|authorized|official|current|most up-?to-?date) " +
            "(?:chapters?|novels?|updates?|content|releases)\\b.{0,60}\\b(?:on|at|only)\\b.{0,50}",
        "click here to read.*",
        "produced by .{1,120}distributed proofread.*",
        "transcriber'?s? notes?\\s*:.*",
        "end of (?:the )?project gutenberg.*"
    ).map { Regex("^\\W*(?:$it)$") }

    /** Cheap look before the patterns above, which run on every short line of a chapter. */
    private val AD_HINTS = listOf("chapter", "novel", "content", "errors", "update", "release", "click here", "gutenberg", "produced by", "transcriber")
    private val CREDIT_HINTS = listOf("translat", "edit", "proof", "tled", "quality check", "raw provider")

    private const val ROLE = "translators?|editors?|proof-?readers?|translation|editing|proofreading|quality check(?:er)?|raw provider"
    private const val SMALL_ROLE = "$ROLE|tl|tlc|ed|pr|qc|raws?"
    private val CREDITS = Regex("^\\W*(?:$ROLE)\\s*[:：]\\s*[^:：.?]{1,32}?(?:[\\s,|/;-]+(?:$SMALL_ROLE)\\s*[:：]\\s*[^:：.?]{1,32}?){0,4}\\W*$")
    private val CREDITS_BY = Regex("^\\W*(?:translated|edited|proofread|tled)(?:\\s*(?:and|&|/)\\s*(?:translated|edited|proofread))? by\\b[^.?]{2,60}$")

    private val ENDINGS = setOf(
        "com", "net", "org", "info", "xyz", "site", "online", "club", "top", "vip", "cc", "io", "co", "me", "blog", "app", "link", "live",
        "website", "space", "biz", "us", "pro"
    )
    private val OWN_SUPPORT_PAGES = listOf("patreon", "ko-fi", "kofi", "paypal", "discord")
    private const val QUOTES = "\"“”‘'「『«„"

    /** Removes what does not belong. If that would take a large part of the text, nothing is removed. */
    fun remove(text: String): Pair<String, Int> {
        var body = text
        var count = 0
        if (body.contains("PROJECT GUTENBERG", ignoreCase = true)) {
            BOOK_START.find(body)?.let { m ->
                val rest = body.substring(m.range.last + 1)
                if (rest.isNotBlank()) {
                    body = rest
                    count++
                }
            }
            BOOK_END.find(body)?.let { m ->
                val rest = body.substring(0, m.range.first)
                if (rest.isNotBlank()) {
                    body = rest
                    count++
                }
            }
        }

        val lines = body.split('\n')
        val filled = lines.count { it.isNotBlank() }
        val kept = ArrayList<String>(lines.size)
        var seen = 0
        var removedLetters = 0
        var found = 0
        for (line in lines) {
            if (line.isBlank()) {
                kept += line
                continue
            }
            val fromEnd = filled - seen
            val nearEdge = seen < TOP_LINES || fromEnd <= BOTTOM_LINES
            val atTop = seen < TOP_LINES
            seen++
            if (isSiteLine(line, nearEdge, atTop || fromEnd <= 4)) {
                found++
                removedLetters += line.length
                continue
            }
            val cut = cutAdAtEnd(line)
            if (cut != line) {
                found++
                removedLetters += line.length - cut.length
            }
            kept += cut
        }
        if (found == 0) return body to count
        if (removedLetters * 3 > body.length && removedLetters > 400) return body to count
        return kept.joinToString("\n") to count + found
    }

    fun isSiteLine(line: String, nearEdge: Boolean = true, creditSpot: Boolean = true): Boolean {
        val shown = line.trim()
        if (shown.length !in 3..LONGEST || shown[0] in QUOTES) return false
        val low = plain(shown)
        if (low.length < 110) {
            val letters = low.filter { it in 'a'..'z' }
            if (letters in ALWAYS_ADS) return true
            if (letters.length in 8..80 && (letters.contains("prev") || letters.contains("chapter") || letters.contains("toc") || letters.contains("tableof")) &&
                PAGE_LINKS.matches(letters)
            ) return true
            if (nearEdge && letters in LONE_LINKS) return true
        }
        if (creditSpot && low.length <= 160 && (low.contains(':') || low.contains('：') || low.contains(" by ")) &&
            CREDIT_HINTS.any { it in low } && (CREDITS.matches(low) || CREDITS_BY.matches(low))
        ) return true
        val site = siteName(low)
        if (site == null) {
            if (low.length <= 14 || AD_HINTS.none { it in low }) return false
            // The error notice says "let us know", which would otherwise count as story.
            return WHOLE_LINE_ADS.any { it.matches(low) } && (low.contains("find any errors") || !STORY_WORDS.containsMatchIn(low))
        }
        if (OWN_SUPPORT_PAGES.any { it in low }) return false
        if (nearEdge && low.length - (site.last - site.first) <= 28 && (isOnlyAddress(low, site) || SHORT_AD.containsMatchIn(low))) return true
        return isAd(low) || WHOLE_LINE_ADS.any { it.matches(low) }
    }

    private fun isOnlyAddress(low: String, site: IntRange): Boolean =
        low.substring(0, site.first).none { it.isLetterOrDigit() } && low.indexOf(' ', site.last) < 0

    private fun isAd(low: String): Boolean =
        AD_OPENING.containsMatchIn(low) && !STORY_WORDS.containsMatchIn(low) &&
            AD_WORDS.findAll(low).map { it.value.removeSuffix("s") }.distinct().take(2).count() == 2

    /** "... he said. Read the newest chapters at example.com" keeps only the story part. */
    private fun cutAdAtEnd(line: String): String {
        if (line.length < 40 || line.indexOf('.') < 0) return line
        val tailFrom = maxOf(0, line.length - LONGEST)
        val tail = plain(line.substring(tailFrom))
        if (tail.length != line.length - tailFrom) return line // look-alike letters changed the length, leave it
        val site = siteName(tail) ?: return line
        if (OWN_SUPPORT_PAGES.any { it in tail }) return line
        var start = -1
        for (i in site.first - 1 downTo 1) {
            if (tail[i] == ' ' && tail[i - 1] in ".!?…\"”*)]") {
                start = i + 1
                break
            }
        }
        if (start <= 0 || start + tailFrom < 20) return line
        val ad = tail.substring(start)
        if (ad[0] in QUOTES || !isAd(ad)) return line
        return line.substring(0, tailFrom + start).trimEnd()
    }

    /** Where a web address stands in [low], or null. */
    private fun siteName(low: String): IntRange? {
        for (marker in arrayOf("http://", "https://", "www.")) {
            val at = low.indexOf(marker)
            if (at >= 0) {
                val end = low.indexOf(' ', at).let { if (it < 0) low.length else it }
                return at until end
            }
        }
        var dot = low.indexOf('.')
        while (dot > 0) {
            val spaced = low[dot - 1] == ' ' && low.getOrNull(dot + 1) == ' ' && dot > 1
            val nameEnd = if (spaced) dot - 2 else dot - 1
            val from = if (spaced) dot + 2 else dot + 1
            if (nameEnd >= 0 && low[nameEnd] in 'a'..'z' || nameEnd >= 0 && low[nameEnd] in '0'..'9') {
                var end = from
                while (end < low.length && low[end] in 'a'..'z') end++
                if (end > from && low.substring(from, end) in ENDINGS) {
                    var start = nameEnd
                    while (start > 0 && (low[start - 1] in 'a'..'z' || low[start - 1] in '0'..'9' || low[start - 1] in "-.")) start--
                    if (nameEnd - start >= 2) {
                        while (end < low.length && low[end] != ' ') end++
                        return start until end
                    }
                }
            }
            dot = low.indexOf('.', dot + 1)
        }
        return null
    }

    private const val LOOK_ALIKES = "аеорсухіѕјԁոνһкмтвɡɑοа"
    private const val LOOKS_LIKE = "aeopcyxisjdnvhkmtbgaoa"

    /** Lower case, with the odd letters some sites use to dodge filters turned back into plain ones. */
    private fun plain(s: String): String {
        val low = s.lowercase()
        if (low.all { it.code < 0x250 || it.code in 0x2000..0x20FF }) return low.replace('’', '\'')
        val folded = Normalizer.normalize(low, Normalizer.Form.NFKC).lowercase()
        val sb = StringBuilder(folded.length)
        for (c in folded) {
            val at = LOOK_ALIKES.indexOf(c)
            sb.append(if (at >= 0) LOOKS_LIKE[at] else if (c == '’') '\'' else c)
        }
        return sb.toString()
    }
}
