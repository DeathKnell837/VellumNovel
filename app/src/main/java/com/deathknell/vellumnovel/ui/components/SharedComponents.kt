package com.deathknell.vellumnovel.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Castle
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.NsfwCoverMode
import com.deathknell.vellumnovel.ui.theme.coverFallbackPalette
import java.io.File

/**
 * Zero-jank cover component: renders deterministic typographic fallback behind a fixed-size
 * AsyncImage (no SubcomposeLayout, no main-thread File.exists()!).
 */
@Composable
fun NovelCover(
    novel: NovelEntity,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp,
    showBadges: Boolean = false,
    compactThumbnail: Boolean = false
) {
    val context = LocalContext.current
    val (c1, c2) = remember(novel.title) { coverFallbackPalette(novel.title) }
    val model: Any? = remember(novel.localCoverPath, novel.coverUrl) {
        when {
            !novel.localCoverPath.isNullOrBlank() -> File(novel.localCoverPath)
            !novel.coverUrl.isNullOrBlank() -> novel.coverUrl
            else -> null
        }
    }
    val look = LocalContentLook.current
    val coverMode = if (novel.id in look.nsfwIds) look.coverMode else NsfwCoverMode.SHOW
    val request = remember(model, coverMode) {
        when {
            model == null || coverMode == NsfwCoverMode.HIDE -> null
            // A 10 pixel copy stretched to full size reads as a blur and costs a slow phone nothing.
            coverMode == NsfwCoverMode.BLUR -> ImageRequest.Builder(context)
                .data(model)
                .size(10, 15)
                .precision(Precision.EXACT)
                .memoryCacheKey("blur:$model")
                .build()
            else -> ImageRequest.Builder(context)
                .data(model)
                .size(280, 420)
                .precision(Precision.INEXACT)
                .crossfade(160)
                .build()
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(Brush.linearGradient(listOf(c1, c2)))
            .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f), RoundedCornerShape(cornerRadius))
    ) {
        CoverFallbackArt(novel.title, novel.author, compactThumbnail)

        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = novel.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (showBadges) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (novel.unreadChapters > 0 && novel.totalChapters > 0) {
                    val label = if (novel.unreadChapters > 999) "999+" else "${novel.unreadChapters}"
                    Surface(color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = label,
                            color = MaterialTheme.colorScheme.onPrimary,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                } else if (novel.downloadedChapters > 0) {
                    Surface(color = Color.Black.copy(alpha = 0.72f), shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = "${novel.downloadedChapters}",
                            color = Color(0xFFF5EFE6),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CoverFallbackArt(title: String, author: String, compact: Boolean) {
    val initial = title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "V"
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(if (compact) 4.dp else 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(
                text = initial,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 22.sp else 30.sp,
                color = Color(0xFFE8B86D).copy(alpha = 0.90f)
            )
            if (!compact) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = title,
                    fontFamily = FontFamily.Serif,
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    color = Color(0xFFF5EFE6).copy(alpha = 0.92f)
                )
                if (author.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = author,
                        fontSize = 9.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = Color(0xFFF0D4A2).copy(alpha = 0.85f)
                    )
                }
            }
        }
    }
}

