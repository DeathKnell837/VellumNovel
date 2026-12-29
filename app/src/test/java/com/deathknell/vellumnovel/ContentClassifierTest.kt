package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.content.BookLook
import com.deathknell.vellumnovel.data.content.ChapterOrder
import com.deathknell.vellumnovel.data.content.ChapterScanner
import com.deathknell.vellumnovel.data.content.ContentClassifier
import com.deathknell.vellumnovel.data.content.ContentInput
import com.deathknell.vellumnovel.data.content.ContentTally
import com.deathknell.vellumnovel.data.local.ContentRating
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The texts here are word counts in plain filler, not scenes. */
class ContentClassifierTest {
    private val filler = ("the rain had stopped and he walked to the old gate with a lamp in his hand but nobody was there " +
        "so she closed the book and it was quiet in the house for a while").split(' ')

    /** [words] of filler with [terms] spread evenly through it. */
    private fun text(words: Int, terms: List<String> = emptyList()): String {
        val out = ArrayList<String>(words + terms.size)
        val gap = if (terms.isEmpty()) words + 1 else maxOf(1, words / terms.size)
        var next = 0
        for (i in 0 until words) {
            out += filler[i % filler.size]
            if (i % gap == gap - 1 && next < terms.size) out += terms[next++]
        }
        return out.joinToString(" ")
    }

    private val clinicalWords = listOf("orgasm", "naked", "penis", "aroused", "vagina", "thighs", "masturbated", "intercourse")
    private val clean = text(900)
    private val explicit = text(900, List(72) { clinicalWords[it % clinicalWords.size] })

    private fun book(chapters: Int, hot: Set<Int>) = List(chapters) { if (it in hot) explicit else clean }
    private fun rate(passages: List<String>, title: String = "A Book", tags: List<String> = emptyList(), synopsis: String = "", names: List<String> = emptyList()) =
        ContentClassifier.classify(ContentInput(title, synopsis, tags, names, passages))

    @Test fun cleanBookIsSafe() {
        val v = rate(book(30, emptySet()))
        assertEquals(ContentRating.SAFE, v.rating)
        assertTrue(v.confidence >= 90)
        assertEquals("No explicit scenes in any of its 30 chapters.", v.reasons.first())
    }

    @Test fun severalExplicitChaptersAreNsfw() {
        val v = rate(book(100, setOf(10, 40, 60, 90)))
        assertEquals(ContentRating.NSFW, v.rating)
        assertEquals("Explicit scenes in 4 of 100 chapters.", v.reasons.first())
    }

    @Test fun oneSceneInALongBookIsOnlyUnsure() {
        assertEquals(ContentRating.UNSURE, rate(book(1500, setOf(700))).rating)
        assertEquals(ContentRating.UNSURE, rate(book(1500, setOf(300, 700, 1100))).rating)
        assertEquals(ContentRating.UNSURE, rate(book(100, setOf(50))).rating)
    }

    @Test fun aSceneDecidesAShortStory() = assertEquals(ContentRating.NSFW, rate(book(3, setOf(1))).rating)

    @Test fun oneHitInAnUnfinishedLookIsNotAnAnswer() {
        val t = ContentTally(1500)
        repeat(20) { t.add(if (it == 7) explicit else clean) }
        assertFalse(t.quiet)
        assertEquals(ContentRating.UNSURE, ContentClassifier.classify(ContentInput("A Book"), t).rating)
    }

    @Test fun adultTagsCountAndMatureOnesOnlyHint() {
        assertEquals(ContentRating.NSFW, rate(emptyList(), tags = listOf("Fantasy", "Smut")).rating)
        assertEquals(ContentRating.NSFW, rate(emptyList(), tags = listOf("Adult")).rating)
        assertEquals(ContentRating.UNSURE, rate(emptyList(), tags = listOf("Fantasy", "Mature")).rating)
        assertEquals(ContentRating.SAFE, rate(book(30, emptySet()), tags = listOf("Fantasy", "Mature", "Gore")).rating)
        assertEquals(ContentRating.SAFE, rate(book(30, emptySet()), tags = listOf("Harem", "Romance", "Violence")).rating)
    }

    @Test fun titlesAndDescriptions() {
        val c = book(30, emptySet())
        assertEquals(ContentRating.NSFW, rate(c, title = "Some Book [R-18]").rating)
        assertEquals(ContentRating.NSFW, rate(c, synopsis = "Contains sexual content. Adults only.").rating)
        assertEquals(ContentRating.SAFE, rate(c, synopsis = "A harem story with no smut and no sexual content.").rating)
        assertEquals(ContentRating.SAFE, rate(c, title = "Level 18: The Tower", synopsis = "He is 18 and has 180+ skills.").rating)
        assertEquals(ContentRating.NSFW, rate(c, names = listOf("Chapter 1", "Chapter 2 (R18)")).rating)
        assertFalse(ContentClassifier.isMarked("Chapter 18"))
        assertFalse(ContentClassifier.isMarked("Chapter 5 (non R-18 version)"))
    }

