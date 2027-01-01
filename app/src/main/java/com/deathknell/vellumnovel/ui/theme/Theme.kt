package com.deathknell.vellumnovel.ui.theme

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.deathknell.vellumnovel.data.local.AppThemeMode

private val ObsidianInkScheme = darkColorScheme(
    primary = Color(0xFFE8B86D),
    onPrimary = Color(0xFF231907),
    primaryContainer = Color(0xFF3E301B),
    onPrimaryContainer = Color(0xFFFFDFAA),
    secondary = Color(0xFF9CB6D9),
    onSecondary = Color(0xFF102033),
    secondaryContainer = Color(0xFF233044),
    onSecondaryContainer = Color(0xFFD5E4F7),
    tertiary = Color(0xFF7EC8A7),
    onTertiary = Color(0xFF0A2A1D),
    tertiaryContainer = Color(0xFF1F3B2F),
    onTertiaryContainer = Color(0xFFC5F0DC),
    background = Color(0xFF0F1117),
    onBackground = Color(0xFFF3ECE1),
    surface = Color(0xFF151821),
    onSurface = Color(0xFFF3ECE1),
    surfaceVariant = Color(0xFF1F2330),
    onSurfaceVariant = Color(0xFFB5ADA0),
    surfaceContainerLowest = Color(0xFF0B0D12),
    surfaceContainerLow = Color(0xFF13161E),
    surfaceContainer = Color(0xFF171A24),
    surfaceContainerHigh = Color(0xFF1E222E),
    surfaceContainerHighest = Color(0xFF262B3A),
    outline = Color(0xFF3A4154),
    outlineVariant = Color(0xFF252B39),
    error = Color(0xFFF28B82),
    onError = Color(0xFF420E0B),
    errorContainer = Color(0xFF5C1E19),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val AmoledMidnightScheme = darkColorScheme(
    primary = Color(0xFFECB86E),
    onPrimary = Color(0xFF1B1304),
    primaryContainer = Color(0xFF2E2312),
    onPrimaryContainer = Color(0xFFFFDFAD),
    secondary = Color(0xFF8DA9CE),
    onSecondary = Color(0xFF0E1B2B),
    secondaryContainer = Color(0xFF1E2736),
    onSecondaryContainer = Color(0xFFD0E1F9),
    tertiary = Color(0xFF74C79F),
    onTertiary = Color(0xFF072819),
    tertiaryContainer = Color(0xFF173126),
    onTertiaryContainer = Color(0xFFBEEFD6),
    background = Color(0xFF000000),
    onBackground = Color(0xFFEDE6DA),
    surface = Color(0xFF09090D),
    onSurface = Color(0xFFEDE6DA),
    surfaceVariant = Color(0xFF17171E),
    onSurfaceVariant = Color(0xFFA7A095),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0A0A0E),
    surfaceContainer = Color(0xFF111117),
    surfaceContainerHigh = Color(0xFF181820),
    surfaceContainerHighest = Color(0xFF22222C),
    outline = Color(0xFF32323D),
    outlineVariant = Color(0xFF1E1E26),
    error = Color(0xFFF28B82),
    onError = Color(0xFF420E0B),
    errorContainer = Color(0xFF5A1D18),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val NordicSlateScheme = darkColorScheme(
    primary = Color(0xFF88C0D0),
    onPrimary = Color(0xFF0C1C22),
    primaryContainer = Color(0xFF243944),
    onPrimaryContainer = Color(0xFFCDEBF4),
    secondary = Color(0xFFEBCB8B),
    onSecondary = Color(0xFF291F09),
    secondaryContainer = Color(0xFF393221),
    onSecondaryContainer = Color(0xFFF8E7C2),
    tertiary = Color(0xFFA3BE8C),
    onTertiary = Color(0xFF17260D),
    tertiaryContainer = Color(0xFF2B3822),
    onTertiaryContainer = Color(0xFFD6E9C6),
    background = Color(0xFF1C2128),
    onBackground = Color(0xFFE6EDF3),
    surface = Color(0xFF22272E),
    onSurface = Color(0xFFE6EDF3),
    surfaceVariant = Color(0xFF2D333B),
    onSurfaceVariant = Color(0xFFA6B0BC),
    surfaceContainerLowest = Color(0xFF171B21),
    surfaceContainerLow = Color(0xFF1E232A),
    surfaceContainer = Color(0xFF242930),
    surfaceContainerHigh = Color(0xFF2C323B),
    surfaceContainerHighest = Color(0xFF353C47),
    outline = Color(0xFF454E5B),
    outlineVariant = Color(0xFF313740),
    error = Color(0xFFF28B82),
    onError = Color(0xFF420E0B),
    errorContainer = Color(0xFF5A1F1A),
    onErrorContainer = Color(0xFFFFDAD6)
)

/** Paper: warm white pages, ink text and one green accent. The look of Novels by day. */
private val VellumPaperScheme = lightColorScheme(
    primary = Color(0xFF2F6B57), // 5.9:1 on the page colour
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE3EEE8),
    onPrimaryContainer = Color(0xFF0F3327),
    secondary = Color(0xFF6B5E4A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE3EEE8),
    onSecondaryContainer = Color(0xFF17382C),
    tertiary = Color(0xFF8A5A1F),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF3E3CC),
    onTertiaryContainer = Color(0xFF2E1B02),
    background = Color(0xFFF7F3EC),
    onBackground = Color(0xFF22201C),
    surface = Color(0xFFFFFDF9),
    onSurface = Color(0xFF22201C),
    surfaceVariant = Color(0xFFEFE8DC),
    onSurfaceVariant = Color(0xFF6B6458),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFBF8F2),
    surfaceContainer = Color(0xFFF3EEE5),
    surfaceContainerHigh = Color(0xFFEDE6DA),
    surfaceContainerHighest = Color(0xFFE6DFD3),
    outline = Color(0xFFCFC6B6),
    outlineVariant = Color(0xFFE6DFD3),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B)
)
)

