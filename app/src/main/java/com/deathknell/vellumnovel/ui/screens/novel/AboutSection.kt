package com.deathknell.vellumnovel.ui.screens.novel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.edits.ShownTags
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.GroupCard
import com.deathknell.vellumnovel.ui.components.HelpText
import com.deathknell.vellumnovel.ui.components.NovelCover
import com.deathknell.vellumnovel.ui.components.SectionTitle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun AboutSection(ui: NovelPageUi, on: NovelPageActions, modifier: Modifier = Modifier) {
    val novel = ui.novel
    val stats = ui.stats
    Column(modifier = modifier.fillMaxWidth().padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(modifier = Modifier.padding(horizontal = Dimens.Page), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val words = maxOf(ui.chapters?.words ?: 0L, stats?.wordCount ?: 0L)
            val count = maxOf(ui.chapters?.size ?: 0, novel.totalChapters)
            SectionTitle("This book")
            GroupCard {
                ShownTags.seriesOf(novel.tags)?.let { Fact("Series", it) }
                if (count > 0) Fact("Chapters", numberText(count.toLong()))
                ui.chapters?.readCount?.takeIf { it > 0 }?.let { Fact("Read so far", numberText(it.toLong())) }
                if (words > 0) {
                    Fact("Words", numberText(words))
                    Fact("Time to read it all", readingTimeText(words))
                }
                Fact(if (ui.site.online) "Comes from" else "Kept", ui.site.name)
                ui.fileName?.takeIf { it.isNotBlank() }?.let { Fact("File", it) }
                if (novel.inLibrary) Fact("Added", dayText(novel.addedAt))
                if (novel.lastReadAt > 0L) Fact("Last read", dayText(novel.lastReadAt))
            }
            HelpText(ratingText(ui.rating) + " You can change that in the menu.")

            SectionTitle("Your notes", modifier = Modifier.padding(top = 12.dp), actionLabel = if (novel.userNotes.isBlank()) "Add" else "Edit", onAction = on.openNotes)
            if (novel.userNotes.isBlank()) HelpText("Nothing written yet.")
            else Text(novel.userNotes.trim(), style = MaterialTheme.typography.bodyLarge)

            if (!stats?.contentWarnings.isNullOrEmpty()) {
                SectionTitle("The author warns about", modifier = Modifier.padding(top = 12.dp))
                Text(stats!!.contentWarnings.joinToString(", "), style = MaterialTheme.typography.bodyLarge)
            }

            val hasNumbers = stats != null && (stats.views > 0 || stats.followers > 0 || stats.favorites > 0 || stats.ratingCount > 0)
            if (hasNumbers || !stats?.advancedScores.isNullOrEmpty()) {
                SectionTitle("On ${ui.site.name}", modifier = Modifier.padding(top = 12.dp))
                GroupCard {
                    if (stats!!.views > 0) Fact("Times opened", numberText(stats.views))
                    if (stats.followers > 0) Fact("Followers", numberText(stats.followers))
                    if (stats.favorites > 0) Fact("Favorites", numberText(stats.favorites))
                    if (stats.ratingCount > 0) Fact("Ratings", numberText(stats.ratingCount.toLong()))
                    stats.advancedScores.forEach { (name, score) -> Score(name, score) }
                }
            }
        }
        val similar = stats?.similarNovels.orEmpty()
        if (similar.isNotEmpty()) {
            SectionTitle("Similar novels", modifier = Modifier.padding(start = Dimens.Page, end = Dimens.Page, top = 12.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = Dimens.Page), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(similar.distinctBy { it.id }, key = { it.id }) { SimilarNovel(it) { on.openSimilar(it) } }
            }
        }
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Score(name: String, score: Float) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text("%.1f of 5".format(score), style = MaterialTheme.typography.bodyLarge)
        }
        LinearProgressIndicator(progress = { (score / 5f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun SimilarNovel(novel: NovelEntity, onOpen: () -> Unit) {
    Column(
        modifier = Modifier.width(120.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpen).padding(bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        NovelCover(novel, modifier = Modifier.fillMaxWidth().height(176.dp))
        Text(novel.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (novel.rating > 0f) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Rounded.Star, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Text("%.1f".format(novel.rating), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private fun dayText(time: Long): String = SimpleDateFormat("d MMMM yyyy", Locale.ENGLISH).format(Date(time))
