package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.engine.AutoFixEngine
import com.deathknell.vellumnovel.data.engine.PatternProblem
import com.deathknell.vellumnovel.data.engine.WordSwaps
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every sample is made up. */
class AutoFixEngineTest {

    private fun clean(text: String, title: String = "", rules: List<ReplaceRuleEntity> = emptyList()) =
        AutoFixEngine.cleanChapter(text, title, AutoFixConfig(), rules).cleanedText

    private fun assertKept(text: String, title: String = "") = assertEquals(text, clean(text, title))

    // The sample on the Text fixes page

    @Test
    fun theSampleShowsEveryFix() {
        val r = AutoFixEngine.cleanChapter(AutoFixEngine.DEMO_BROKEN_SAMPLE, AutoFixEngine.DEMO_BROKEN_TITLE)
        assertEquals(
            "It’s raining again, thought Clara. She lifted the lantern and looked down the empty lane…\n\n[Lantern Oil: 40%]",
            r.cleanedText
        )
        assertTrue(r.report.mojibakeFixed > 0)
        assertEquals(2, r.report.boilerplateStripped)
        assertEquals(1, r.report.hardWrapsJoined)
        assertEquals(1, r.report.duplicateHeadersRemoved)
        assertTrue(r.report.typographyFixes >= 3)
    }

    @Test
    fun eachSwitchTurnsOffItsOwnFixOnly() {
        val raw = AutoFixEngine.DEMO_BROKEN_SAMPLE
        fun with(c: AutoFixConfig) = AutoFixEngine.cleanChapter(raw, AutoFixEngine.DEMO_BROKEN_TITLE, c).cleanedText
        assertTrue(with(AutoFixConfig(fixMojibake = false)).contains("Itâ€™s"))
        assertTrue(with(AutoFixConfig(stripBoilerplate = false)).contains("example.com"))
        assertTrue(with(AutoFixConfig(unwrapHardLines = false)).contains("lantern and\nlooked"))
        assertTrue(with(AutoFixConfig(polishTypography = false)).contains("Clara.She"))
        assertTrue(with(AutoFixConfig(removeDuplicateTitle = false)).startsWith("Chapter 7"))
        assertEquals(raw, with(AutoFixConfig(autoFixEnabled = false)))
    }

    // Broken characters

    @Test
    fun repairsTextReadWithTheWrongAlphabet() {
        assertEquals("“I can’t,” he said… “Not now.”", clean("â€œI canâ€™t,â€\u009D he saidâ€¦ â€œNot now.â€"))
        assertEquals("A naïve café in Tōkyō, 20 °C – £5", clean("A naÃ¯ve cafÃ© in TÅ\u008DkyÅ\u008D, 20Â Â°C â€“ Â£5"))
        assertEquals("“Double” trouble", clean("Ã¢â‚¬Å“DoubleÃ¢â‚¬\u009D trouble"))
        assertEquals("【Level up】 😀", clean("ã€\u0090Level upã€‘ ðŸ˜€"))
        assertEquals("“Old file”—it’s fine…", clean("\u0093Old file\u0094\u0097it\u0092s fine\u0085"))
        assertEquals("Hello there, voilà, don’t", clean("Hel\u00ADlo\u200B there,Â voilÃ , don\uFFFDt"))
    }

    @Test
    fun leavesRealForeignLettersAlone() {
        assertKept("Ångström met Élodie at the “Café Âge d’Or”, où “ça va”. NÃO, São Paulo. Ã.")
        assertKept("The crew shouted “Hurrà!” and 👨\u200D👩\u200D👧 waved. 你好。")
        assertKept("He said “CAFÉ”… and left the CAFÉ» sign on.")
    }

    // Lines from websites

    @Test
    fun removesAdsLinksAndCredits() {
        val story = "The gate opened without a sound.\n\nNobody had touched it."
        val ads = listOf(
            "Read the latest chapters at example-novels.com",
            "Visit www.example.com for more chapters",
            "Please visit example.net to read the newest chapters for free",
            "This chapter is updated by example.org",
            "The source of this content is example.com",
            "Find the latest novels on examp1enovels.com, updated daily",
            "New novel chapters are published on example.com",
            "\uD835\uDDE5\uD835\uDDF2\uD835\uDDEE\uD835\uDDF1 chapters free at example . com",
            "If you find any errors (broken links, non-standard content, etc..), Please let us know so we can fix it as soon as possible.",
            "Tip: You can use left, right, A and D keyboard keys to browse between chapters.",
            "Previous Chapter | Table of Contents | Next Chapter",
            "<< Prev   Next >>",
            "Next Chapter",
            "ADVERTISEMENT",
            "Translator: Quiet Fox Editor: Blue Lamp",
            "Translated by Quiet Fox, edited by Blue Lamp",
            "https://example.com/book/12"
        )
        for (ad in ads) {
            assertEquals("At the top: $ad", story, clean("$ad\n\n$story"))
            assertEquals("At the end: $ad", story, clean("$story\n\n$ad"))
        }
    }

