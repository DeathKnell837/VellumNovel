package com.deathknell.vellumnovel.ui.screens.media

import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import com.deathknell.vellumnovel.data.media.MediaCoverStore
import com.deathknell.vellumnovel.data.media.MediaItem
import com.deathknell.vellumnovel.data.media.MediaKind
import java.io.File

/** Pictures are tall like a book cover, videos wide like a screen. */
fun MediaKind.coverRatio(): Float = if (isVideo) 16f / 9f else 2f / 3f

@Composable
fun MediaCover(
    item: MediaItem,
    ratio: Float,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    coverStore: MediaCoverStore? = null,
    newBadgeCount: Int = 0
) {
    val context = LocalContext.current
    val savedFile = coverStore?.localFile(item.key)
    val model: Any? = remember(savedFile, item.cover) {
        when {
            savedFile != null -> savedFile
            item.cover.startsWith("/") -> File(item.cover)
            item.cover.isNotBlank() -> item.cover
            else -> null
        }
    }
    val req = remember(model, ratio, item.key) {
        if (model == null) null
        else {
            val (w, h) = if (ratio > 1f) 480 to 270 else 320 to 480
            val builder = ImageRequest.Builder(context)
                .data(model)
                .size(w, h)
                .precision(Precision.INEXACT)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
            if (model is String) {
                val stableKey = MediaCoverStore.stableCacheKey(model)
                builder.diskCacheKey(stableKey).memoryCacheKey("m:$stableKey")
            }
            builder.build()
        }
    }
    Box(
        modifier = modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center
    ) {
        Text(
            item.title.take(1).uppercase(),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (req != null) {
            AsyncImage(
                model = req,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onSuccess = { state ->
                    if (coverStore != null && model is String && savedFile == null) {
                        (state.result.drawable as? BitmapDrawable)?.bitmap?.let { bmp ->
                            coverStore.saveFromBitmap(item.key, bmp)
                        }
                    }
                }
            )
        }
        if (newBadgeCount > 0) {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
            ) {
                Text(
                    if (newBadgeCount > 99) "99+ new" else "$newBadgeCount new",
                    color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
        }
        if (progress != null && progress > 0f) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(4.dp).align(Alignment.BottomCenter),
                drawStopIndicator = {}
            )
        }
    }
}

/** A cover with its title under it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaTile(
    item: MediaItem,
    ratio: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    line: String? = null,
    width: Dp? = null,
    progress: Float? = null,
    coverStore: MediaCoverStore? = null,
    newBadgeCount: Int = 0
) {
    Column(
        modifier = modifier.then(if (width != null) Modifier.width(width) else Modifier).clip(RoundedCornerShape(12.dp)).combinedClickable(onLongClick = onLongClick, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        MediaCover(item, ratio, progress = progress, coverStore = coverStore, newBadgeCount = newBadgeCount)
        Text(
            item.title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        val sub = line ?: item.yearLine.takeIf { it.isNotBlank() }
        if (!sub.isNullOrBlank()) {
            Text(
                sub,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp, vertical = 0.dp)
            )
        }
    }
}

/** Some sources give a whole date, or a date with a time. The year is enough on a tile. */
internal val MediaItem.yearLine: String
    get() = if (WHOLE_DATE.containsMatchIn(year)) year.take(4) else year

private val WHOLE_DATE = Regex("^\\d{4}-\\d{2}-\\d{2}")
