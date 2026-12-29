package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.migration.MigrationEligibility
import com.deathknell.vellumnovel.data.migration.MigrationReconciler
import com.deathknell.vellumnovel.data.migration.SourceMigrationEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SourceMigrationTest {

    @Test
    fun resolvesSupportedQuickNovelSourcesDirectly() {
        assertEquals(
            "royalroad" to "990001",
            MigrationReconciler.resolveDirectSource("https://www.royalroad.com/fiction/990001/the-clockmakers-loop")
        )
        assertEquals(
            "scribblehub" to "410221",
            MigrationReconciler.resolveDirectSource("https://www.scribblehub.com/series/410221/lantern-inn/")
        )
        assertEquals(
            "webnovel" to "123456789",
            MigrationReconciler.resolveDirectSource("https://www.webnovel.com/book/shadow-tale_123456789")
        )
        // Sites the app no longer reads come in as novels that still need a file or another source.
        assertNull(MigrationReconciler.resolveDirectSource("https://tapas.io/series/298265/info"))
        assertNull(MigrationReconciler.resolveDirectSource("https://some-novel-site.example/novel/1"))
    }

    @Test
    fun enforcesStrictGreaterOrEqualChapterRule() {
        assertEquals(
            MigrationEligibility.RECOMMENDED,
            SourceMigrationEngine.evaluateEligibility(currentChapterCount = 186, candidateChapterCount = 186)
        )
        assertEquals(
            MigrationEligibility.RECOMMENDED,
            SourceMigrationEngine.evaluateEligibility(currentChapterCount = 186, candidateChapterCount = 240)
        )
        assertEquals(
            MigrationEligibility.FEWER_CHAPTERS,
            SourceMigrationEngine.evaluateEligibility(currentChapterCount = 186, candidateChapterCount = 120)
        )
        assertEquals(
            MigrationEligibility.FEWER_CHAPTERS,
            SourceMigrationEngine.evaluateEligibility(currentChapterCount = 50, candidateChapterCount = 0)
        )
        assertEquals(
            MigrationEligibility.RECOMMENDED,
            SourceMigrationEngine.evaluateEligibility(currentChapterCount = 0, candidateChapterCount = 12)
        )
    }
}
