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

/** Decides NSFW or not, offline and without Android classes so it can be unit tested. */
object ContentClassifier {
    /** Raise it when the rules change, so books are looked at again. The reader's choices stay. */
    const val RULES_VERSION = 1

    fun classify(input: ContentInput): ContentVerdict {
        // Filled in by the sorting work.
        return ContentVerdict(ContentRating.UNSURE, 0, listOf("Not enough to go on."))
    }
}
