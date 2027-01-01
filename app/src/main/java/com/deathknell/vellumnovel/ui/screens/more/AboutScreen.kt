package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.BuildConfig
import com.deathknell.vellumnovel.data.work.AppUpdateState
import com.deathknell.vellumnovel.data.work.CareCenter
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.ListRow
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SecondButton
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.components.SwitchRow
import com.deathknell.vellumnovel.ui.components.VellumSheet

private const val REPO = "https://github.com/DeathKnell837/VellumNovel"
private const val APACHE = "https://www.apache.org/licenses/LICENSE-2.0"

private val WHATS_NEW = listOf(
    "Three sections, one app" to "Novels, Comics (manga and manhwa) and Watch (anime and films), each on its own tab with the same search, Library and Browse",
    "A look for each" to "Paper for novels, with the dark looks still in Appearance, Night Shelf for comics and Poster for shows and films",
    "A new icon" to "An open book with a play mark, on the home screen, the start screen and notifications",
    "Sources you switch" to "Free sources that own or license what they show, each with its own switch, plus repos by link",
    "18+" to "Off until you say you are 18 or older. Two public domain film sources, hidden everywhere while it is off",
    "A picture reader" to "One long strip for webtoons, or page by page, right to left for manga. Pinch or double tap to zoom",
    "A video player" to "Full screen, subtitles, speed, a small window when you leave, brightness and volume by sliding",
    "In your backup" to "Saved titles and where you stopped in Comics and Watch now go into the library backup"
)

/** How the app itself stands, and the button that brings a newer one. */
@Composable
internal fun AppUpdateCard(s: AppUpdateState, works: Boolean, on: Boolean, checkedAt: Long, onSwitch: (Boolean) -> Unit, onCheck: () -> Unit, onUpdate: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle("Updates")
        if (!works) {
            HelpText("This is the test app. It does not update itself.")
            return@Column
        }
        GroupCard {
            ListRow(
                when {
                    s.step == AppUpdateState.Step.CHECKING -> "Looking for a new version"
                    s.step == AppUpdateState.Step.LOADING -> "Getting version ${s.release?.version}, ${(s.part * 100).toInt()}%"
                    s.release != null -> "Version ${s.release.version} is here"
                    s.step == AppUpdateState.Step.CURRENT -> "You have the newest version"
                    else -> "Version ${BuildConfig.VERSION_NAME}"
                },
                subtitle = s.problem.ifEmpty { if (checkedAt > 0L) "Last look: ${whenText(checkedAt)}" else "Not looked yet" }
            )
            RowDivider()
            SwitchRow("Update by itself", on, onSwitch, subtitle = "Looks when you open the app, gets new versions on Wi-Fi, and asks before it installs them.")
        }
        val busy = s.step == AppUpdateState.Step.CHECKING || s.step == AppUpdateState.Step.LOADING || s.step == AppUpdateState.Step.INSTALLING
        if (s.release != null) MainButton("Update to ${s.release.version}", onUpdate, Modifier.fillMaxWidth(), enabled = !busy)
        else SecondButton("Look for a new version", onCheck, Modifier.fillMaxWidth())
    }
}

private class Part(val name: String, val by: String, val apache: Boolean = true, val asset: Boolean = false)

private val PARTS = listOf(
    Part("Android Jetpack and Compose", "The Android Open Source Project"),
    Part("Material icons", "Google"),
    Part("Kotlin and its libraries", "JetBrains"),
    Part("OkHttp", "Square"),
    Part("Coil", "Coil Contributors"),
    Part("quickjs-kt", "dokar3"),
    Part("QuickJS and the plugin helpers", "Fabrice Bellard, Charlie Gordon, cheerio and others", asset = true),
    Part("jsoup", "Jonathan Hedley", apache = false),
    Part("Media3 ExoPlayer", "The Android Open Source Project")
)

private const val JSOUP_LICENCE = """The MIT License

Copyright © 2009 - 2024 Jonathan Hedley (https://jsoup.org/)

Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE."""

@Composable
fun AboutScreen(onBack: () -> Unit, onMessage: (String) -> Unit, care: CareCenter? = null) {
    val browser = LocalUriHandler.current
    val assets = LocalContext.current.assets
    var licence by remember { mutableStateOf(false) }
    var helpers by remember { mutableStateOf(false) }
    val open: (String) -> Unit = { url ->
        runCatching { browser.openUri(url) }.onFailure { onMessage("No browser on this phone could open the page") }
    }

    BackPage(title = "About", onBack = onBack) {
        item(key = "app") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                Text("VellumNovel", style = MaterialTheme.typography.headlineLarge)
                Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                HelpText("One person's own novel reader, made for one phone. It has no ads and no account.")
            }
        }
        if (care != null) item(key = "updates") {
            val update by care.appUpdates.state.collectAsStateWithLifecycle()
            val notes by care.state.notes.collectAsStateWithLifecycle()
            AppUpdateCard(update, care.appUpdates.works, notes.appUpdates, notes.appCheckAt, care.appUpdates::setOn, care.appUpdates::checkNow, care.appUpdates::update)
        }
        item(key = "new") {
            Column {
                SectionTitle("What's new in ${BuildConfig.VERSION_NAME.substringBeforeLast('.')}")
                GroupCard {
                    WHATS_NEW.forEachIndexed { i, (title, text) ->
                        if (i > 0) RowDivider()
                        ListRow(title, subtitle = text)
                    }
                }
            }
        }
        item(key = "code") {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("How it is made")
                GroupCard {
                    ListRow("Source code", subtitle = "The whole app is open to read on GitHub", onClick = { open(REPO) })
                }
                HelpText("The novels, comics, series and films on every site belong to their makers, and each site has its own rules. Pepper&Carrot is by David Revoy, CC BY 4.0. The Blender films are by Blender Studio, CC BY. Word meanings come from dictionaryapi.dev, and missing covers and authors from Open Library.")
            }
        }
        item(key = "parts") {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("Built with")
                GroupCard {
                    PARTS.forEachIndexed { i, part ->
                        if (i > 0) RowDivider()
                        ListRow(
                            part.name,
                            subtitle = "${part.by}\n${if (part.asset) "Several open licences" else if (part.apache) "Apache License 2.0" else "MIT License"}",
                            onClick = { if (part.asset) helpers = true else if (part.apache) open(APACHE) else licence = true }
                        )
                    }
                }
            }
        }
    }

    if (helpers) {
        VellumSheet("Licences of the plugin parts", { helpers = false }) {
            // Long, so only the blocks on screen are drawn.
            val blocks = remember {
                listOf("QUICKJS.txt", "LICENSES.txt").flatMap { name ->
                    runCatching { assets.open("plugin-libs/$name").bufferedReader().use { it.readText() } }.getOrDefault("").split(Regex("\\r?\\n\\s*\\r?\\n"))
                }.filter { it.isNotBlank() }
            }
            LazyColumn(contentPadding = PaddingValues(horizontal = Dimens.Page, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(blocks) { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
    if (licence) {
        VellumSheet("Licence of jsoup", { licence = false }) {
            Text(
                JSOUP_LICENCE,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Dimens.Page, vertical = 8.dp)
            )
        }
    }
}