    @Test fun ordinaryMeaningsAreNotExplicit() {
        val s = ChapterScanner()
        val lines = listOf(
            "The cock crowed twice and the hens ran across the yard. The rooster was an old cock with a torn comb.",
            "She swam the breast stroke while he cocked the pistol and pointed the cock of the gun at the wall.",
            "They ate chicken breast by the fire. He beat his breast and swore an oath. The robin had a red breast.",
            "Dick laughed. Dick Turner had known the captain for years, and Dick said so. The dame thrust the sword home.",
            "The shaft of the mine was deep and hard rock lay at the tip. He thrust the spear into the beast and it groaned."
        )
        val f = s.scan(List(20) { lines[it % lines.size] }.joinToString("\n"))
        assertEquals(0, f.explicitBlocks)
    }

    @Test fun medicalTextIsNotExplicit() {
        val doctor = "The surgeon examined the patient. The uterus and the vagina were normal, and the nurse noted the infection. " +
            "The penis showed a lesion, so the doctor ordered treatment. After the birth the midwife checked the breasts and the abdomen. "
        val f = ChapterScanner().scan(doctor.repeat(15))
        assertEquals(0, f.explicitBlocks)
    }

    @Test fun violenceIsNotNsfw() {
        val fight = "Blood ran down his chest as the blade went through flesh and bone. He screamed, and the head rolled across the floor. " +
            "The bastard kicked the body and spat. They killed them all, and the walls dripped red. "
        val v = rate(List(20) { fight.repeat(12) }, tags = listOf("Gore", "Violence", "Horror"))
        assertEquals(ContentRating.SAFE, v.rating)
    }

    @Test fun otherLanguagesAndEmptyBooksAreNotGuessed() {
        val german = "Der Regen hatte aufgehört und er ging mit einer Lampe zum alten Tor, aber niemand war dort zu sehen. "
        assertEquals(0, rate(List(5) { german.repeat(40) }).confidence)
        assertEquals(ContentRating.UNSURE, rate(emptyList()).rating)
        assertEquals(ContentRating.UNSURE, rate(listOf("Too short.")).rating)
    }

    @Test fun theSitesOwnFlagWins() =
        assertEquals(ContentRating.NSFW, ContentClassifier.classify(ContentInput("A Book", passages = listOf(clean), sourceSaysMature = true)).rating)

    @Test fun readingOrderCoversTheWholeBookEvenly() {
        for (n in listOf(1, 2, 7, 41, 300, 1500)) assertEquals((0 until n).toList(), ChapterOrder.of(n).sorted())
        val early = ChapterOrder.of(1500).take(40)
        for (part in 0 until 5) assertTrue(early.count { it / 300 == part } in 6..10)
        assertEquals(listOf(9, 3), ChapterOrder.of(20, first = listOf(9, 3)).take(2))
    }

    private fun look(chapters: List<String>, firstOnly: Boolean, marked: Set<Int> = emptySet()): Pair<ContentTally, Int> {
        var pieces = 0
        val t = runBlocking {
            BookLook.read(chapters.size, chapters.indices.toList(), marked, firstOnly) { c, from ->
                pieces++
                chapters[c].drop(from).take(BookLook.PIECE)
            }
        }
        return t to pieces
    }

    @Test fun aFirstLookReadsOnlySomeChaptersOfACleanBook() {
        val (t, pieces) = look(book(1500, emptySet()), firstOnly = true)
        assertEquals(BookLook.FIRST, t.read)
        assertEquals(BookLook.FIRST, pieces)
        assertEquals(1500, look(book(1500, emptySet()), firstOnly = false).first.read)
    }

    @Test fun aMarkedChapterIsReadFirstAndStartsAFullLook() {
        val (t, _) = look(book(200, setOf(123)), firstOnly = true, marked = setOf(123))
        assertEquals(200, t.read)
        assertEquals(1, t.explicitChapters)
    }

    @Test fun readingStopsOnceTheAnswerIsPlain() =
        assertTrue(look(List(500) { explicit }, firstOnly = false).first.read < 20)

    @Test fun aBookInOneFileIsReadInPieces() {
        val whole = List(60) { clean }.joinToString("\n") + "\n" + List(3) { explicit }.joinToString("\n")
        val (t, pieces) = look(listOf(whole), firstOnly = true)
        assertTrue(pieces > 3)
        assertEquals(1, t.read)
        assertTrue(t.explicit >= 1)
    }
}
