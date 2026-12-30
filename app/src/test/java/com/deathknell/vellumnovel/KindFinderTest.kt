package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.content.KindFinder
import com.deathknell.vellumnovel.data.content.KindInput
import com.deathknell.vellumnovel.data.content.NsfwKinds
import com.deathknell.vellumnovel.data.local.FirstNsfwKinds
import com.deathknell.vellumnovel.data.local.NsfwKindEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KindFinderTest {
    private fun kind(words: String, rule: String = "") = NsfwKindEntity(id = 1, name = "x", words = words, rule = rule)
    private fun book(title: String = "The Pale Garden", about: String = "", tags: List<String> = emptyList(), pieces: List<String> = emptyList(), share: Float? = null) =
        KindInput(title, about, tags, pieces, share)

    @Test fun tagsNameAndDescriptionCount() {
        assertTrue(KindFinder.fits(kind("harem"), book(tags = listOf("Fantasy", "Reverse Harem"))))
        assertTrue(KindFinder.fits(kind("harem"), book(about = "A slow story with a small HAREM.")))
        assertTrue(KindFinder.fits(kind("tower"), book(title = "The Tower Below")))
        assertFalse(KindFinder.fits(kind("harem"), book(about = "A quiet story.")))
        assertFalse("nothing to look for", KindFinder.fits(kind(""), book(about = "A quiet story.")))
    }

    @Test fun sayingNoIsNotSayingYes() {
        for (text in listOf("No harem.", "This is not a harem story.", "Tags: action, non-harem", "without any harem", "Anti-harem"))
            assertFalse(text, KindFinder.fits(kind("harem"), book(about = text)))
        assertTrue(KindFinder.fits(kind("harem"), book(about = "No system. A harem grows around him.")))
    }

    @Test fun wholeWordsInAnyShape() {
        assertTrue(KindFinder.fits(kind("vampires"), book(about = "He meets a vampire.")))
        assertTrue(KindFinder.fits(kind("vampire"), book(about = "He meets two vampires.")))
        assertTrue(KindFinder.fits(kind("boys love"), book(tags = listOf("Boys' Love"))))
        assertTrue(KindFinder.fits(kind("boy's love"), book(tags = listOf("boys-love"))))
        assertTrue(KindFinder.fits(kind("m/m"), book(tags = listOf("M/M"))))
        assertFalse(KindFinder.fits(kind("gl"), book(about = "A glass of water.")))
        assertFalse(KindFinder.fits(kind("mage"), book(about = "An image of the damage.")))
        assertTrue("signs are taken as they are", KindFinder.fits(kind("c++ (old)"), book(about = "He writes C++ (old) at night.")))
    }

    @Test fun oneMentionInTheTextIsNotEnough() {
        val often = "The vampire looked up. The other vampire did not."
        assertFalse(KindFinder.fits(kind("vampire"), book(pieces = listOf(often, "Rain.", "Rain."))))
        assertFalse("all in one place", KindFinder.fits(kind("vampire"), book(pieces = listOf(List(9) { often }.joinToString(" "), "Rain."))))
        assertTrue(KindFinder.fits(kind("vampire"), book(pieces = listOf(often, often, "Rain.", often))))
        assertFalse("short words only count outside the text", KindFinder.fits(kind("gl"), book(pieces = List(9) { "GL GL GL" })))
    }

    @Test fun howMuchOfTheBook() {
        val few = kind("", NsfwKindEntity.FEW)
        val many = kind("", NsfwKindEntity.MANY)
        assertTrue(KindFinder.fits(few, book(share = 0.05f)))
        assertFalse(KindFinder.fits(few, book(share = 0.3f)))
        assertTrue(KindFinder.fits(many, book(share = 0.7f)))
        assertFalse(KindFinder.fits(many, book(share = 0.3f)))
        assertFalse("no text says nothing", KindFinder.fits(few, book(share = null)) || KindFinder.fits(many, book(share = null)))
    }

    @Test fun wordsAreCleanedUp() {
        assertEquals(listOf("harem", "reverse harem"), KindFinder.wordsOf(" Harem ,, reverse   harem;harem\n , - "))
        assertEquals(KindFinder.MOST_WORDS, KindFinder.wordsOf((1..90).joinToString(",") { "w$it" }).size)
        assertEquals(FirstNsfwKinds.all.size, FirstNsfwKinds.all.map { it.name }.distinct().size)
    }

    @Test fun piecesComeFromTheWholeBook() {
        assertEquals(listOf(0, 1, 2), NsfwKinds.spread(3, 30))
        val far = NsfwKinds.spread(1500, 30)
        assertEquals(30, far.distinct().size)
        assertEquals(0 to 1499, far.first() to far.last())
    }
}
