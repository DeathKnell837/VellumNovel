package com.deathknell.vellumnovel

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deathknell.vellumnovel.data.engine.LibraryTextFixer
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.data.local.AutoFixConfig
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.PreferencesStore
import com.deathknell.vellumnovel.data.local.ReplaceRuleEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class PagesPhoneTest {
    private lateinit var db: VellumDatabase
    private val original = "<p>Itâ€™s late.</p><p>Lin closed the door.</p>"

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), VellumDatabase::class.java).build()
    }

    @After fun close() = db.close()

    private suspend fun chapter(id: String, raw: String, cleaned: String) {
        db.novelDao().upsert(NovelEntity(id = "b1", sourceId = "local", externalId = "b1", title = "Book", inLibrary = true, totalChapters = 2, downloadedChapters = 2))
        db.chapterDao().upsert(
            ChapterEntity(id = id, novelId = "b1", chapterIndex = id.last().digitToInt(), title = "One", rawContent = raw, cleanedContent = cleaned, isDownloaded = true, isRead = true, wordCount = 1)
        )
    }

    @Test
    fun fixesTheLibraryKeepsTheOriginalAndCanGoBack() = runBlocking {
        chapter("c0", original, "Itâ€™s late.\n\nLin closed the door.")
        db.replaceRuleDao().insert(ReplaceRuleEntity(pattern = "Lin", replacement = "Lynn"))
        LibraryTextFixer.run(db, AutoFixConfig())
        val fixed = db.chapterDao().getById("c0")!!
        assertEquals("It’s late.\n\nLynn closed the door.", fixed.cleanedContent)
        assertEquals(original, fixed.rawContent)
        assertEquals(6, fixed.wordCount)
        assertTrue(fixed.isRead)

        LibraryTextFixer.run(db, AutoFixConfig(autoFixEnabled = false))
        val back = db.chapterDao().getById("c0")!!
        assertEquals("Itâ€™s late.\n\nLin closed the door.", back.cleanedContent)
        assertEquals(original, back.rawContent)
    }

    @Test
    fun leavesAChapterAloneThatHasNoOriginal() = runBlocking {
        chapter("c1", "", "Itâ€™s late.")
        LibraryTextFixer.run(db, AutoFixConfig())
        assertEquals("Itâ€™s late.", db.chapterDao().getById("c1")!!.cleanedContent)
    }

    @Test
    fun remembersOneDarkAndOneLightTheme() = runBlocking {
        val store = PreferencesStore(ApplicationProvider.getApplicationContext())
        store.updateThemeMode(AppThemeMode.AMOLED_MIDNIGHT)
        store.updateThemeMode(AppThemeMode.SEPIA_TEA)
        store.updateFollowPhone(true)
        val p = store.preferencesFlow.first()
        assertEquals(AppThemeMode.AMOLED_MIDNIGHT, p.themeFor(phoneIsDark = true))
        assertEquals(AppThemeMode.SEPIA_TEA, p.themeFor(phoneIsDark = false))
    }
}
