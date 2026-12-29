package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.ui.navigation.Routes
import com.deathknell.vellumnovel.ui.screens.LibraryScreen
import com.deathknell.vellumnovel.ui.screens.more.MoreScreen
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h806dp-xhdpi", application = VellumApplication::class)
class ShellPicturesTest : PictureTestBase() {

    @Test
    fun more() {
        show(Routes.MORE) { MoreScreen(container, onOpen = {}) }
        capture("more")
    }

    @Test
    fun library() {
        runBlocking { DemoLibrary.seed(container.database, 195) }
        show(Routes.LIBRARY) { LibraryScreen(container, {}, { _, _ -> }, {}, {}, {}) }
        waitForText("The Ashen")
        capture("library")
    }
}
