package com.deathknell.vellumnovel.data.content

import com.deathknell.vellumnovel.data.local.ContentRating

/** What the classifier may look at. Everything here is already on the phone. */
data class ContentInput(
    val title: String,
    val synopsis: String = "",
    val tags: List<String> = emptyList(),
    val chapterTitles: List<String> = emptyList(),
    /** Plain text of the sampled chapters. */
    val passages: List<String> = emptyList(),
    /** The online source's own mature flag, when it has one. */
    val sourceSaysMature: Boolean? = null
)

data class ContentVerdict(
    val rating: ContentRating,
    /** 0..100, how sure the app is. */
    val confidence: Int,
    /** Short plain sentences the reader sees, strongest first. They never quote the book. */
    val reasons: List<String>
)

/**
 * Decides NSFW or not, offline and without Android classes so it can be unit tested.
 *
 * NSFW means explicit sex scenes, or a book that is offered as adult. Violence, swearing, kissing,
 * romance, a scene that fades out, or a harem are not NSFW.
 */
object ContentClassifier {
    /** Raise it when the rules change, so books are looked at again. The reader's choices stay. */
    const val RULES_VERSION = 1

    fun classify(input: ContentInput): ContentVerdict {
        val tally = ContentTally(maxOf(input.passages.size, input.chapterTitles.size))
        input.passages.forEach(tally::add)
        return classify(input, tally)
    }

    /** [tally] holds what reading the chapters gave. [ContentInput.passages] is not used here. */
    fun classify(input: ContentInput, tally: ContentTally): ContentVerdict {
        if (input.sourceSaysMature == true) return ContentVerdict(ContentRating.NSFW, 95, listOf(SITE_MATURE))
        val label = labels(input)
        val text = text(tally)

        // A clear scene in the text or a clear label is enough. Together they are surer.
        if (text.rating == ContentRating.NSFW) {
            val sure = if (label.level > 0) minOf(99, text.confidence + 5 * label.level) else text.confidence
            return ContentVerdict(ContentRating.NSFW, sure, (text.reasons + label.reasons).take(3))
        }
        if (label.level == STRONG) {
            val sure = when {
                text.rating == ContentRating.UNSURE && tally.weight + tally.soft > 0 -> 90
                text.rating == ContentRating.SAFE -> 70
                else -> 85
            }
            val also = if (text.rating == ContentRating.SAFE) listOf("The chapters themselves look clean.") else emptyList()
            return ContentVerdict(ContentRating.NSFW, sure, (label.reasons + also).take(3))
        }
        if (text.rating == ContentRating.UNSURE && tally.weight + tally.soft > 0) {
            if (label.level == MEDIUM) return ContentVerdict(ContentRating.NSFW, 65, (label.reasons + text.reasons).take(3))
            return text
        }
        if (text.rating == ContentRating.SAFE) {
            if (label.denies) return ContentVerdict(ContentRating.SAFE, minOf(98, text.confidence + 5), (text.reasons + label.reasons).take(3))
            if (label.level == MEDIUM) {
                return if (tally.weight > 0f || tally.soft >= 2) ContentVerdict(ContentRating.UNSURE, 50, (label.reasons + "The chapters are suggestive but not plainly explicit.").take(3))
                else ContentVerdict(ContentRating.SAFE, minOf(75, text.confidence), (text.reasons + label.reasons).take(3))
            }
            return text
        }

        // No text to judge by: other language, too short, or not saved on the phone.
        if (label.level == MEDIUM) return ContentVerdict(ContentRating.UNSURE, 45, (label.reasons + text.reasons).take(3))
        if (label.denies) return ContentVerdict(ContentRating.SAFE, 65, label.reasons)
        if (tally.read == 0) {
            val real = realTags(input.tags)
            if (input.sourceSaysMature == false) return ContentVerdict(ContentRating.SAFE, 80, listOf(SITE_NOT_MATURE))
            if (real.size >= 3) return ContentVerdict(ContentRating.SAFE, 60, listOf("Nothing in its tags or description points to adult content."))
        }
        return text
    }