    @Test
    fun cutsAnAdGluedToAParagraph() {
        assertEquals(
            "The rain stopped before he reached the bridge.",
            clean("The rain stopped before he reached the bridge. Read the newest chapters at example.com")
        )
    }

    @Test
    fun keepsStoryThatOnlyLooksLikeAnAd() {
        listOf(
            "He typed www.example.com into the browser and read the latest story twice.",
            "“Visit example.com for more chapters,” the pop-up said, and she closed it.",
            "Read the letter again, he told himself. The source of the smell was the cellar.",
            "Find the latest victim before midnight.",
            "This chapter of his life was published nowhere.",
            "“Next chapter,” she said, turning the page.",
            "Next, he checked the index of the old library.",
            "Home. Home.",
            "Support the wall! Read the runes! Get out!",
            "New chapters of the war were being written in blood.",
            "Update complete.",
            "Loading…",
            "Editor-in-chief Mara frowned. The story had no source.",
            "Translator: the word was new to him, and he liked it. He tried it again.",
            "You can support me at patreon.com/example, thank you for reading.",
            "Source: unknown",
            "Free from the chains, the stories poured out of him.",
            "Continue reading, said the voice in the book. Chapter nine waits."
        ).forEach { line ->
            assertKept("The gate opened without a sound.\n\n$line\n\nNobody had touched it.")
            assertKept(line)
        }
    }

    @Test
    fun givesUpWhenMostOfTheTextWouldGo() {
        val text = (1..12).joinToString("\n\n") { "Read the latest chapters of book number $it at example.com" }
        assertKept(text)
    }

    // The repeated title

    @Test
    fun removesTheTitleHoweverItIsWritten() {
        val story = "It was cold.\n\nVery cold."
        listOf(
            "Chapter 12: The Gate" to "Chapter 12: The Gate\n\n",
            "Chapter 12: The Gate" to "Chapter 12\n\nThe Gate\n\n",
            "Chapter 12: The Gate" to "Chapter 12 - The Gate\n\nChapter 12: The Gate\n\n",
            "12. The Gate" to "Chapter 12: The Gate\n",
            "The Gate" to "The Gate\n\n",
            "Chapter 5: Run!" to "Chapter 5\n\nRun!\n\n",
            "第3章 門" to "第3章 門\n\n"
        ).forEach { (title, head) -> assertEquals("$title / $head", story, clean(head + story, title)) }
    }

    @Test
    fun keepsAFirstSentenceThatLooksLikeTheTitle() {
        assertKept("The gate opened.\n\nNobody moved.", "The Gate")
        assertKept("Dawn.\n\nNobody moved.", "Chapter 12: Dawn")
        assertKept("Run!\n\nNobody moved.", "Chapter 5: Run!")
        assertKept("Chapter 13 of the old rules forbade it\n\nNobody moved.", "Chapter 12")
        assertKept("Chapter 12: Dawn over the bay\n\nNobody moved.", "Chapter 12")
        assertKept("The Gate", "The Gate")
    }

    // Paragraphs

    @Test
    fun joinsWrappedLinesAndCutSentences() {
        val wrapped = "The old bridge had stood for three hundred years, and in all\n" +
            "that time nobody had asked who built it or why it had only\n" +
            "one side. Ada asked on her first day. The keeper looked at her\n" +
            "for a long time before he put down his cup."
        assertEquals(wrapped.replace('\n', ' '), clean(wrapped))
        assertEquals(
            "She pushed the heavy door open with her shoulder, held her breath and stepped into the cold hall beyond.",
            clean("She pushed the heavy door open with her shoulder, held her breath and\n\nstepped into the cold hall beyond.")
        )
        assertEquals(
            "They walked along the northern wall until the lanterns came into view, a well-known sign of trouble.",
            clean("They walked along the northern wall until the lan-\nterns came into view, a well-\nknown sign of trouble.")
        )
    }

    @Test
    fun givesEachLineItsOwnParagraphWhenTheFileHasNoBlankLines() {
        val lines = listOf(
            "The market was already full when they arrived, and the noise was terrible.",
            "“Stay close,” Ada said.",
            "He stayed close. He had learned that lesson on the first day, and it had cost him a boot.",
            "“Good. Now look for a blue door with a brass handle.”"
        )
        assertEquals(lines.joinToString("\n\n"), clean(lines.joinToString("\n")))
    }

