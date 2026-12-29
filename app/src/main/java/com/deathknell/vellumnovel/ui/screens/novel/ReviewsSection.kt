package com.deathknell.vellumnovel.ui.screens.novel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.sources.NovelReview
import com.deathknell.vellumnovel.ui.components.Dimens
import com.deathknell.vellumnovel.ui.components.Notice
import com.deathknell.vellumnovel.ui.components.SecondButton

internal fun LazyListScope.reviewItems(reviews: ReviewsUi, siteName: String, on: NovelPageActions) {
    items(reviews.items, key = { "review_${it.id}" }, contentType = { "review" }) { review ->
        ReviewCard(review, Modifier.padding(horizontal = NovelSide, vertical = 6.dp))
    }
    item(key = "reviews_end", contentType = "reviews_end") {
        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = NovelSide, vertical = 14.dp), contentAlignment = Alignment.Center) {
            val state = reviews.state
            when {
                reviews.loading -> CircularProgressIndicator(modifier = Modifier.padding(20.dp))
                state is SiteState.NeedsCheck -> SiteCheckNotice(state, hasChapters = false, onOpen = on.openCheck)
                state == SiteState.NoAnswer -> Notice(
                    text = "$siteName didn't answer, so the reviews can't be shown. Check your internet and try again.",
                    actionLabel = "Try again",
                    onAction = { on.loadReviews(reviews.items.isEmpty()) }
                )
                reviews.items.isEmpty() && reviews.loadedOnce -> Text(
                    "Nobody has reviewed this novel on $siteName yet.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                reviews.mayHaveMore -> SecondButton("More reviews", { on.loadReviews(false) }, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun ReviewCard(review: NovelReview, modifier: Modifier = Modifier) {
    var spoilersOpen by rememberSaveable(review.id) { mutableStateOf(false) }
    var whole by rememberSaveable(review.id) { mutableStateOf(false) }
    var longer by rememberSaveable(review.id) { mutableStateOf(false) }
    val hidden = review.containsSpoilers && !spoilersOpen
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(Dimens.CardRadius), modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(review.author.ifBlank { "A reader" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (review.dateText.isNotBlank()) {
                        Text(review.dateText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (review.rating5 > 0f) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Rounded.Star, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text("%.1f of 5".format(review.rating5), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            if (hidden) {
                Text("This review gives away parts of the story.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { spoilersOpen = true }, contentPadding = PaddingValues(0.dp)) { Text("Show it anyway") }
            } else {
                if (review.title.isNotBlank()) Text(review.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    review.body.trim(),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = if (whole) Int.MAX_VALUE else 8,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (!whole && it.hasVisualOverflow) longer = true }
                )
                if (review.subScores.isNotEmpty()) {
                    Text(
                        review.subScores.joinToString(", ") { (name, score) -> "$name %.1f".format(score) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (longer) TextButton(onClick = { whole = !whole }, contentPadding = PaddingValues(0.dp)) { Text(if (whole) "Show less" else "Show more") }
                else Box(Modifier.padding(bottom = 4.dp))
            }
        }
    }
}
