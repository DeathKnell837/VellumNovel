package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deathknell.vellumnovel.AppContainer
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.BookReading
import com.deathknell.vellumnovel.data.local.DayReading
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.ReadingStats
import com.deathknell.vellumnovel.ui.components.BackPage
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.LocalContentLook
import com.deathknell.vellumnovel.ui.components.NovelCover
import com.deathknell.vellumnovel.ui.components.RowDivider
import com.deathknell.vellumnovel.ui.components.SectionTitle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val CHART_DAYS = 7
private const val TOP_BOOKS = 5

@Composable
fun StatsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onMessage: (String) -> Unit
) {
    val dao = container.database.readingSessionDao()
    val today = remember { LocalDate.now() }
    val recent by remember { dao.observeDaysSince(today.minusDays(CHART_DAYS - 1L).toString()) }
        .collectAsStateWithLifecycle(initialValue = null)
    val dates by remember { dao.observeAllActiveDates() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val seconds by remember { dao.observeTotalSeconds() }.collectAsStateWithLifecycle(initialValue = 0L)
    val words by remember { dao.observeTotalWords() }.collectAsStateWithLifecycle(initialValue = 0L)
    val chapters by remember { dao.observeTotalChapters() }.collectAsStateWithLifecycle(initialValue = 0L)
    val books by remember { dao.observeMostRead(TOP_BOOKS * 4) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val finished by remember { container.database.novelDao().observeFinishedCount() }.collectAsStateWithLifecycle(initialValue = 0)
    val prefs by container.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())

    val nsfwIds = LocalContentLook.current.nsfwIds
    val shownBooks = remember(books, nsfwIds, prefs.content.hideNsfwInRecent) {
        books.filter { !prefs.content.hideNsfwInRecent || it.novelId !in nsfwIds }.take(TOP_BOOKS)
    }
    val days = remember(recent) { ReadingStats.lastDays(recent.orEmpty(), today, CHART_DAYS) }
    val streak = remember(dates) { ReadingStats.daysInARow(dates, today) }

    BackPage(title = "Reading stats", onBack = onBack) {
        if (recent == null) return@BackPage
        if (seconds <= 0L && dates.isEmpty()) {
            item(key = "empty") { NothingYet() }
            return@BackPage
        }
        item(key = "streak") { Streak(streak, days.last().seconds > 0) }
        item(key = "chart") {
            Column(Modifier.padding(top = 8.dp)) {
                SectionTitle("This week")
                DayChart(days, today)
            }
        }
        item(key = "totals") {
            Column(Modifier.padding(top = 8.dp)) {
            SectionTitle("In numbers")
            GroupCard {
                TotalRow("Today", days.last().seconds, days.last().words, days.last().chapters)
                RowDivider()
                TotalRow("Last 7 days", days.sumOf { it.seconds }, days.sumOf { it.words }, days.sumOf { it.chapters })
                RowDivider()
                TotalRow("All time", seconds, words, chapters)
                RowDivider()
                PlainRow("Finished books", "%,d".format(finished), "On your Finished shelf")
            }
            }
        }
        if (shownBooks.isNotEmpty()) {
            item(key = "books") {
                Column(Modifier.padding(top = 12.dp)) {
                    SectionTitle("Most read")
                    GroupCard {
                        shownBooks.forEachIndexed { i, book ->
                            if (i > 0) RowDivider()
                            BookRow(book)
                        }
                    }
                }
            }
        }
        item(key = "note") {
            HelpText("Time counts while a book is open on this phone. Words are worked out from that time, so they are a rough number.")
        }
    }
}

@Composable
private fun NothingYet() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 72.dp, start = 12.dp, end = 12.dp)
    ) {
        Icon(
            Icons.AutoMirrored.Rounded.MenuBook,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(48.dp)
        )
        Text("Nothing to count yet", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            "Open a book and read for a bit. Your time, chapters and days show up here.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun Streak(days: Int, readToday: Boolean) {
    val title = when (days) {
        0 -> "Welcome back"
        1 -> "1 day"
        else -> "$days days in a row"
    }
    val text = when {
        days == 0 -> "Your last reading day was a while ago."
        readToday -> "You have read today."
        else -> "You read yesterday, not yet today."
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(bottom = 4.dp)) {
        Text(title, style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TotalRow(label: String, seconds: Long, words: Long, chapters: Long) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp).semantics(mergeDescendants = true) {}
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(ReadingStats.time(seconds), style = MaterialTheme.typography.titleMedium)
            Text(
                if (seconds <= 0L) "No reading" else "${count(chapters, "chapter")}, about ${words(words)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End
            )
        }
    }
}

@Composable
private fun PlainRow(label: String, value: String, note: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp).semantics(mergeDescendants = true) {}
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

private fun count(n: Long, one: String): String = "%,d %s".format(n, if (n == 1L) one else one + "s")

private fun words(n: Long): String = when {
    n >= 1_000_000 -> "%.1f million words".format(n / 1_000_000f)
    n >= 1_000 -> "%,d words".format((n + 50) / 100 * 100)
    else -> count(n, "word")
}

private val LONG_DAY = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)

@Composable
private fun DayChart(days: List<DayReading>, today: LocalDate) {
    var selected by remember { mutableIntStateOf(days.lastIndex) }
    val most = days.maxOf { it.seconds }.coerceAtLeast(60L)
    val strong = MaterialTheme.colorScheme.primary
    val quiet = MaterialTheme.colorScheme.secondary
    val day = days[selected.coerceIn(days.indices)]
    GroupCard {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                "${dayName(day.dateIso, today)}: ${if (day.seconds <= 0L) "no reading" else ReadingStats.time(day.seconds)}",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 4.dp).clearAndSetSemantics {}
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                days.forEachIndexed { i, d ->
                    val date = LocalDate.parse(d.dateIso)
                    val isSelected = i == selected
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .selectable(selected = isSelected, role = Role.Button) { selected = i }
                            .clearAndSetSemantics {
                                contentDescription = "${date.format(LONG_DAY)}, ${if (d.seconds <= 0L) "no reading" else ReadingStats.time(d.seconds)}"
                            }
                            .padding(vertical = 4.dp)
                    ) {
                        Box(contentAlignment = Alignment.BottomCenter, modifier = Modifier.height(112.dp)) {
                            val share = d.seconds.toFloat() / most
                            Box(
                                Modifier
                                    .width(26.dp)
                                    .height(if (d.seconds <= 0L) 3.dp else (112 * share).coerceAtLeast(6f).dp)
                                    .background(
                                        when {
                                            d.seconds <= 0L -> MaterialTheme.colorScheme.outlineVariant
                                            isSelected -> strong
                                            else -> quiet.copy(alpha = 0.55f)
                                        },
                                        RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp, bottomStart = 2.dp, bottomEnd = 2.dp)
                                    )
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) strong else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

private fun dayName(iso: String, today: LocalDate): String {
    val date = LocalDate.parse(iso)
    return when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(LONG_DAY)
    }
}

@Composable
private fun BookRow(book: BookReading) {
    val novel = remember(book) {
        NovelEntity(
            id = book.novelId, sourceId = "", externalId = "", title = book.title,
            coverUrl = book.coverUrl, localCoverPath = book.localCoverPath
        )
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
        NovelCover(novel, Modifier.size(width = 40.dp, height = 60.dp), cornerRadius = 6.dp, compactThumbnail = true)
        Spacer(Modifier.width(14.dp))
        Text(
            book.title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(12.dp))
        Text(ReadingStats.time(book.seconds), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
