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
            "royalroad" to "21220",
            MigrationReconciler.resolveDirectSource("RoyalRoad", "https://www.royalroad.com/fiction/21220/mother-of-learning")
        )
        assertEquals(
            "scribblehub" to "410221",
            MigrationReconciler.resolveDirectSource("ScribbleHub", "https://www.scribblehub.com/series/410221/lantern-inn/")
        )
        assertEquals(
            "webnovel" to "123456789",
            MigrationReconciler.resolveDirectSource("WebNovel", "https://www.webnovel.com/book/shadow-tale_123456789")
        )
        assertEquals(
            "tapas" to "298265",
            MigrationReconciler.resolveDirectSource("Tapas", "https://tapas.io/series/298265/info")
        )
        assertEquals(
            "ao3" to "555123",
            MigrationReconciler.resolveDirectSource("AO3", "https://archiveofourown.org/works/555123")
        )
        assertEquals(
            "spacebattles" to "987654",
            MigrationReconciler.resolveDirectSource("SpaceBattles", "https://forums.spacebattles.com/threads/some-serial.987654/")
        )
        assertNull(
            MigrationReconciler.resolveDirectSource("LibRead", "https://libread.com/libread/some-novel")
        )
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