    @Test
    fun keepsVerseAndShortLines() {
        assertKept("Down in the well\nthe water sings\nof hollow bells\nand broken things")
        assertKept("Dear Ada,\nCome home soon.\nYour brother")
        assertKept("The leaves come down like letters never sent,\nthe river takes them, one by one by one,\nand all the summer's money has been spent,\nand all the summer's work is left undone.")
        assertKept("I walk along the edge of what we were\n\nand listen for the hum of your machine\n\nthe lights go out, the lights come on again\n\nand no one asks me what the numbers mean")
    }

    @Test
    fun keepsStatWindowsTablesAndSceneBreaks() {
        assertKept("[Name: Ada\nLevel: 3\nStrength: 14  (+2)\nTitle: None]\n\nShe blinked.")
        assertKept("Status\nName: Ada\nTitles: [Last Keeper], [Diver]\nSkills:\n- Quiet Step (Lv. 3)\n- Lamp Sense (Lv. 1)\n\nShe blinked.")
        assertKept("Name: Ada\nClass: Keeper\nLevel: 3\n\nShe blinked.")
        assertKept("[Quest updated]\n[Reward: 200 coins]\n\n* * *\n\nMorning came.\n\n***\n\n◇◇◇\n\n- - -\n\nEvening came.")
        assertKept("STR | 14\nAGI | 11\n\n• Rope\n• Lamp oil\n\n【Skill: Quiet Step】")
        assertEquals(
            "She read it.\n\n[Strength: 14\nAgility: 11]\n\nThen she read it again.",
            clean("She read it.\n[Strength: 14\nAgility: 11]\nThen she read it again.")
        )
    }

    // Spaces and punctuation

    @Test
    fun tidiesSpacesAndPunctuation() {
        assertEquals("He left. She stayed, silent. “Why?” Nobody knew.", clean("He left.She stayed,silent. “Why?”Nobody knew."))
        assertEquals("“Wait,” he said. “Please.”", clean("“Wait,” he said.“Please.”"))
        assertEquals("\"Wait,\" he said. \"Please.\" She did.", clean("\"Wait,\" he said.\"Please.\"She did."))
        assertEquals("Well… no—never, don’t!", clean("Well.... no--never , don`t !"))
        assertEquals("Stop, he said. Now?", clean("Stop，he said。Now？"))
    }

    @Test
    fun sparesAddressesShortFormsAndNumbers() {
        assertKept("Dr.Smith met Mr.Jones at https://example.com/foo.Bar today, 3.5 km from St.Ives, for 1,000 coins.")
        assertKept("Reach Lv.12 in Ch.4 near No.7 gate. Mail ada.Lane@example.com or see example.Com.")
    }

    // Pages

    @Test
    fun readsPagesWithoutLosingOrGluingText() {
        val html = """<html><head><style>.x1 {display:none}</style></head><body><nav>Menu</nav><script>evil()</script>
            <div class="mw-editsection">edit</div><header><h1>Chapter 1</h1></header>
            <div>Loose start <i>of a</i> sentence.<p>Second
            line &amp; more.</p><blockquote><p>Dear Ada,</p><p>Come home.</p></blockquote></div>
            <p class="x1">Hidden</p><p style="display: none">Hidden too</p><p>&nbsp;</p>
            <p>[Level: 3<br/>Strength: 14]</p><hr/>
            <font><p>Third.</p><p>Fourth.</p></font><ul><li><p>Rope</p></li><li>Oil</li></ul></body></html>"""
        assertEquals(
            "Loose start of a sentence.\n\nSecond line & more.\n\nDear Ada,\n\nCome home.\n\n[Level: 3\nStrength: 14]\n\n* * *\n\nThird.\n\nFourth.\n\n• Rope\n\n• Oil",
            clean(html)
        )
    }

    @Test
    fun readsDataTablesAndPageLayoutTables() {
        assertEquals("Stat | Value\nSTR | 42", clean("<table><tr><th>Stat</th><th>Value</th></tr><tr><td>STR</td><td>42</td></tr></table>"))
        assertEquals("One.\n\nTwo.\n\nThree.", clean("<table><tr><td><p>One.</p><p>Two.</p><p>Three.</p></td></tr></table>"))
    }

    @Test
    fun keepsAngleBracketsThatBelongToTheStory() {
        assertKept("He gained <Sword of Light> and <Body Strengthening>. Rank: <B>. Done.")
        assertEquals("He gained <Sword of Light> at last.\n\nAnd <Skill: Step>.", clean("<p>He gained <Sword of Light> at <i>last</i>.</p><p>And &lt;Skill: Step&gt;.</p>"))
        assertEquals("Fish & chips\n\n“Two <Lamps>”", clean("Fish &amp; chips\n\n&ldquo;Two <Lamps>&rdquo;"))
        assertEquals("One line\n\nwith emphasis here.", clean("One line\n\nwith <em>emphasis</em> here."))
    }

    // Word swaps

    private fun swap(find: String, to: String, regex: Boolean = false, ignoreCase: Boolean = true) =
        ReplaceRuleEntity(pattern = find, replacement = to, isRegex = regex, ignoreCase = ignoreCase)

