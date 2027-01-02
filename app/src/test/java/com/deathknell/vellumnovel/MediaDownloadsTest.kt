package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.media.MediaDownload
import com.deathknell.vellumnovel.data.media.MediaDownload.State
import com.deathknell.vellumnovel.data.media.MediaDownloads
import com.deathknell.vellumnovel.data.media.MediaItem
import com.deathknell.vellumnovel.data.media.MediaPart
import com.deathknell.vellumnovel.data.media.Playable
import com.deathknell.vellumnovel.data.work.WorkTexts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Keeping comics and videos on the phone, with a made-up site. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class MediaDownloadsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val asked = CopyOnWriteArrayList<Request>()
    private val comic = MediaItem("s", "c", "Lantern Road", "manga", licence = "CC BY")
    private val film = MediaItem("s", "f", "Harbor", "movie", licence = "CC BY")
    private val parts = (1..3).map { MediaPart("e$it", "Chapter $it", it - 1) }

    @After fun stop() = scope.cancel()

    private fun site(answer: (Request) -> Response) = OkHttpClient.Builder().addInterceptor { chain -> asked += chain.request(); answer(chain.request()) }.build()

    private fun say(r: Request, bytes: ByteArray, code: Int = 200): Response =
        Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(code).message("").body(bytes.toResponseBody("image/png".toMediaType())).build()

    private fun downloads(client: OkHttpClient, state: File = File(tmp.root, "downloads.json"), ended: (List<MediaDownload>) -> Unit = {}, open: suspend (MediaItem, MediaPart) -> Playable) =
        MediaDownloads(state, { File(tmp.root, "media").also { it.mkdirs() } }, scope, open, { client }, { client }, onEnded = ended, online = { true })

    private fun waitFor(what: String, seconds: Int = 20, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000L
        while (!ok()) { assertTrue("waited too long for: $what", System.currentTimeMillis() < end); Thread.sleep(20) }
    }

    private fun pages(part: MediaPart) = Playable.Pages((1..4).map { "https://site.example/${part.id}/$it.png" }, downloadable = true)

    @Test fun chaptersAreKeptAndOpenWithoutTheSite() {
        val ended = CopyOnWriteArrayList<MediaDownload>()
        val d = downloads(site { say(it, it.url.encodedPath.toByteArray()) }, ended = { ended += it }) { _, p -> pages(p) }
        d.add(comic, parts.take(2), parts)
        waitFor("two chapters") { d.list.value.size == 2 && d.list.value.all { it.state == State.DONE } }
        waitFor("the word that it is done") { ended.size == 2 }
        assertEquals(8, asked.size)
        val copy = d.copyOf(comic, parts[0]) as Playable.Pages
        assertEquals(4, copy.urls.size)
        assertArrayEquals("/e1/3.png".toByteArray(), File(java.net.URI(copy.urls[2])).readBytes())
        assertNull(d.copyOf(comic, parts[2]))
        assertEquals("the whole list stays known", parts, d.partsOf(comic.key))
        assertEquals("2 saved for offline", WorkTexts.mediaSaved(ended)!!.title)
        // Asking again loads nothing twice.
        d.add(comic, parts.take(2), parts)
        Thread.sleep(200)
        assertEquals(8, asked.size)
    }

    @Test fun afterARestartTheCopiesAreStillThere() {
        val file = File(tmp.root, "kept.json")
        val client = site { say(it, byteArrayOf(1, 2, 3)) }
        val one = downloads(client, file) { _, p -> pages(p) }
        one.add(comic, parts.take(1), parts)
        waitFor("a chapter") { one.of(comic.key, "e1")?.state == State.DONE }
        waitFor("the list is written") { file.isFile && file.readText().contains("DONE") }
        val two = downloads(client, file) { _, _ -> error("not asked") }
        waitFor("the list is read") { two.list.value.isNotEmpty() }
        assertNotNull(two.copyOf(comic, parts[0]))
        assertEquals(parts, two.partsOf(comic.key))
        two.remove(setOf(two.list.value.first().key))
        waitFor("the files go away") { File(tmp.root, "media").walk().none { it.isFile } }
        assertTrue(two.list.value.isEmpty())
    }

    @Test fun whatTheSourceDoesNotAllowIsNeverKept() {
        val d = downloads(site { say(it, byteArrayOf(1)) }) { i, p -> if (i == comic) pages(p).copy(downloadable = false) else Playable.YouTube("abc") }
        d.add(comic, parts.take(1), parts)
        d.add(film, listOf(MediaPart("p", "Play", 0)), emptyList())
        waitFor("both refused") { d.list.value.size == 2 && d.list.value.all { it.state == State.FAILED } }
        assertTrue(d.list.value.all { it.problem == "This source doesn't let you keep a copy." })
        assertTrue("nothing was loaded", asked.isEmpty())
        assertEquals("Not everything was saved", WorkTexts.mediaSaved(d.list.value)!!.title)
    }

    @Test fun aFilmGoesOnWhereItStopped() {
        val whole = ByteArray(300_000) { (it % 251).toByte() }
        var first = true
        val d = downloads(site { r ->
            val from = r.header("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
            if (first) {
                first = false
                // Says it is whole, but the line breaks after a third.
                val body = okio.Buffer().write(whole, 0, 100_000).let { b ->
                    object : okhttp3.ResponseBody() { override fun contentType() = null; override fun contentLength() = whole.size.toLong(); override fun source() = b }
                }
                Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(200).message("").body(body).build()
            } else say(r, whole.copyOfRange(from, whole.size), if (from > 0) 206 else 200)
        }) { _, _ -> Playable.Video("https://site.example/harbor.webm", downloadable = true, fileName = "harbor.webm") }
        val play = MediaPart("p", "Play", 0)
        d.add(film, listOf(play), listOf(play))
        waitFor("the film") { d.list.value.single().state == State.DONE }
        assertEquals("bytes=100000-", asked[1].header("Range"))
        val kept = d.copyOf(film, play) as Playable.Video
        assertArrayEquals(whole, File(java.net.URI(kept.url)).readBytes())
    }

    @Test fun pausedWaitsAndGoesOnWithoutLoadingPagesTwice() {
        val hold = CountDownLatch(1)
        val d = downloads(site { r -> if (r.url.encodedPath == "/e1/3.png" && hold.count > 0) hold.await(10, TimeUnit.SECONDS); say(r, byteArrayOf(7)) }) { _, p -> pages(p) }
        d.add(comic, parts.take(2), parts)
        waitFor("the third page") { asked.any { it.url.encodedPath == "/e1/3.png" } }
        d.pauseAll()
        hold.countDown()
        waitFor("paused") { d.list.value.all { it.state == State.PAUSED } }
        Thread.sleep(300)
        assertTrue(d.list.value.all { it.state == State.PAUSED })
        d.goOnAll()
        waitFor("all done") { d.list.value.all { it.state == State.DONE } }
        assertEquals(1, asked.count { it.url.encodedPath == "/e1/1.png" })
        assertFalse(d.list.value.any { it.problem.isNotEmpty() })
    }
}
