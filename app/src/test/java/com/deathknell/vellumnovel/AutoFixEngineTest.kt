package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.engine.AutoFixEngine
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoFixEngineTest {

    @Test
    fun cleansMojibakeZeroWidthBoilerplateAndTypography() {
        val result = AutoFixEngine.cleanChapter(
            rawText = AutoFixEngine.DEMO_BROKEN_SAMPLE,
            chapterTitle = "Chapter 1: The Lantern in the Rain",
            config = AutoFixConfig()
        )
        assertFalse(result.cleanedText.contains("PROJECT GUTENBERG"))
        assertFalse(result.cleanedText.contains("[Previous Chapter"))
        assertFalse(result.cleanedText.contains("â€”"))
        assertFalse(result.cleanedText.contains("\u200B"))
        assertTrue(result.cleanedText.contains("—"))
        assertTrue(result.cleanedText.contains("…"))
        assertTrue(result.cleanedText.contains("doorstep. She paused"))
        assertTrue(result.cleanedText.contains("salt and pine."))
        assertTrue(result.report.mojibakeFixed > 0)
        assertTrue(result.report.boilerplateStripped >= 3)
        assertTrue(result.report.hardWrapsJoined > 0)
        assertTrue(result.report.duplicateHeadersRemoved >= 1)
    }

    @Test
    fun sparesUrlsAndAbbreviationsDuringPunctuationFix() {
        val raw = "Meet Dr.Smith? No, meet Mr.Jones at https://example.com/foo.Bar today."
        val res = AutoFixEngine.cleanChapter(raw, config = AutoFixConfig())
        assertTrue(res.cleanedText.contains("https://example.com/foo.Bar"))
        assertTrue(res.cleanedText.contains("Dr.Smith"))
        assertTrue(res.cleanedText.contains("Mr.Jones"))
    }

    @Test
    fun appliesPlainAndRegexRulesSafelyWithoutCrashingOnInvalidRegex() {
        val rules = listOf(
            ReplaceRuleEntity(pattern = "hero", replacement = "protagonist", isRegex = false, enabled = true),
            ReplaceRuleEntity(pattern = "\\[TN:.*?\\]", replacement = "", isRegex = true, enabled = true),
            ReplaceRuleEntity(pattern = "[unclosed(regex", replacement = "x", isRegex = true, enabled = true)
        )
        val res = AutoFixEngine.cleanChapter("The Hero walked on [TN: note].", rules = rules)
        assertEquals("The protagonist walked on .", res.cleanedText)
        assertEquals(2, res.report.customRuleMatches)
    }

    @Test
    fun extractsCleanTextFromHtmlAndStripsScripts() {
        val html = """<html><body><script>evil()</script><div class="mw-editsection">edit</div><p>Hello world.</p><p>Second line.</p></body></html>"""
        val res = AutoFixEngine.cleanChapter(html, config = AutoFixConfig())
        assertFalse(res.cleanedText.contains("evil"))
        assertFalse(res.cleanedText.contains("edit"))
        assertTrue(res.cleanedText.contains("Hello world."))
        assertTrue(res.cleanedText.contains("Second line."))
    }

    @Test
    fun preservesLitRpgTablesBracketsAndAbbreviations() {
        val html = """
            <p>[System Notice: Quest Updated]</p>
            <table><tr><th>Stat</th><th>Value</th></tr><tr><td>STR</td><td>42</td></tr></table>
            <p>He reached Lv.12 in Ch.4 near No.7 gate &amp; cheered&#33;</p>
        """.trimIndent()
        val res = AutoFixEngine.cleanChapter(html, config = AutoFixConfig())
        assertTrue(res.cleanedText.contains("[System Notice: Quest Updated]"))
        assertTrue(res.cleanedText.contains("STR") && res.cleanedText.contains("42"))
        assertTrue(res.cleanedText.contains("Lv.12"))
        assertTrue(res.cleanedText.contains("Ch.4"))
        assertTrue(res.cleanedText.contains("&"))
    }
}
