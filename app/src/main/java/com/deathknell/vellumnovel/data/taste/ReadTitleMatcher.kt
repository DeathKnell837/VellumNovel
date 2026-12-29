package com.deathknell.vellumnovel.data.taste

import java.text.Normalizer

/**
 * Tells whether two titles are the same novel, although every site and file writes them differently.
 * A sequel is another novel: "X", "X 2" and "X: Ragnarok" never match each other.
 */
object ReadTitleMatcher {
    /** "The Devil's Cage [Completed] | Some Site" and "devils cage" give the same key. */
    fun keyOf(title: String): String = keysFor(title).main

    /** The key of the title and of every other name it carries, as in "Name / Other Name" and "Name (Other Name)". */
    fun keysOf(title: String): Set<String> = keysFor(title).all

    private class Keys(val main: String, others: Set<String>) {
        val all: Set<String> = (others + main).filterTo(LinkedHashSet()) { it.isNotEmpty() }
    }

    /** Working a title out takes a dozen patterns, and lists ask for the same ones again and again. */
    private val seen = java.util.concurrent.ConcurrentHashMap<String, Keys>()

    private fun keysFor(title: String): Keys = seen[title] ?: split(title).also {
        if (seen.size > 4000) seen.clear()
        seen[title] = it
    }

    private val fileEnding = Regex("\\.(epub|txt|pdf|fb2|mobi|azw3)$", RegexOption.IGNORE_CASE)
    private val spaces = Regex("\\s+")
    private val bracket = Regex("[(\\[{\\u3010]([^()\\[\\]{}\\u3010\\u3011]*)[)\\]}\\u3011]")
    private val otherName = Regex("\\s+/\\s+|\\s*\\b(?:a\\.?k\\.?a\\.?|also known as)\\s+", RegexOption.IGNORE_CASE)
    private val tailCut = Regex("^(.+?)\\s*(?:[|:\\u2013\\u2014]|\\s-|-\\s)\\s*([^|:\\u2013\\u2014]+)$")
    private val numeral = "\\d{1,2}|i{1,3}|iv|vi{0,3}|ix|x"
    private val sequelWord = "book|volume|vol\\.?|season|part|arc"
    private val sequelTail = Regex("[\\s,:\\u2013\\u2014-]+((?:$sequelWord)\\s*(?:$numeral))$", RegexOption.IGNORE_CASE)
    private val isSequel = Regex(
        "\\b(?:$sequelWord)\\b|^(?:$numeral)$|\\b(?:sequel|prequel|side stor(?:y|ies)|spin-?\\s?off|after ?stor(?:y|ies)|epilogue|extras?|gaiden)\\b",
        RegexOption.IGNORE_CASE
    )
    private val chapterRange = Regex(
        "[\\s,:|\\u2013\\u2014-]*\\b(?:(?:ch(?:apter)?s?|c|vol(?:ume)?s?|books?)\\.?\\s*\\d+(?:\\s*(?:-|\\u2013|~|to)\\s*\\d+)|(?:ch(?:apter)?s?|c)\\.?\\s*\\d+|\\d+\\s*(?:-|\\u2013|~)\\s*\\d{2,}|\\d+\\+?\\s*(?:chapters|chs?))\\s*\\+?\\s*(?:end|completed?|final)?$",
        RegexOption.IGNORE_CASE
    )
    private const val NOISE_WORDS =
        "wn|ln|web ?novel|light ?novel|novel|web ?serial|completed?|ongoing|(?:on )?hiatus|finished|dropped|end|the end|stub(?:bed)?|" +
            "mtl|raws?|eng(?:lish)?|(?:fan |official |eng(?:lish)? )?translat(?:ed|ion)|original|epub|pdf|txt|rewrite|rewritten|remastered|revised|updated|new version|free|(?:19|20)\\d\\d"
    private val noise = Regex("^(?:$NOISE_WORDS)$", RegexOption.IGNORE_CASE)
    private val noiseTail = Regex("(?:\\s*[|:\\u2013\\u2014]\\s*|\\s+-\\s*)(?:$NOISE_WORDS)$", RegexOption.IGNORE_CASE)
    private val kindTail = Regex("\\s+(?:web ?novel|light ?novel|wn|ln)$", RegexOption.IGNORE_CASE)
    private val domain = Regex("^(?:www\\.)?[a-z0-9-]+\\.(?:com|net|org|me|io|co|app|site|xyz|info)$", RegexOption.IGNORE_CASE)
    private val siteWords = setOf(
        "free", "web", "light", "read", "all", "best", "box", "my", "full", "bin", "ping", "hall", "pub", "world", "cave",
        "updates", "online", "hub", "next", "top", "fire", "buddy", "novel", "novels", "for"
    )
    private val knownSites = setOf("royalroad", "scribblehub", "webnovel", "libread", "wuxiaworld", "wattpad", "tapas", "goodreads")
    private val kindWords = setOf(
        "a", "an", "the", "and", "of", "litrpg", "lit", "rpg", "gamelit", "progression", "fantasy", "adventure", "story", "novel",
        "web", "webnovel", "serial", "series", "epic", "cultivation", "isekai", "system", "xianxia", "wuxia", "xuanhuan", "dark", "sci", "fi",
        "scifi", "science", "fiction", "light", "tale", "dungeon", "core", "time", "loop", "horror", "survival", "magic",
        "reincarnation", "regression", "post", "apocalyptic", "apocalypse", "harem", "romance", "slice", "life", "urban",
        "portal", "psychological", "thriller", "space", "opera", "grimdark", "comedy", "academy", "kingdom", "building", "base"
    )
    private val kindMust = setOf("litrpg", "gamelit", "novel", "serial", "story", "webnovel", "progression")
    private val kindEnd = setOf("litrpg", "gamelit", "adventure", "story", "novel", "serial", "fantasy", "romance", "apocalypse", "isekai")
    private val apostrophes = Regex("['\\u2018\\u2019`\\u00B4\\u02BC]")
    private val accents = Regex("\\p{M}+")
    private val notWord = Regex("[^\\p{L}\\p{N}]+")
    private val bookNumber = Regex("\\b(?:book|volume|vol|season|part) ($numeral)$")
    private val lastRoman = Regex("(?<= )(ii|iii|iv|vi|vii|viii|ix)$")
    private val roman = mapOf("i" to 1, "ii" to 2, "iii" to 3, "iv" to 4, "v" to 5, "vi" to 6, "vii" to 7, "viii" to 8, "ix" to 9, "x" to 10)

