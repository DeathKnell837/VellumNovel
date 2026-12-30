package com.deathknell.vellumnovel

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.view.drawToBitmap
import com.deathknell.vellumnovel.data.work.AppRelease
import com.deathknell.vellumnovel.data.work.AppReleases
import com.deathknell.vellumnovel.data.work.AppUpdateState
import com.deathknell.vellumnovel.data.work.AppUpdateState.Step
import com.deathknell.vellumnovel.data.work.AppUpdates
import com.deathknell.vellumnovel.data.work.CareState
import com.deathknell.vellumnovel.ui.components.AppUpdateDialog
import com.deathknell.vellumnovel.ui.components.asksAboutUpdate
import com.deathknell.vellumnovel.ui.screens.more.AppUpdateCard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.security.MessageDigest

/** New versions of the app itself, with a releases page of our own. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class AppUpdatesPicturesTest : PictureTestBase() {
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val apk = ByteArray(400_000) { (it * 31).toByte() }
    private var clock = 1_800_000_000_000L
    private val folder get() = File(app.cacheDir, "app_update")

    @Before fun start() {
        server.start()
        app.getSharedPreferences("care", 0).edit().clear().commit()
        folder.deleteRecursively()
    }

    @After fun stop() {
        scope.cancel()
        server.shutdown()
    }

    private fun digest(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun page(version: String, print: String = digest(apk), host: String = server.url("/files/").toString()) = """{"tag_name":"v$version","draft":false,"prerelease":false,
        "body":"## What's Changed\n* **Faster** search\n* Fix by @x in https://github.com/x\n\n**Full Changelog**: https://github.com/a",
        "assets":[{"name":"SHA256SUMS.txt","browser_download_url":"${host}SHA256SUMS.txt","size":89},
        {"name":"VellumNovel-v$version.apk","browser_download_url":"${host}app.apk","size":${apk.size},"digest":"sha256:$print"}]}"""

    private fun updates(wifi: Boolean = true, fits: Boolean = true, state: CareState = CareState(app)) = AppUpdates(
        app, state, scope, server.url("/latest").toString(), server.url("/files/").toString(), "2.3.0", works = true,
        onWifi = { wifi }, fits = { fits }, now = { clock }
    )

    private fun until(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 8_000
        while (!check() && System.currentTimeMillis() < end) Thread.sleep(10)
        assertTrue(what, check())
    }

    private fun serve(vararg answers: MockResponse) = answers.forEach(server::enqueue)
    private fun text(s: String) = MockResponse().setBody(s)
    private fun file(b: ByteArray = apk) = MockResponse().setBody(Buffer().write(b))

    @Test fun versionsAndNotes() {
        assertTrue(AppReleases.isNewer("2.10.0", "2.9.3"))
        assertTrue(AppReleases.isNewer("3.0", "2.9.3"))
        for (v in listOf("2.3.0", "2.2.9", "2.3", "", "next", "2.4.0-beta")) assertFalse(v, AppReleases.isNewer(v, "2.3.0"))
        val files = server.url("/files/").toString()
        val r = AppReleases.newer(page("2.4.0"), "2.3.0", files)!!
        assertEquals("- Faster search", r.notes)
        assertEquals(apk.size.toLong(), r.bytes)
        assertNull("a file from anywhere else is not offered", AppReleases.newer(page("2.4.0", host = "https://elsewhere.example/"), "2.3.0", files))
        assertNull(AppReleases.newer(page("2.4.0").replace("\"prerelease\":false", "\"prerelease\":true"), "2.3.0", files))
    }

    @Test fun onWifiItIsReadyByItselfAndRemembered() {
        serve(text(page("2.4.0")), file())
        val u = updates()
        u.appOpened()
        until("ready") { u.state.value.step == Step.READY }
        assertEquals(digest(apk), digest(File(folder, "VellumNovel-2.4.0.apk").readBytes()))
        assertFalse("nothing installs by itself", u.state.value.wanted)
        assertTrue(app.packageManager.packageInstaller.mySessions.isEmpty())

        val again = updates()
        again.appOpened()
        until("known at the next start") { again.state.value.step == Step.READY }
        assertEquals("and the page was not asked again", 2, server.requestCount)
        assertTrue(asksAboutUpdate(again.state.value, later = ""))
        again.later()
        assertFalse(asksAboutUpdate(again.state.value, later = CareState(app).notes.value.appLater))
        assertTrue("a newer one asks again", asksAboutUpdate(again.state.value, later = "2.3.9"))

        clock += 7 * 3_600_000L
        serve(text(page("2.3.0")))
        again.appOpened()
        until("the page took it back") { again.state.value.step == Step.CURRENT }
        assertFalse("and the file is gone", folder.exists())
    }

    @Test fun onMobileDataItAsksFirst() {
        serve(text(page("2.4.0")))
        val u = updates(wifi = false)
        u.appOpened()
        until("found") { u.state.value.step == Step.FOUND }
        assertEquals(1, server.requestCount)
        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        serve(file())
        u.update()
        until("handed to Android") { app.packageManager.packageInstaller.mySessions.isNotEmpty() }
        assertEquals(Step.INSTALLING, u.state.value.step)
        assertEquals(app.packageName, app.packageManager.packageInstaller.mySessions.single().appPackageName)
        u.appOpened()
        assertEquals("back without an answer means no", Step.READY, u.state.value.step)
    }

    @Test fun aWrongFileIsThrownAway() {
        for ((print, body, fits) in listOf(Triple(digest(byteArrayOf(1)), apk, true), Triple(digest(apk), apk.copyOf(1000), true), Triple(digest(apk), apk, false))) {
            app.getSharedPreferences("care", 0).edit().clear().commit()
            serve(text(page("2.4.0", print)))
            val u = updates(wifi = false, fits = fits)
            u.appOpened()
            until("found") { u.state.value.step == Step.FOUND }
            serve(file(body))
            u.update()
            until("refused") { u.state.value.problem.isNotEmpty() }
            assertEquals(Step.FOUND, u.state.value.step)
            assertTrue("no file stays", folder.listFiles().orEmpty().isEmpty())
        }
    }

    @Test fun aLookThatFailsStaysQuietUnlessAskedFor() {
        serve(MockResponse().setResponseCode(403))
        val u = updates()
        u.appOpened()
        until("asked") { server.requestCount == 1 }
        Thread.sleep(150)
        assertEquals(AppUpdateState(), u.state.value)
        serve(MockResponse().setResponseCode(403))
        u.checkNow()
        until("said") { u.state.value.problem.isNotEmpty() }
        assertNull(CareState(app).notes.value.appRelease)
        val off = CareState(app).apply { update { it.copy(appUpdates = false) } }
        updates(state = off).appOpened()
        Thread.sleep(150)
        assertEquals("switched off asks nothing", 2, server.requestCount)
    }

    private val release = AppRelease("2.4.0", "https://x", 7_300_000L, notes = "- A faster search\n- Covers load sooner\n- Fixed: the reader jumped back a page")

    /** A dialog has a window of its own. */
    private fun captureDialog(name: String) {
        settle()
        compose.runOnUiThread {
            val picture = ShadowDialog.getLatestDialog().window!!.decorView.drawToBitmap()
            val cwd = File(System.getProperty("user.dir") ?: ".")
            File(if (cwd.name == "app") cwd else File(cwd, "app"), "build/pictures").apply { mkdirs() }
                .resolve("$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun pictures() {
        fun dialog(s: AppUpdateState) = show { AppUpdateDialog(s, {}, {}, {}) }
        dialog(AppUpdateState(Step.READY, release)); captureDialog("update-ready")
        dialog(AppUpdateState(Step.LOADING, release, 0.4f, true)); captureDialog("update-loading")
        show {
            Column(Modifier.padding(20.dp)) {
                AppUpdateCard(AppUpdateState(Step.READY, release), true, true, System.currentTimeMillis(), {}, {}, {})
                AppUpdateCard(AppUpdateState(Step.CURRENT), true, true, System.currentTimeMillis(), {}, {}, {})
            }
        }
        capture("update-about")
    }
}
