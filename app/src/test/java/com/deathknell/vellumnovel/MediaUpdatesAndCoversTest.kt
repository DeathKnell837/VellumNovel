package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.media.MediaCoverStore
import com.deathknell.vellumnovel.data.media.MediaItem
import com.deathknell.vellumnovel.data.media.MediaPart
import com.deathknell.vellumnovel.data.media.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MediaUpdatesAndCoversTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun newChapterMarkAppearsAndClearsOnOpen() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val file = tmp.newFile("state.json").apply { delete() }
            val store = MediaStore(file, scope)
            val comic = MediaItem("peppercarrot", "peppercarrot", "Pepper&Carrot", "manga")

            store.toggleSaved(comic, knownPartIds = setOf("ep01", "ep02"), now = 1000L)
            assertEquals(0, store.state.value.updates[comic.key]?.newCount)

            // Two new episodes arrive.
            val fresh = store.recordPartsChecked(comic.key, listOf("ep01", "ep02", "ep03", "ep04"), now = 2000L)
            assertEquals(2, fresh)
            assertEquals(2, store.state.value.updates[comic.key]?.newCount)

            // Opening clears the mark immediately.
            store.clearNewMark(comic.key)
            assertEquals(0, store.state.value.updates[comic.key]?.newCount)

            // Marking parts seen updates seen baseline so the same episodes don't trigger again.
            store.recordPartsSeen(comic.key, listOf("ep01", "ep02", "ep03", "ep04"), now = 3000L)
            assertEquals(0, store.recordPartsChecked(comic.key, listOf("ep01", "ep02", "ep03", "ep04"), now = 4000L))
            assertEquals(1, store.recordPartsChecked(comic.key, listOf("ep01", "ep02", "ep03", "ep04", "ep05"), now = 5000L))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun comicBrightnessAndProgressPersistAcrossRestart() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val file = tmp.newFile("media_state.json").apply { delete() }
            val store1 = MediaStore(file, scope)
            val item = MediaItem("peppercarrot", "pc", "Pepper&Carrot", "manga")
            store1.settings { it.copy(comicBrightness = -0.35f) }
            store1.toggleSaved(item, knownPartIds = setOf("ep01"))
            store1.recordPartsChecked(item.key, listOf("ep01", "ep02"))
            store1.record(item, MediaPart("ep01", "Episode 1", 0), 3, 10)
            Thread.sleep(50)

            val store2 = MediaStore(file, scope)
            assertEquals(-0.35f, store2.state.value.settings.comicBrightness)
            assertEquals(1, store2.state.value.updates[item.key]?.newCount)
            assertEquals("ep01", store2.progressOf(item.key)?.partId)
            assertEquals(3L, store2.progressOf(item.key)?.position)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun wikimediaHostsUseAppUserAgentAndStableCacheKeys() {
        assertTrue(MediaCoverStore.needsAppUserAgent("upload.wikimedia.org"))
        assertTrue(MediaCoverStore.needsAppUserAgent("thumb.wikimedia.org"))
        assertTrue(MediaCoverStore.needsAppUserAgent("archive.org"))
        assertTrue(MediaCoverStore.needsAppUserAgent("www.peppercarrot.com"))
        assertFalse(MediaCoverStore.needsAppUserAgent("i.ytimg.com"))

        assertTrue(MediaCoverStore.coverUserAgent("thumb.wikimedia.org").startsWith("VellumNovel/"))
        assertNull(MediaCoverStore.coverReferer("upload.wikimedia.org"))
        assertEquals("https://www.peppercarrot.com/", MediaCoverStore.coverReferer("www.peppercarrot.com"))
        assertNotNull(MediaCoverStore.coverReferer("i.ytimg.com"))

        val withUtm = "https://thumb.wikimedia.org/wikipedia/commons/thumb/c/c0/Big.webm/500px-Big.webm.jpg?utm_source=commons.wikimedia.org&utm_campaign=imageinfo"
        assertEquals(
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/c/c0/Big.webm/500px-Big.webm.jpg",
            MediaCoverStore.stableCacheKey(withUtm)
        )
    }
}
