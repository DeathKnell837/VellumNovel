package com.deathknell.vellumnovel

import android.graphics.Bitmap
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.drawToBitmap
import androidx.test.core.app.ApplicationProvider
import com.deathknell.vellumnovel.data.local.AppThemeMode
import com.deathknell.vellumnovel.ui.components.ContentLook
import com.deathknell.vellumnovel.ui.components.LocalContentLook
import com.deathknell.vellumnovel.ui.navigation.VellumBottomBar
import com.deathknell.vellumnovel.ui.theme.VellumNovelTheme
import org.junit.Rule
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Draws real screens at the size of the reader's phone, 720x1612 at 320 dpi, and saves PNGs in
 * app/build/pictures. Subclasses need @RunWith(RobolectricTestRunner::class),
 * @GraphicsMode(GraphicsMode.Mode.NATIVE) and
 * @Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class),
 * and a class name that contains "Pictures".
 */
abstract class PictureTestBase {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    protected val app: VellumApplication by lazy { ApplicationProvider.getApplicationContext() }
    protected val container: AppContainer get() = app.container

    private var content by mutableStateOf<@Composable () -> Unit>({})
    private var look by mutableStateOf(ContentLook())
    private var theme by mutableStateOf(AppThemeMode.OBSIDIAN_INK)
    private var tab by mutableStateOf<String?>(null)
    private var generation by mutableIntStateOf(0)
    private var started = false

    /** Shows [screen]. With [selectedTab] the bottom bar is drawn under it as in the app. */
    protected fun show(
        selectedTab: String? = null,
        contentLook: ContentLook = ContentLook(),
        themeMode: AppThemeMode = AppThemeMode.OBSIDIAN_INK,
        screen: @Composable () -> Unit
    ) {
        compose.runOnUiThread {
            tab = selectedTab
            look = contentLook
            theme = themeMode
            content = screen
            generation++
        }
        if (!started) {
            started = true
            compose.mainClock.autoAdvance = false
            compose.setContent {
                VellumNovelTheme(themeMode = theme) {
                    CompositionLocalProvider(LocalContentLook provides look) {
                        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                            Column(Modifier.fillMaxSize()) {
                                Box(Modifier.weight(1f)) { key(generation) { content() } }
                                tab?.let { VellumBottomBar(currentRoute = it, onSelect = {}) }
                            }
                        }
                    }
                }
            }
        }
        settle()
    }

    protected fun settle(ms: Long = 600L) {
        repeat((ms / 80L).coerceAtLeast(1L).toInt()) {
            shadowOf(Looper.getMainLooper()).idleFor(80L, TimeUnit.MILLISECONDS) // covers fade in by the phone's own clock
            compose.mainClock.advanceTimeBy(80L)
            Thread.sleep(12L) // lets Room and DataStore answer from their own threads
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    protected fun waitForText(text: String, timeoutMs: Long = 25_000L) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            settle(80L)
            val found = runCatching {
                compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
            if (found) return
        }
        runCatching { capture("failed_" + text.lowercase().filter { it.isLetterOrDigit() }.take(20)) }
        // What everybody was busy with, beside the picture.
        val cwd = File(System.getProperty("user.dir") ?: ".")
        File(if (cwd.name == "app") cwd else File(cwd, "app"), "build/pictures/failed_${text.lowercase().filter { it.isLetterOrDigit() }.take(20)}.txt").printWriter().use { out ->
            org.robolectric.shadows.ShadowLog.getLogs().takeLast(60).forEach { out.println("${it.tag}: ${it.msg} ${it.throwable?.stackTraceToString()?.take(1500).orEmpty()}") }
            Thread.getAllStackTraces().forEach { (t, at) ->
                if (at.any { "vellumnovel" in it.className || "sqlite" in it.className || "room" in it.className }) out.println("${t.name} ${t.state}\n" + at.take(40).joinToString("\n") { "    $it" })
            }
        }
        error("Never saw the text '$text'")
    }

    protected fun scrollTo(text: String) {
        // performScrollToNode waits for a clock that these tests hold still.
        for (i in 0..60) {
            if (runCatching { compose.onAllNodes(hasScrollToIndexAction())[0].performScrollToIndex(i) }.isFailure) break
            settle(160L)
            // Rows just below the edge are there already, but nobody can tap them yet.
            if (compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().any { it.boundsInRoot.height > 0f && it.boundsInRoot.bottom < 1_450f }) break
        }
        settle()
    }

    /** For a row further down the page that may still be on its way: looks from the top again until it is there. */
    protected fun reach(text: String, timeoutMs: Long = 25_000L) {
        val end = System.currentTimeMillis() + timeoutMs
        do {
            if (compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().any { it.boundsInRoot.height > 0f && it.boundsInRoot.bottom < 1_450f }) return
            scrollTo(text)
        } while (System.currentTimeMillis() < end)
        waitForText(text, 200L)
    }

    /** Saves app/build/pictures/[name].png */
    protected fun capture(name: String) {
        settle(400L)
        val cwd = File(System.getProperty("user.dir") ?: ".")
        val dir = File(if (cwd.name == "app") cwd else File(cwd, "app"), "build/pictures").apply { mkdirs() }
        compose.runOnUiThread {
            val bmp = compose.activity.window.decorView.drawToBitmap(Bitmap.Config.ARGB_8888)
            FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