    private fun split(title: String): Keys {
        val whole = Normalizer.normalize(title, Normalizer.Form.NFKC).trim()
            .replace(fileEnding, "").replace('_', ' ').replace(spaces, " ")
        val others = LinkedHashSet<String>()
        var sequel = ""

        // Brackets hold a note, a part number or another name. Only the part number belongs to the title.
        val bare = bracket.replace(whole) { m ->
            val inside = m.groupValues[1].trim()
            when {
                inside.isEmpty() || noise.matches(inside) || isKind(inside) || chapterRange.matchesWhole(inside) -> Unit
                isSequel.containsMatchIn(inside) -> sequel = " $inside"
                ',' !in inside && inside.count { it == ' ' } in 1..11 && !inside.startsWith("by ", true) -> others += plain(inside)
            }
            " "
        }.replace(spaces, " ").trim(' ', '-', '|', ':', ',')

        val names = bare.split(otherName).map { it.trim() }.filter { it.isNotEmpty() }
        val first = clean(names.firstOrNull().orEmpty(), sequel)
        names.drop(1).map { clean(it, sequel) }.filter { it.length >= 4 }.forEach { others += it }
        val main = first.ifEmpty { others.firstOrNull() ?: plain(whole) }
        others.remove(main)
        return Keys(main, others)
    }

    private fun clean(name: String, sequel: String): String {
        var t = name
        var part = sequel
        while (true) {
            val before = t
            sequelTail.find(t)?.takeIf { it.range.first > 0 }?.let { m ->
                if (part.isEmpty()) part = " " + m.groupValues[1]
                t = t.substring(0, m.range.first)
            }
            t = t.cut(chapterRange).cut(noiseTail).cut(kindTail)
            tailCut.find(t)?.let { m ->
                val end = m.groupValues[2].trim()
                if (isSite(end) || isKind(end)) t = m.groupValues[1]
            }
            t = t.trim().trimEnd('-', '|', ':', ',')
            if (t == before || t.isEmpty()) break
        }
        return plain((t + part).ifBlank { name })
    }

    private fun plain(s: String): String {
        var t = Normalizer.normalize(s, Normalizer.Form.NFKD).replace(apostrophes, "").replace(accents, "")
            .replace("&", " and ").lowercase().replace(notWord, " ").trim()
        val whole = t
        t = bookNumber.replace(t) { m -> numberOf(m.groupValues[1]).let { if (it <= 1) "" else "$it" } }.trim()
        t = lastRoman.replace(t) { m -> "${numberOf(m.value)}" }
        t = t.split(' ').filter { it != "the" }.joinToString(" ").removePrefix("a ").removePrefix("an ").trim()
        return t.ifEmpty { whole }
    }

    private fun numberOf(s: String): Int = s.toIntOrNull() ?: roman[s] ?: 1

    private fun Regex.matchesWhole(s: String): Boolean = find(s)?.let { it.range.first == 0 && it.range.last == s.lastIndex } ?: false

    /** Never cuts the whole title away. */
    private fun String.cut(r: Regex): String = r.find(this)?.takeIf { it.range.first > 0 }?.let { removeRange(it.range) } ?: this

    private fun isSite(s: String): Boolean {
        if (domain.matches(s)) return true
        val words = s.lowercase().split(notWord).filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > 4) return false
        if (words.joinToString("") in knownSites) return true
        if (words.size == 1) return words[0] != "novel" && words[0].contains("novel")
        return words.any { it.contains("novel") } && words.all { it in siteWords || it.contains("novel") }
    }

    /** "A LitRPG Adventure" says what kind of story it is and is not part of its name. */
    private fun isKind(s: String): Boolean {
        val words = s.lowercase().split(notWord).filter { it.isNotEmpty() }
        if (words.isEmpty()) return false
        // "An Endless Tower LitRPG" describes the story, whatever the words in between are.
        if (words.size in 3..8 && (words[0] == "a" || words[0] == "an") && words.last() in kindEnd) return true
        if (!words.all { it in kindWords }) return false
        return words.any { it in kindMust } || (words.size > 1 && (words[0] == "a" || words[0] == "an"))
    }
}
