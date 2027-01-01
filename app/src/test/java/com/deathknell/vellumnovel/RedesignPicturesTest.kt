package com.deathknell.vellumnovel

import androidx.compose.runtime.Composable
import com.deathknell.vellumnovel.redesign.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Three styles to pick from for the whole app, drawn at 720x1612. Made-up titles and covers. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class RedesignPicturesTest : PictureTestBase() {
    private fun draw(name: String, screen: @Composable () -> Unit) { show { screen() }; settle(500); capture(name) }

    @Test fun styleA() {
        draw("a1_home") { AHome() }; draw("a2_browse") { ABrowse() }; draw("a3_title") { ATitle() }; draw("a4_reader") { AReader() }
        draw("a5_icon") { IconSheet("A · Night Shelf") { IconA(it) } }
    }

    @Test fun styleB() {
        draw("b1_home") { BHome() }; draw("b2_browse") { BBrowse() }; draw("b3_title") { BTitle() }; draw("b4_player") { BPlayer() }
        draw("b5_icon") { IconSheet("B · Paper") { IconB(it) } }
    }

    @Test fun styleC() {
        draw("c1_home") { CHome() }; draw("c2_browse") { CBrowse() }; draw("c3_title") { CTitle() }; draw("c4_reader") { CReader() }
        draw("c5_icon") { IconSheet("C · Poster") { IconC(it) } }
    }
}