/** WCAG AA contrast-safe source badge across BOTH dark and light/sepia/e-ink themes. */
@Composable
fun SourceBadge(sourceId: String, modifier: Modifier = Modifier, customLabel: String? = null) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val (label, darkTint, lightTint) = when {
        sourceId == "scribblehub" -> Triple("Scribble Hub", Color(0xFF63B3ED), Color(0xFF1A4B8C))
        sourceId == "royalroad" -> Triple("Royal Road", Color(0xFF81A1F8), Color(0xFF1E3A8A))
        sourceId == "webnovel" -> Triple("WebNovel", Color(0xFF7FA6FF), Color(0xFF1D40AF))
        sourceId == "tapas" -> Triple("Tapas", Color(0xFFFFD54F), Color(0xFF8A5A00))
        sourceId == "ao3" -> Triple("AO3", Color(0xFFF28B82), Color(0xFF8E1B1B))
        sourceId == "author_sites" -> Triple("Author sites", Color(0xFF7BC99A), Color(0xFF1F5B3A))
        sourceId == "gutenberg" -> Triple("Gutenberg", Color(0xFF72C6D9), Color(0xFF155E70))
        sourceId == "spacebattles" -> Triple("SpaceBattles", Color(0xFF90CAF9), Color(0xFF1B4F8A))
        sourceId == "inkitt" -> Triple("Inkitt", Color(0xFF68D391), Color(0xFF1B5E3A))
        sourceId == "wattpad" -> Triple("Wattpad", Color(0xFFFF9E64), Color(0xFF9C3D00))
        sourceId == "opds" -> Triple("OPDS", Color(0xFF72C6D9), Color(0xFF155E70))
        sourceId == "rss_serial" -> Triple("RSS Serial", Color(0xFFEA8A9E), Color(0xFF8A243C))
        sourceId == "local" -> Triple("On this phone", Color(0xFFB4C58D), Color(0xFF42541C))
        sourceId == "tracked" -> Triple("Tracked", Color(0xFFFFB74D), Color(0xFF7A4500))
        sourceId.startsWith("ext_") -> {
            val formatted = customLabel?.takeIf { it.isNotBlank() } ?: sourceId
                .removePrefix("ext_js_")
                .removePrefix("ext_")
                .split('_')
                .filter { it.isNotBlank() }
                .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
                .take(14)
                .ifBlank { "Extension" }
            Triple(formatted, Color(0xFFB794F4), Color(0xFF553C9A))
        }
        else -> Triple(customLabel?.takeIf { it.isNotBlank() } ?: sourceId.take(12), MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primary)
    }
    val tint = if (isDark) darkTint else lightTint
    Surface(
        modifier = modifier,
        color = tint.copy(alpha = if (isDark) 0.16f else 0.13f),
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = label,
            color = tint,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

/**
 * Rich, consistent icon tile for custom extensions and sources:
 * gradient backdrop + hairline border + either a selected Material glyph or auto-fetched favicon
 * layered smoothly over a crisp monogram fallback (zero broken images offline).
 */
@Composable
fun ExtensionIconAvatar(
    label: String,
    accentColor: Color,
    iconUrl: String = "",
    iconGlyph: String = "auto",
    size: Dp = 42.dp,
    cornerRadius: Dp = 12.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val normalizedGlyph = iconGlyph.trim().lowercase()
    val vectorIcon: ImageVector? = when (normalizedGlyph) {
        "book" -> Icons.Rounded.AutoStories
        "sparkles" -> Icons.Rounded.AutoAwesome
        "flame" -> Icons.Rounded.LocalFireDepartment
        "bolt" -> Icons.Rounded.Bolt
        "globe" -> Icons.Rounded.Language
        "castle" -> Icons.Rounded.Castle
        else -> null
    }
    val shape = RoundedCornerShape(cornerRadius)
    val bgBrush = Brush.linearGradient(
        listOf(accentColor.copy(alpha = 0.34f), accentColor.copy(alpha = 0.14f))
    )

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(bgBrush)
            .border(0.8.dp, accentColor.copy(alpha = 0.45f), shape),
        contentAlignment = Alignment.Center
    ) {
        if (vectorIcon != null) {
            Icon(
                imageVector = vectorIcon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(size * 0.54f)
            )
        } else {
            Text(
                text = label.take(3).uppercase(),
                style = MaterialTheme.typography.labelLarge,
                fontSize = if (label.length >= 3) 11.sp else 13.sp,
                fontWeight = FontWeight.Bold,
                color = accentColor,
                maxLines = 1,
                softWrap = false
            )
            if (iconUrl.isNotBlank()) {
                val req = remember(iconUrl) {
                    ImageRequest.Builder(context)
                        .data(iconUrl)
                        .size(96, 96)
                        .precision(Precision.INEXACT)
                        .crossfade(120)
                        .build()
                }
                AsyncImage(
                    model = req,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(size * 0.62f)
                        .clip(RoundedCornerShape(cornerRadius * 0.6f))
                )
            }
        }
    }
}

@Composable
fun HealthDot(status: String, modifier: Modifier = Modifier) {
    val (color, desc) = when (status) {
        "HEALTHY" -> Color(0xFF5DD39E) to "Source healthy"
        "SLOW" -> Color(0xFFE8B86D) to "Source slow"
        "DEGRADED" -> Color(0xFFF28B82) to "Source degraded"
        else -> Color(0xFF8C96A5) to "Source untested"
    }
    Box(
        modifier = modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(color)
            .semantics { contentDescription = desc }
    )
}

@Composable
fun EmptyStatePanel(
    icon: ImageVector = Icons.Rounded.AutoAwesome,
    title: String,
    subtitle: String,
    action: @Composable (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            shape = CircleShape,
            modifier = Modifier.size(64.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(30.dp)
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            action()
        }
    }
}

fun Modifier.pressScale(interactionSource: InteractionSource, pressedScale: Float = 0.96f): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 900f),
        label = "pressScale"
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

fun Modifier.shimmerBackground(): Modifier = composed {
    val base = MaterialTheme.colorScheme.surfaceContainerLow
    val peak = MaterialTheme.colorScheme.surfaceContainerHighest
    val transition = rememberInfiniteTransition(label = "shimmer")
    val progress by transition.animateFloat(
        initialValue = -0.4f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerX"
    )
    drawWithCache {
        val brush = Brush.linearGradient(
            colorStops = arrayOf(
                0f to base,
                (progress - 0.18f).coerceIn(0f, 1f) to base,
                progress.coerceIn(0f, 1f) to peak,
                (progress + 0.18f).coerceIn(0f, 1f) to base,
                1f to base
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height * 0.4f)
        )
        onDrawBehind {
            drawRect(brush)
        }
    }
}