    private fun text(t: ContentTally): ContentVerdict {
        val x = t.explicitChapters
        return when {
            t.explicit >= 4 || t.explicit >= 2 && t.share >= 0.005f || t.weight >= 2f && t.share >= 0.02f -> ContentVerdict(
                ContentRating.NSFW,
                (78 + x * 3 + (t.share * 100).toInt()).coerceIn(75, 98),
                listOf(
                    when {
                        x >= 2 -> "Explicit scenes in ${if (t.readAll) "$x" else "at least $x"} of ${t.totalChapters} chapters."
                        t.explicit >= 2 -> "It has several explicit scenes."
                        else -> "Several short explicit scenes."
                    }
                )
            )
            // One scene decides a short book, but not a long one, and not while most of it is unread.
            t.explicit == 1 && t.share >= 0.04f && t.readAll ->
                ContentVerdict(ContentRating.NSFW, 68, listOf(if (t.totalChapters > 1) "One chapter has an explicit scene." else "It has an explicit scene."))
            t.explicit >= 1 -> ContentVerdict(
                ContentRating.UNSURE, 50,
                listOf(if (x >= 2) "Only $x of ${t.totalChapters} chapters look explicit." else "Only one of ${t.totalChapters} chapters looks explicit.")
            )
            t.brief >= 2 && t.brief >= t.parts * 0.01f -> ContentVerdict(ContentRating.UNSURE, 45, listOf("A few lines look explicit, the rest does not."))
            t.soft >= 4 && t.soft >= t.parts * 0.08f -> ContentVerdict(ContentRating.UNSURE, 40, listOf("Many chapters are suggestive, none is plainly explicit."))
            t.otherLanguage -> ContentVerdict(ContentRating.UNSURE, 0, listOf("It is not in English, so the app cannot judge the text."))
            t.read == 0 -> ContentVerdict(ContentRating.UNSURE, 0, listOf("None of its text is on this phone yet."))
            t.tooLittle -> ContentVerdict(ContentRating.UNSURE, 0, listOf("There is too little text to judge."))
            else -> {
                val seen = if (t.totalChapters == 0) 1f else t.read.toFloat() / t.totalChapters
                val sure = (70 + 27 * seen - t.brief * 12 - t.soft * 40f / t.parts).toInt().coerceIn(55, 97)
                val what = when {
                    !t.readAll -> "No explicit scenes so far, ${t.read} of ${t.totalChapters} chapters checked."
                    t.totalChapters == 1 -> "No explicit scenes found."
                    else -> "No explicit scenes in any of its ${t.totalChapters} chapters."
                }
                ContentVerdict(ContentRating.SAFE, sure, listOf(what))
            }
        }
    }

    private const val STRONG = 2
    private const val MEDIUM = 1
    const val SITE_MATURE = "The site marks it as mature."
    const val SITE_NOT_MATURE = "The site does not mark it as mature."

    private class Labels(val level: Int, val denies: Boolean, val reasons: List<String>)

    /** What the book says about itself: tags, description, name and chapter names. */
    private fun labels(input: ContentInput): Labels {
        val strong = ArrayList<String>()
        val medium = ArrayList<String>()

        val tags = realTags(input.tags + tagsInside(input.synopsis))
        if (tags.any { it in ContentTerms.adultTags }) strong += "Its tags say it is for adults."
        else if (tags.any { it in ContentTerms.matureTags }) medium += "Its tags hint at mature content."

        val marked = input.chapterTitles.count(::isMarked)
        if (marked > 0) strong += if (marked == 1) "One chapter name is marked as adult." else "$marked chapter names are marked as adult."

        val about = input.synopsis.take(6000)
        var denies = false
        var said = false
        for (m in ADULT_WORDS.findAll(about)) {
            if (DENIAL.containsMatchIn(about.substring(maxOf(0, m.range.first - 40), m.range.first))) denies = true else said = true
        }
        if (said) strong += "Its description says it has adult content."
        else if (!denies && (SEXUAL_WORDS.containsMatchIn(about))) medium += "Its description is suggestive."

        if (ADULT_WORDS.containsMatchIn(input.title)) strong += "Its name says it is for adults."
        else if (SEXUAL_WORDS.containsMatchIn(input.title)) medium += "Its name is suggestive."

        val level = if (strong.isNotEmpty()) STRONG else if (medium.isNotEmpty()) MEDIUM else 0
        if (level == 0 && denies) return Labels(0, true, listOf("Its description says it has no adult content."))
        return Labels(level, false, strong + medium)
    }

