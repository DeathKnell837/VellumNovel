package com.deathknell.vellumnovel.ui.theme

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val auraCache = LruCache<String, Int>(256)

/** Deterministic rich book cover gradient when remote cover art is absent or loading. */
fun coverFallbackPalette(seed: String): Pair<Color, Color> {
    val palettes = listOf(
        Color(0xFF2E223A) to Color(0xFF171320),
        Color(0xFF1E323D) to Color(0xFF0F1B22),
        Color(0xFF3A291F) to Color(0xFF1D140E),
        Color(0xFF233329) to Color(0xFF111A14),
        Color(0xFF3B2230) to Color(0xFF1E1018),
        Color(0xFF262A42) to Color(0xFF131524)
    )
    // Safe against Int.MIN_VALUE hash codes
    val idx = (seed.hashCode() and 0x7fffffff) % palettes.size
    return palettes[idx]
}

fun clampAuraHsl(rawArgb: Int, isDark: Boolean): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(rawArgb, hsl)
    hsl[1] = hsl[1].coerceIn(0.24f, 0.72f)
    hsl[2] = if (isDark) hsl[2].coerceIn(0.42f, 0.65f) else hsl[2].coerceIn(0.34f, 0.54f)
    return Color(ColorUtils.HSLToColor(hsl))
}

@Composable
fun rememberCoverAuraColor(
    coverModel: Any?,
    isDark: Boolean,
    enabled: Boolean,
    fallback: Color
): Color {
    val context = LocalContext.current
    val cacheKey = remember(coverModel, isDark) { "$coverModel|$isDark" }
    var target by remember(cacheKey, enabled) {
        val cached = if (enabled && coverModel != null) auraCache.get(cacheKey) else null
        mutableStateOf(if (cached != null) Color(cached) else fallback)
    }

    LaunchedEffect(cacheKey, enabled) {
        if (!enabled || coverModel == null) {
            target = fallback
            return@LaunchedEffect
        }
        auraCache.get(cacheKey)?.let {
            target = Color(it)
            return@LaunchedEffect
        }
        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val req = ImageRequest.Builder(context)
                    .data(coverModel)
                    .size(112)
                    .allowHardware(false)
                    .build()
                val res = context.imageLoader.execute(req) as? SuccessResult ?: return@runCatching null
                val bmp: Bitmap = res.drawable.toBitmap(
                    width = res.drawable.intrinsicWidth.coerceIn(1, 112),
                    height = res.drawable.intrinsicHeight.coerceIn(1, 112),
                    config = Bitmap.Config.ARGB_8888
                )
                withContext(Dispatchers.Default) {
                    val palette = Palette.from(bmp).maximumColorCount(12).generate()
                    val argb = if (isDark) {
                        palette.vibrantSwatch?.rgb
                            ?: palette.lightVibrantSwatch?.rgb
                            ?: palette.mutedSwatch?.rgb
                            ?: palette.dominantSwatch?.rgb
                    } else {
                        palette.vibrantSwatch?.rgb
                            ?: palette.darkVibrantSwatch?.rgb
                            ?: palette.mutedSwatch?.rgb
                            ?: palette.dominantSwatch?.rgb
                    }
                    argb?.let { clampAuraHsl(it, isDark) }
                }
            }.getOrNull()
        }
        if (extracted != null) {
            auraCache.put(cacheKey, extracted.toArgb())
            target = extracted
        }
    }

    val animated by animateColorAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 320),
        label = "auraColor"
    )
    return animated
}
