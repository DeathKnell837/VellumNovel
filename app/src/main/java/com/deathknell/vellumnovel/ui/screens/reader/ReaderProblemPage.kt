package com.deathknell.vellumnovel.ui.screens.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.reader.ReaderProblem
import com.deathknell.vellumnovel.ui.components.MainButton
import com.deathknell.vellumnovel.ui.components.SecondButton

internal enum class NextStep(val label: String) {
    TRY_AGAIN("Try again"),
    OPEN_SITE("Open the site"),
    BOOK_PAGE("Back to the book"),
    LEAVE("Go back")
}

internal class ProblemWords(val title: String, val text: String, val step: NextStep)

/** What to say about a problem, and the one thing that helps. */
internal fun wordsFor(problem: ReaderProblem): ProblemWords {
    val site = problem.site.ifBlank { "The site" }
    val hasPage = problem.url.startsWith("http")
    return when (problem.kind) {
        ReaderProblem.Kind.BOOK_GONE -> ProblemWords("This book is not in the app any more", "It was removed. You can add it again from your library.", NextStep.LEAVE)
        ReaderProblem.Kind.NO_CHAPTERS -> ProblemWords("No chapters yet", "The app has no chapters for this book. Its page can look for them.", NextStep.BOOK_PAGE)
        ReaderProblem.Kind.NEEDS_FILE -> ProblemWords("This book needs its file", "Only the title is saved. Add the book's file on its page to read it here.", NextStep.BOOK_PAGE)
        ReaderProblem.Kind.OFFLINE -> ProblemWords("This chapter is not on your phone yet", "$site can't be reached right now. Check your internet, then try again.", NextStep.TRY_AGAIN)
        ReaderProblem.Kind.SLOW_SITE -> ProblemWords("$site is not answering", "It may be busy. Wait a minute, then try again.", NextStep.TRY_AGAIN)
        ReaderProblem.Kind.SITE_CHECK ->
            if (problem.adultQuestion) ProblemWords("$site asks about adult works", "This one is marked for adults. Open the site, answer its question, then tap Done.", NextStep.OPEN_SITE)
            else ProblemWords("$site wants to know you are a person", "Open the site, do its check by hand, then close it. The chapter loads after that.", NextStep.OPEN_SITE)
        ReaderProblem.Kind.LOCKED -> ProblemWords("This chapter is locked", "$site asks for a sign-in or payment to read it. You can look on the site itself.", if (hasPage) NextStep.OPEN_SITE else NextStep.BOOK_PAGE)
        ReaderProblem.Kind.REFUSED ->
            if (hasPage) ProblemWords("$site refused the app", "It didn't say why, and it didn't ask for a sign-in or payment. The chapter may still open on the site itself.", NextStep.OPEN_SITE)
            else ProblemWords("$site refused the app", "It didn't say why. On the book's page you can move the book to another source.", NextStep.BOOK_PAGE)
        ReaderProblem.Kind.EMPTY ->
            if (hasPage) ProblemWords("This chapter has no text", "The page may hold only a picture, or be locked. You can look on the site itself.", NextStep.OPEN_SITE)
            else ProblemWords("This chapter has no text", "The book's file has nothing here. It may be a picture page. The next chapter should work.", NextStep.BOOK_PAGE)
        ReaderProblem.Kind.PAGE_GONE -> ProblemWords("This chapter is gone from $site", "The author may have taken it down. On the book's page you can move the book to another source.", NextStep.BOOK_PAGE)
        ReaderProblem.Kind.SOURCE_GONE -> ProblemWords("The app no longer reads from $site", "Chapters already on your phone still open. For the rest, move the book to another source on its page.", NextStep.BOOK_PAGE)
        ReaderProblem.Kind.UNKNOWN -> ProblemWords("The chapter could not be opened", "Something went wrong while loading it. Try again in a moment.", NextStep.TRY_AGAIN)
    }
}

private fun iconFor(kind: ReaderProblem.Kind): ImageVector = when (kind) {
    ReaderProblem.Kind.OFFLINE -> Icons.Rounded.CloudOff
    ReaderProblem.Kind.SLOW_SITE -> Icons.Rounded.HourglassEmpty
    ReaderProblem.Kind.SITE_CHECK -> Icons.Rounded.VerifiedUser
    ReaderProblem.Kind.LOCKED -> Icons.Rounded.Lock
    ReaderProblem.Kind.REFUSED -> Icons.Rounded.Block
    ReaderProblem.Kind.PAGE_GONE, ReaderProblem.Kind.SOURCE_GONE -> Icons.Rounded.LinkOff
    else -> Icons.AutoMirrored.Rounded.MenuBook
}

@Composable
internal fun ProblemPage(state: ReaderState, problem: ReaderProblem, onBack: () -> Unit) {
    val words = wordsFor(problem)
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 120.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(iconFor(problem.kind), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(44.dp))
        Spacer(Modifier.height(20.dp))
        Text(words.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(10.dp))
        Text(words.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(28.dp))
        MainButton(
            words.step.label,
            {
                when (words.step) {
                    NextStep.TRY_AGAIN -> state.retry()
                    NextStep.OPEN_SITE -> state.siteDialog = true
                    NextStep.BOOK_PAGE, NextStep.LEAVE -> onBack()
                }
            },
            Modifier.fillMaxWidth()
        )
        if (state.hasBook) {
            Spacer(Modifier.height(12.dp))
            SecondButton("Back to where you were", { state.dismissProblem() }, Modifier.fillMaxWidth())
        }
    }
}