    /** True for a chapter whose own name says it is adult. */
    fun isMarked(chapterTitle: String): Boolean =
        CHAPTER_MARK.containsMatchIn(chapterTitle) && !CHAPTER_UNMARK.containsMatchIn(chapterTitle)

    internal fun realTags(tags: List<String>): List<String> =
        tags.map { it.lowercase().replace(NOT_WORD, " ").trim() }.filter { it.isNotEmpty() && it !in ContentTerms.emptyTags }.distinct()

    /** Imported books have no tags of their own, but the description often lists them. */
    private fun tagsInside(synopsis: String): List<String> =
        TAG_LINE.findAll(synopsis.take(6000)).flatMap { it.groupValues[1].split(',', '|', '/', ';', '\u2022') }.map { it.trim() }.filter { it.length in 2..30 }.toList()

    private val I = RegexOption.IGNORE_CASE
    private val NOT_WORD = Regex("[^a-z0-9]+")
    private val TAG_LINE = Regex("(?:genres?|tags?|categories|category|warnings?)\\s*[:\\-]\\s*([^\\n]{2,400})", I)
    private val ADULT_WORDS = Regex(
        "\\br-?\\s?18\\b|(?<![\\d.,])18\\s?\\+(?!\\s?\\d)|\\bnsfw\\b|\\bsmut(?:ty)?\\b|\\berotica?\\b|\\bhentai\\b|\\bporn\\w*|\\bpwp\\b|\\bxxx\\b|" +
            "\\blemons\\b|\\blemon (?:scenes?|chapters?|content)\\b|\\badults[- ]only\\b|\\badult (?:content|scenes?|themes?|readers|audiences?|novel|fiction)\\b|" +
            "\\bexplicit(?:ly)? (?:sex\\w*|scenes?|content|adult)\\b|\\b(?:sex|bed|sexual) scenes?\\b|\\bsexual(?:ly explicit)? content\\b|\\bsexually explicit\\b",
        I
    )
    private val SEXUAL_WORDS = Regex(
        "\\bs[e*]x(?:ual(?:ly)?|y)?\\b|\\blewd\\w*|\\bmilfs?\\b|\\bnetorare\\b|\\bntr\\b|\\bfuta(?:nari)?\\b|\\bbdsm\\b|\\bsluts?\\b|\\bpervert(?:ed|s)?\\b|" +
            "\\bseduc(?:e|es|ing|tress)\\b|\\baphrodisiac\\b|\\bbrothel\\b|\\bincubus\\b|\\bmature (?:content|themes?|scenes?|readers|audiences?)\\b|\\bcuck\\w*|\\bincest\\w*",
        I
    )
    private val DENIAL = Regex("\\b(?:no|not|non|without|zero|never|isn'?t|don'?t|doesn'?t|won'?t|free of|free from|minus)\\b[^.!?\\n]{0,30}$", I)
    private val CHAPTER_MARK = Regex(
        "\\br-?\\s?18\\b|\\bnsfw\\b|\\bsmut(?:ty)?\\b|\\blemon (?:scene|chapter)|[\\[(*]\\s*(?:18\\s?\\+|lemon|mature|explicit|adult|sex|lewd|h-scene)[^\\])]{0,20}[\\])*]|\\b18\\s?\\+ (?:chapter|scene|content)|\\bsex scene",
        I
    )
    private val CHAPTER_UNMARK = Regex("\\b(?:no|non|not|without)\\b[^a-z]{0,2}(?:r-?\\s?18|nsfw|smut|18|lemon)", I)
}