    @Test
    fun swapsWholeWordsAndPatterns() {
        assertEquals("Lynn wore Linen. Lynn’s coat.", clean("Lin wore Linen. Lin’s coat.", rules = listOf(swap("lin", "Lynn"))))
        assertEquals("Lynnen", clean("Linen", rules = listOf(swap(WordSwaps.insideWords("Lin"), "Lynn", regex = true))))
        assertEquals("The hero walked on.", clean("The hero walked on [TN: note].", rules = listOf(swap("\\[TN:.*?\\]", "", regex = true))))
        assertEquals("Chapter 7 begins", clean("ch. 7 begins", rules = listOf(swap("\\bch\\.\\s*(\\d+)", "Chapter $1", regex = true))))
        assertEquals("costs $5", clean("costs five", rules = listOf(swap("five", "$5"))))
        assertEquals("大王 left", clean("魔王 left", rules = listOf(swap("魔", "大"))))
        val r = AutoFixEngine.cleanChapter("Rain, rain, RAIN.", rules = listOf(swap("rain", "snow")))
        assertEquals(3, r.report.customRuleMatches)
        assertEquals("Rain", clean("Rain", rules = listOf(swap("Rain", "x").copy(enabled = false))))
    }

    @Test
    fun badPatternsNeverStopTheReader() {
        val text = "a".repeat(4000) + "! " + "The lamp went out. ".repeat(200)
        val bad = listOf("[unclosed(", "(a+)+$", "(a|aa)+$", "(.*)*x", "(?:a?){30}b", "z*", "a.*a.*a.*a.*z")
        val start = System.nanoTime()
        val out = clean(text, rules = bad.map { swap(it, "x", regex = true) } + swap("lamp", "light"))
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("took $ms ms", ms < 3000)
        assertTrue(out.contains("The light went out."))
        assertTrue(out.startsWith("aaaa"))
    }

    @Test
    fun saysWhatIsWrongWithAPattern() {
        assertEquals(PatternProblem.DOES_NOT_READ, WordSwaps.check("[unclosed("))
        assertEquals(PatternProblem.COULD_HANG, WordSwaps.check("(\\w+\\s?)+x"))
        assertEquals(PatternProblem.MATCHES_NOTHING, WordSwaps.check("a*"))
        for (fine in listOf("\\[(?:TL|TN):[^\\]]*\\]", "\\bch\\.\\s*(\\d+)", "colou?r", "(ab){2,4}", "[*+(]+", "(?<=a)b+", "\\Q(a+)+\\E")) {
            assertNull(fine, WordSwaps.check(fine))
        }
    }

    // The whole

    @Test
    fun cleaningTwiceChangesNothingMore() {
        val once = clean(longChapter(40), "Chapter 9: The Well")
        assertEquals(once, clean(once, "Chapter 9: The Well"))
    }

    @Test
    fun reportsInPlainWords() {
        val r = AutoFixEngine.cleanChapter("He left.She stayed.\n\nNext Chapter").report
        assertEquals("Fixed 1 website line, 1 space or punctuation mark", r.summaryLine())
        assertEquals("Nothing to fix here", AutoFixEngine.cleanChapter("All good.").report.summaryLine())
        assertFalse(AutoFixEngine.cleanChapter("<p>All good.</p>").report.totalFixes > 0)
    }

    @Test
    fun staysQuickOnLongChapters() {
        val text = longChapter(400)
        val html = "<html><body>" + text.split("\n\n").joinToString("") { "<p>$it</p>" } + "</body></html>"
        repeat(8) { clean(text); clean(html) }
        fun ms(block: () -> Unit): Long {
            val t = System.nanoTime()
            repeat(5) { block() }
            return (System.nanoTime() - t) / 5_000_000
        }
        val plainMs = ms { clean(text) }
        val pageMs = ms { clean(html) }
        println("AutoFix speed: ${AutoFixEngine.countWords(text)} words, plain $plainMs ms, page $pageMs ms")
        assertTrue("plain $plainMs ms, page $pageMs ms", plainMs < 250 && pageMs < 400)
    }

    private fun longChapter(parts: Int): String {
        val sb = StringBuilder("Chapter 9: The Well\n\nRead the latest chapters at example.com\n\n")
        repeat(parts) { i ->
            sb.append("The bucket came up empty for the ${i}th time,and Ada leaned over the edge to look. Itâ€™s dry, she thought...\n\n")
            sb.append("“Then dig,” said the keeper.“Dig until you hear it.” He walked back to the hut  without another word.\n\n")
            if (i % 9 == 0) sb.append("[Depth: $i\nWater: 0]\n\n")
            if (i % 14 == 0) sb.append("* * *\n\n")
        }
        return sb.append("Previous Chapter | Next Chapter").toString()
    }
}
