package com.deathknell.vellumnovel.data.content

import com.deathknell.vellumnovel.data.local.NsfwKindEntity

/** What is known about a book when it is put into categories. */
class KindInput(
    val title: String,
    val synopsis: String,
    val tags: List<String>,
    /** Pieces of the text from all over the book. */
    val pieces: List<String>,
    /** The share of those pieces with an explicit scene, or null when there is no text to judge. */
    val explicitShare: Float?
)

/**
 * Which of the reader's categories fit a book. Works offline and only with the words the reader sees
 * and can change on the category itself, so there is never a hidden rule to wonder about.
 */
object KindFinder {
    fun fits(kind: NsfwKindEntity, book: KindInput): Boolean {
        val share = book.explicitShare
        if (share != null) {
            if (kind.rule == NsfwKindEntity.FEW && share <= FEW_SHARE) return true
            if (kind.rule == NsfwKindEntity.MANY && share >= MANY_SHARE) return true
        }
        return wordsOf(kind.words).any { word -> says(pattern(word), word, book) }
    }

    private fun says(find: Regex, word: String, book: KindInput): Boolean {
        if (book.tags.any { it.length <= LONGEST_TAG && saysYes(find, it) }) return true
        if (saysYes(find, book.title) || saysYes(find, book.synopsis.take(6000))) return true
        // Two letters mean too many things inside a story.
        if (word.count { it.isLetter() } < 4) return false
        var times = 0
        var places = 0
        for (piece in book.pieces) {
            val n = find.findAll(piece).count()
            times += n
            if (n > 0) places++
            if (times >= TIMES_IN_TEXT && places >= PLACES_IN_TEXT) return true
        }
        return false
    }

    /** "Harem" counts, "no harem" does not. */
    private fun saysYes(find: Regex, text: String): Boolean =
        find.findAll(text).any { !DENIAL.containsMatchIn(text.substring(maxOf(0, it.range.first - 24), it.range.first)) }

    /** The words of a category, cleaned up. */
    fun wordsOf(text: String): List<String> =
        text.split(',', ';', '\n').map { it.trim().replace(SPACES, " ").take(LONGEST_WORD).lowercase() }
            .filter { word -> word.any { it.isLetterOrDigit() } }.distinct().take(MOST_WORDS)

    /** Whole words only. Spaces and hyphens are the same, and so are one and many: "vampires" finds "vampire". */
    internal fun pattern(word: String): Regex {
        val stem = if (word.length > 4 && word.endsWith('s') && !word.endsWith("ss")) word.dropLast(1) else word
        val body = stem.split(' ', '-').filter { it.isNotEmpty() }.joinToString("['\u2019]?[\\s-]*") { part ->
            part.map { c -> if (c == '\'' || c == '\u2019') "['\u2019]?" else Regex.escape(c.toString()) }.joinToString("")
        }
        return Regex("(?<![\\p{L}\\p{N}])$body(?:['\u2019]?s|es)?(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
    }

    const val LONGEST_WORD = 40
    const val MOST_WORDS = 30
    const val FEW_SHARE = 0.15f
    const val MANY_SHARE = 0.5f
    private const val LONGEST_TAG = 60
    private const val TIMES_IN_TEXT = 6
    private const val PLACES_IN_TEXT = 3
    private val SPACES = Regex("\\s+")
    private val DENIAL = Regex("\\b(?:no|not|non|without|zero|never|isn['\u2019]?t|anti)\\b(?:\\s+(?:an?|any|the))?[\\s-]*$", RegexOption.IGNORE_CASE)
}