private val SepiaTeaScheme = lightColorScheme(
    primary = Color(0xFF6B3E14),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE5CAA5),
    onPrimaryContainer = Color(0xFF291402),
    secondary = Color(0xFF5E4E3B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE3D5C2),
    onSecondaryContainer = Color(0xFF261D12),
    tertiary = Color(0xFF3E5E3E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD5E3D2),
    onTertiaryContainer = Color(0xFF132613),
    background = Color(0xFFF1E5D0),
    onBackground = Color(0xFF2E2114),
    surface = Color(0xFFF6ECDA),
    onSurface = Color(0xFF2E2114),
    surfaceVariant = Color(0xFFE4D3B6),
    onSurfaceVariant = Color(0xFF5F4C37),
    surfaceContainerLowest = Color(0xFFFBF4E6),
    surfaceContainerLow = Color(0xFFF3E8D5),
    surfaceContainer = Color(0xFFECDEC7),
    surfaceContainerHigh = Color(0xFFE5D4B8),
    surfaceContainerHighest = Color(0xFFDBC8A8),
    outline = Color(0xFFBA9E79),
    outlineVariant = Color(0xFFD7C2A2),
    error = Color(0xFFA8241C),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF6D6D2),
    onErrorContainer = Color(0xFF410E0B)
)

private val EInkDaylightScheme = lightColorScheme(
    primary = Color(0xFF111111),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE2E2E2),
    onPrimaryContainer = Color(0xFF000000),
    secondary = Color(0xFF363636),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEAEAEA),
    onSecondaryContainer = Color(0xFF111111),
    tertiary = Color(0xFF262626),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE6E6E6),
    onTertiaryContainer = Color(0xFF111111),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF0A0A0A),
    surface = Color(0xFFFAFAFA),
    onSurface = Color(0xFF0A0A0A),
    surfaceVariant = Color(0xFFEDEDED),
    onSurfaceVariant = Color(0xFF424242),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F7F7),
    surfaceContainer = Color(0xFFF0F0F0),
    surfaceContainerHigh = Color(0xFFE9E9E9),
    surfaceContainerHighest = Color(0xFFE0E0E0),
    outline = Color(0xFF9E9E9E),
    outlineVariant = Color(0xFFD6D6D6),
    error = Color(0xFF9A1C1C),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF5D8D8),
    onErrorContainer = Color(0xFF3B0606)
)

fun colorSchemeFor(mode: AppThemeMode): ColorScheme = when (mode) {
    AppThemeMode.OBSIDIAN_INK -> ObsidianInkScheme
    AppThemeMode.AMOLED_MIDNIGHT -> AmoledMidnightScheme
    AppThemeMode.NORDIC_SLATE -> NordicSlateScheme
    AppThemeMode.VELLUM_PAPER -> VellumPaperScheme
    AppThemeMode.SEPIA_TEA -> SepiaTeaScheme
    AppThemeMode.EINK_DAYLIGHT -> EInkDaylightScheme
}

@Composable
fun VellumNovelTheme(
    themeMode: AppThemeMode = AppThemeMode.OBSIDIAN_INK,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val scheme = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (themeMode.isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        colorSchemeFor(themeMode)
    }

    MaterialTheme(
        colorScheme = scheme,
        typography = VellumTypography,
        content = content
    )
}
