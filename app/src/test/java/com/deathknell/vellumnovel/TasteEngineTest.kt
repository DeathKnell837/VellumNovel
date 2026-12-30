package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.local.LeadWish
import com.deathknell.vellumnovel.data.local.TastePrefs
import com.deathknell.vellumnovel.data.taste.DropReason
import com.deathknell.vellumnovel.data.taste.Fit
import com.deathknell.vellumnovel.data.taste.NovelFacts
import com.deathknell.vellumnovel.data.taste.TagWords
import com.deathknell.vellumnovel.data.taste.TasteEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TasteEngineTest {
    private val prefs = TastePrefs(
        completedOnly = true, lead = LeadWish.MALE, hideMachineTranslated = true,
        likedTags = listOf("horror", "time loop", "litrpg"), avoidedTags = listOf("historical")
    )
    private fun novel(vararg tags: String, synopsis: String = "", completed: Boolean? = true, chapters: Int = 200, rating: Float = 4.5f, title: String = "Glass Tower") =
        NovelFacts(title, synopsis, tags.toList(), completed, chapters, rating, siteOfOriginals = true)

    private fun judge(f: NovelFacts, p: TastePrefs = prefs) = TasteEngine.judge(f, p)

    @Test
    fun tagsOfDifferentSitesMeanTheSame() {
        for (t in listOf("LitRPG", "GameLit", "SYSTEM", "Game Elements", "Level System")) assertTrue(t, TagWords.has(TagWords.meaningsOf(t), "litrpg"))
        for (t in listOf("Unlimited Flow", "instance dungeons")) assertTrue(t, TagWords.has(TagWords.meaningsOf(t), "infinite flow"))
        for (t in listOf("Quick Transmigration", "Dimension Travel", "WORLDHOPPING")) assertTrue(t, TagWords.has(TagWords.meaningsOf(t), "world hopping"))
        assertTrue(TagWords.has(TagWords.meaningsOf("Groundhog Day"), "time loop"))
        assertTrue(TagWords.has(TagWords.meaningsOf("Lovecraftian"), "cosmic horror"))
        assertTrue(TagWords.has(TagWords.meaningsOf("Cosmic Horror"), "horror"))
        assertFalse("plain horror is not cosmic horror", TagWords.has(TagWords.meaningsOf("Horror"), "cosmic horror"))
        assertTrue(TagWords.has(TagWords.meaningsOf(listOf("Dark", "Xianxia")), "dark cultivation"))
        assertFalse(TagWords.has(TagWords.meaningsOf("Xianxia"), "dark cultivation"))
        assertTrue("a tag the app does not know still matches itself", TagWords.has(TagWords.meaningsOf("Necromancers"), "necromancer"))
    }

    @Test
    fun yaoiBlAndBoysLoveAreOneTag() {
        val names = listOf("Yaoi", "BL", "Boys Love", "Boys' Love", "Boy's Love", "Shounen Ai", "Danmei")
        for (never in names) for (tag in names) {
            assertEquals("$never hides $tag", DropReason.AVOIDED_TAG, judge(novel(tag, "Romance"), TastePrefs(avoidedTags = listOf(never.lowercase()))).reason)
        }
        val yaoi = TastePrefs(avoidedTags = listOf("yaoi"))
        assertEquals("romance alone stays", Fit.KEEP, judge(novel("Romance"), yaoi).fit)
        assertEquals("the title says it when there are no tags", DropReason.AVOIDED_TAG, judge(novel(title = "The BL System Won't Let Me Go"), yaoi).reason)
        for (t in listOf("Blade of Dawn", "No BL System", "The Bl Files")) assertEquals(t, Fit.KEEP, judge(novel(title = t), yaoi).fit)
        assertEquals("it is only about that tag", Fit.KEEP, judge(novel(title = "The BL System"), TastePrefs(avoidedTags = listOf("harem"))).fit)
        assertEquals("girls love is not every novel for women", Fit.KEEP, judge(novel("Villainess", "Josei"), TastePrefs(avoidedTags = listOf("girls love"))).fit)
        assertEquals(DropReason.AVOIDED_TAG, judge(novel("Yuri"), TastePrefs(avoidedTags = listOf("girls love"))).reason)
    }

    @Test
    fun keepsWhatTheReaderWants() {
        val v = judge(novel("Male Lead", "Time Loop", "Horror"))
        assertEquals(Fit.KEEP, v.fit)
        assertEquals(listOf("horror", "time loop"), v.matched)
        assertEquals("Male lead, horror, time loop", TasteEngine.why(v))
        assertNull(TasteEngine.doubts(v))
    }

    @Test
    fun leadComesFromTagsAndIsNeverGuessedAsSure() {
        assertEquals(DropReason.OTHER_LEAD, judge(novel("Female Protagonist")).reason)
        assertEquals(DropReason.OTHER_LEAD, judge(novel("Girls Love")).reason)
        assertEquals(DropReason.OTHER_LEAD, judge(novel("Villainess")).reason)
        assertEquals(DropReason.OTHER_LEAD, judge(novel("Horror", synopsis = "A survival story with a female lead.")).reason)
        assertEquals("a man inside an otome game", Fit.KEEP, judge(novel("Male Protagonist", "Otome Game")).fit)
        assertEquals(Fit.UNKNOWN, judge(novel("Male Lead", "Female Lead")).fit)

        val he = judge(novel("Horror", synopsis = "He wakes up. His door is gone, and nobody remembers him."))
        val none = judge(novel("Horror", synopsis = "A door is gone."))
        val she = judge(novel("Horror", synopsis = "She wakes up. Her door is gone, and nobody remembers her."))
        assertEquals("Not stated: lead", TasteEngine.doubts(he))
        assertEquals("Not stated: lead", TasteEngine.doubts(none))
        assertEquals("Not stated: lead. Lead may be female", TasteEngine.doubts(she))
        assertTrue(judge(novel("Horror", "Male Lead")).score > he.score && he.score > none.score && none.score > she.score)
        assertEquals("'no female lead' is not a female lead", Fit.UNKNOWN, judge(novel("Horror", synopsis = "No harem, no female lead.")).fit)
    }

    @Test
    fun machineTranslation() {
        for (t in listOf("MTL", "Machine Translated", "Raw MTL", "edited mtl")) assertEquals(t, DropReason.MACHINE_TRANSLATED, judge(novel("Male Lead", t)).reason)
        assertEquals(DropReason.MACHINE_TRANSLATED, judge(novel("Male Lead", synopsis = "Edited MTL, updated daily.")).reason)
        assertEquals(DropReason.MACHINE_TRANSLATED, judge(novel("Male Lead", title = "Glass Tower (MTL)")).reason)
        assertEquals(Fit.KEEP, judge(novel("Male Lead", synopsis = "Translated by hand, not MTL.")).fit)
        assertEquals(Fit.KEEP, judge(novel("Male Lead", synopsis = "This is not a machine translation.")).fit)
        assertEquals(Fit.KEEP, judge(novel("Male Lead", "MTL"), prefs.copy(hideMachineTranslated = false)).fit)
    }

    @Test
    fun historicalButNotFantasyMedieval() {
        for (t in listOf("Historical", "Ancient China", "Regency", "Three Kingdoms")) assertEquals(t, DropReason.AVOIDED_TAG, judge(novel("Male Lead", t)).reason)
        assertEquals(DropReason.AVOIDED_TAG, judge(novel("Male Lead", synopsis = "He wakes up in the Tang Dynasty.")).reason)
        assertEquals(DropReason.AVOIDED_TAG, judge(novel("Male Lead", "Fantasy", "Medieval", "Historical", synopsis = "In Victorian London")).reason)
        assertEquals(Fit.KEEP, judge(novel("Male Lead", "Fantasy", "Medieval", "Knights")).fit)
        assertEquals(Fit.KEEP, judge(novel("Male Lead", "Fantasy", synopsis = "The three kingdoms go to war with the elves.")).fit)
        assertEquals(listOf(TasteEngine.NOTE_HISTORICAL), judge(novel("Male Lead", "Fantasy", "Medieval", "Historical")).notes)
    }

    @Test
    fun completedLengthAndAvoidedTags() {
        assertEquals(DropReason.NOT_COMPLETED, judge(novel("Male Lead", completed = false)).reason)
        assertEquals(listOf(TasteEngine.STATUS), judge(novel("Male Lead", completed = null)).notStated)
        assertEquals(DropReason.TOO_SHORT, judge(novel("Male Lead", chapters = 40), prefs.copy(minChapters = 100)).reason)
        assertEquals(listOf(TasteEngine.LENGTH), judge(novel("Male Lead", chapters = 0), prefs.copy(minChapters = 100)).notStated)
        assertEquals(DropReason.AVOIDED_TAG, judge(novel("Male Lead", "Love Story"), prefs.copy(avoidedTags = listOf("romance"))).reason)
        assertEquals("only cosmic horror is avoided", Fit.KEEP, judge(novel("Male Lead", "Horror"), prefs.copy(avoidedTags = listOf("cosmic horror"))).fit)
    }

    @Test
    fun combinationsBeatSingleTags() {
        val one = judge(novel("Male Lead", "Horror")).score
        val two = judge(novel("Male Lead", "Horror", "LitRPG")).score
        val three = judge(novel("Male Lead", "Horror", "LitRPG", "Time Loop")).score
        assertTrue(two - one > 9)
        assertTrue(three > two)
        assertTrue(judge(novel("Male Lead", "Horror", rating = 4.8f)).score > judge(novel("Male Lead", "Horror", rating = 3.2f)).score)
    }

    @Test
    fun descriptionOnlyMentions() {
        val f = novel("Fantasy", synopsis = "Stuck in a time loop, the clerk counts the days.")
        val v = judge(f)
        assertEquals(emptyList<String>(), v.matched)
        assertEquals(listOf("time loop"), v.mentioned)
        assertEquals("Mentions time loop", TasteEngine.why(v))
    }

    @Test
    fun aFemaleLeadCanBeWishedForToo() {
        val wish = TastePrefs(lead = LeadWish.FEMALE)
        assertEquals("female lead", judge(novel("Female Protagonist"), wish).leadText)
        assertEquals(DropReason.OTHER_LEAD, judge(novel("Male Lead"), wish).reason)
        assertEquals("Not stated: lead. Lead may be male", TasteEngine.doubts(judge(novel("Horror", synopsis = "He wakes up. His door is gone, and nobody remembers him."), wish)))
    }

    @Test
    fun aNewPersonGetsEverythingAndNoDoubts() {
        for (f in listOf(novel(completed = false, chapters = 0), novel("MTL", "Female Lead"), novel("Historical"))) {
            val v = judge(f, TastePrefs())
            assertEquals(Fit.KEEP, v.fit)
            assertNull(TasteEngine.doubts(v))
        }
    }

    @Test
    fun whatASiteDoesNotSayIsSaidOrLeftOut() {
        val open = novel("Horror", synopsis = "A door is gone.").copy(siteOfOriginals = false)
        assertEquals("Not stated: translation, lead", TasteEngine.doubts(judge(open)))
        assertEquals(DropReason.NOT_STATED, judge(open, prefs.copy(showNotStated = false)).reason)
        assertEquals(Fit.KEEP, judge(novel("Male Lead", "Horror"), prefs.copy(showNotStated = false)).fit)
        val said = novel("Male Lead", synopsis = "Translated by a small team.").copy(siteOfOriginals = false)
        assertEquals(Fit.KEEP, judge(said).fit)
    }
}
