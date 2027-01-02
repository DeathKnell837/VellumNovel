package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SectionTitle
import com.deathknell.vellumnovel.ui.navigation.Routes

internal class HelpItem(val question: String, val answer: String, val button: String, val route: String)

/** For people who write their own. Opens in the browser. */
internal const val STARTER_FILES = "https://github.com/DeathKnell837/VellumNovel/tree/main/repos"

internal val HELP: List<Pair<String, List<HelpItem>>> = listOf(
    "Adding books" to listOf(
        HelpItem(
            "How do I add the books on my phone?",
            "Open Add books and let the app look through your folders, or pick the files yourself. EPUB, FB2 and text files work. The app reads from its own copy, so your files stay as they are.",
            "Add books", MORE_IMPORT
        ),
        HelpItem(
            "Can I bring my list from another reader app?",
            "Yes. Make a backup file in QuickNovel or NeoQN, then choose it under Add books. Your list and your place in each novel come along. After that, Change source gives the novels their chapters.",
            "Add books", MORE_IMPORT
        ),
        HelpItem(
            "Can I change the source of many books at once?",
            "Yes. Hold a book in Library, select more or all of them, then tap More and Change source. Every sure match moves with your place and notes. You can leave the app while it works.",
            "Open Change source", Routes.FIND_SOURCES
        ),
        HelpItem(
            "How do I save a novel from a website?",
            "Search for it in Browse and add it to your library. You can also share a link from your browser to this app.",
            "Open Browse", Routes.DISCOVER
        ),
        HelpItem(
            "Can I delete books and their files together?",
            "Yes. Hold a book in Library, select the others, then tap More and Delete books and their files. The app shows how many files it found and asks before anything goes. Remove from library keeps the files.",
            "Open Library", Routes.LIBRARY
        ),
        HelpItem(
            "I have some books twice. What now?",
            "Clean up finds them and joins the two. The furthest place and all bookmarks and notes are kept.",
            "Open Clean up", Routes.CLEANUP
        )
    ),
    "Reading" to listOf(
        HelpItem(
            "How do I make the text bigger?",
            "Tap the page while you read, then tap Text. The book behind it changes at once. The same settings are here too, for all books.",
            "Open Reading settings", Routes.READING
        ),
        HelpItem(
            "How do I highlight or look up a word?",
            "Tap a paragraph twice. You can highlight it, write a note, look up a word or have it read to you from there.",
            "See what a tap does", Routes.READING
        ),
        HelpItem(
            "The text has odd signs or ads in it",
            "Text fixes takes care of most of that while you read. You can also change a word or a name yourself, in one book or in all of them.",
            "Open Text fixes", Routes.TEXT_FIXES
        )
    ),
    "NSFW sorting" to listOf(
        HelpItem(
            "How does the app know what is NSFW?",
            "It looks for explicit sexual scenes in the text of your books. That happens on your phone, nothing is sent anywhere. It goes by words, so it can be wrong.",
            "Open NSFW sorting", Routes.CONTENT
        ),
        HelpItem(
            "A book is in the wrong group",
            "Pick the right answer for it. Your answer always counts, also when the app sorts again.",
            "Check the books", Routes.CONTENT_REVIEW
        ),
        HelpItem(
            "Can I split up my NSFW books?",
            "Yes. Tap 18+ in Library and your categories show below it. You can rename, delete and add them, and say which words put a book in. To put books in yourself, hold one, tap the others and choose Category.",
            "Edit the categories", Routes.NSFW_KINDS
        ),
        HelpItem(
            "How do I hide those covers?",
            "You can blur or hide the covers of NSFW books in the whole app, and keep those books out of Recent and Browse.",
            "Open NSFW sorting", Routes.CONTENT
        )
    ),
    "Sources" to listOf(
        HelpItem(
            "Why does a site ask if I am human?",
            "Some sites let an app in only after a person has opened them. Open the site from the Sources page, pass its check yourself, then come back. It may ask again after some days.",
            "Open Sources", Routes.SOURCES
        ),
        HelpItem(
            "What is a plugin repo?",
            "A list of plugins that other people keep, and each plugin reads one site. Novels, Comics and Watch each have their own repos on the Sources page, and you can add another one by its link. Pick the plugins you want. A plugin can't see your library or your files. Backups don't hold plugins, so add them again on a new phone.",
            "Open Sources", Routes.SOURCES
        ),
        HelpItem(
            "Can I make my own plugin or source list?",
            "Yes. The app's page on GitHub has a guide, a starter list and two starter plugins to copy. Change them, then paste the Raw link of your file on the Sources page.",
            "Open the starter files", STARTER_FILES
        ),
        HelpItem(
            "A chapter does not load",
            "First see if you are online. If other chapters of the site don't load either, its check may be waiting for you, or the site is down. Chapters you saved before always open.",
            "Open Sources", Routes.SOURCES
        ),
        HelpItem(
            "Can the app tell me about new chapters?",
            "Yes, for online novels in your library. Choose how often it looks. New chapters are listed under Recent.",
            "Open New chapter checks", Routes.UPDATE_CHECKS
        )
    ),
    "Backup" to listOf(
        HelpItem(
            "What happens if I remove the app?",
            "Your library goes with it. Save a backup first and keep the file somewhere else than this phone.",
            "Open Backup", Routes.BACKUP
        ),
        HelpItem(
            "How do I move to a new phone?",
            "Save a backup here, copy the file to the new phone, install the app there and open the file on its Backup page.",
            "Open Backup", Routes.BACKUP
        )
    )
)

@Composable
fun HelpScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val web = LocalUriHandler.current
    val go: (String) -> Unit = { route -> if (route.startsWith("https://")) runCatching { web.openUri(route) } else onOpen(route) }
    BackPage(title = "Help", onBack = onBack) {
        HELP.forEach { (name, questions) ->
            item(key = name, contentType = "group") {
                Column(Modifier.padding(bottom = 8.dp)) {
                    SectionTitle(name)
                    GroupCard {
                        questions.forEachIndexed { i, item ->
                            if (i > 0) RowDivider()
                            Question(item, open == item.question, { open = if (open == item.question) null else item.question }, { go(item.route) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Question(item: HelpItem, isOpen: Boolean, onToggle: () -> Unit, onGo: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .semantics { stateDescription = if (isOpen) "Open" else "Closed" }
                .heightIn(min = 60.dp)
                .padding(horizontal = 18.dp, vertical = 12.dp)
        ) {
            Text(item.question, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Icon(
                if (isOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        AnimatedVisibility(isOpen) {
            Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 8.dp)) {
                Text(item.answer, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Pulled left so the words of the button line up with the answer.
                TextButton(onGo, Modifier.offset(x = (-12).dp).heightIn(min = Dimens.Touch)) { Text(item.button, style = MaterialTheme.typography.titleSmall) }
            }
        }
    }
}
