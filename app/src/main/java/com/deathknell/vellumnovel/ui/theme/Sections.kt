package com.deathknell.vellumnovel.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color

/**
 * The app has three sections on one layout. Each keeps its own look:
 *  - Novels: Paper by day, or the dark look picked in Appearance.
 *  - Comics (manga and manhwa): Night Shelf, deep navy with a gold accent.
 *  - Watch (anime and films): Poster, black with a coral accent and big pictures.
 */
enum class Section(val label: String) { NOVELS("Novels"), COMICS("Comics"), WATCH("Watch") }

/** Night Shelf: the colours of the app icon. */
object NightShelf {
    val bg = Color(0xFF0E0F13)
    val card = Color(0xFF1A1C23)
    val cardHigh = Color(0xFF22252E)
    val line = Color(0xFF2A2D37)
    val text = Color(0xFFF2EEE6)
    val dim = Color(0xFF9A9AA6)
    val gold = Color(0xFFE9B872)
    val navy = Color(0xFF1C2040)
}

/** Poster: black, coral and white, made for big pictures. */
object Poster {
    val bg = Color(0xFF000000)
    val card = Color(0xFF17171A)
    val cardHigh = Color(0xFF222226)
    val line = Color(0xFF2C2C31)
    val text = Color(0xFFFFFFFF)
    val dim = Color(0xFFA3A3AA)
    val coral = Color(0xFFFF5A4E)
}

val ComicsScheme: ColorScheme = darkColorScheme(
    primary = NightShelf.gold,
    onPrimary = Color(0xFF231907),
    primaryContainer = Color(0xFF3A2F1C),
    onPrimaryContainer = Color(0xFFFFDFAA),
    secondary = Color(0xFFB9C2E6),
    onSecondary = NightShelf.navy,
    secondaryContainer = Color(0xFF2A2F52),
    onSecondaryContainer = Color(0xFFE0E5FF),
    tertiary = Color(0xFF9AD0B8),
    onTertiary = Color(0xFF0A2A1D),
    background = NightShelf.bg,
    onBackground = NightShelf.text,
    surface = Color(0xFF13141A),
    onSurface = NightShelf.text,
    surfaceVariant = NightShelf.card,
    onSurfaceVariant = NightShelf.dim,
    surfaceContainerLowest = Color(0xFF0A0B0E),
    surfaceContainerLow = Color(0xFF13141A),
    surfaceContainer = Color(0xFF15161C),
    surfaceContainerHigh = NightShelf.card,
    surfaceContainerHighest = NightShelf.cardHigh,
    outline = Color(0xFF3A3E4B),
    outlineVariant = NightShelf.line,
    error = Color(0xFFF28B82),
    onError = Color(0xFF420E0B),
    errorContainer = Color(0xFF5C1E19),
    onErrorContainer = Color(0xFFFFDAD6)
)

val WatchScheme: ColorScheme = darkColorScheme(
    primary = Poster.coral,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF4A1612),
    onPrimaryContainer = Color(0xFFFFDAD5),
    secondary = Color(0xFFE6E6EA),
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF2E2E33),
    onSecondaryContainer = Color.White,
    tertiary = Color(0xFFFFB4A8),
    onTertiary = Color(0xFF3B0904),
    background = Poster.bg,
    onBackground = Poster.text,
    surface = Color(0xFF0B0B0D),
    onSurface = Poster.text,
    surfaceVariant = Poster.card,
    onSurfaceVariant = Poster.dim,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0E0E10),
    surfaceContainer = Color(0xFF121214),
    surfaceContainerHigh = Poster.card,
    surfaceContainerHighest = Poster.cardHigh,
    outline = Color(0xFF45454C),
    outlineVariant = Poster.line,
    error = Color(0xFFFF8A80),
    onError = Color(0xFF420E0B),
    errorContainer = Color(0xFF5C1E19),
    onErrorContainer = Color(0xFFFFDAD6)
)

/** Comics and Watch always wear their own look; Novels wear the one already set. */
@Composable
fun SectionTheme(section: Section, content: @Composable () -> Unit) {
    when (section) {
        Section.NOVELS -> content()
        Section.COMICS -> MaterialTheme(colorScheme = ComicsScheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes, content = content)
        Section.WATCH -> MaterialTheme(colorScheme = WatchScheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes, content = content)
    }
}

/** The page colour of a section, eased so moving between a light and a dark section never flashes. */
@Composable
fun sectionBackground(section: Section, novels: Color): Color {
    val target = when (section) {
        Section.NOVELS -> novels
        Section.COMICS -> NightShelf.bg
        Section.WATCH -> Poster.bg
    }
    val eased by animateColorAsState(target, tween(360), label = "section page")
    return eased
}
