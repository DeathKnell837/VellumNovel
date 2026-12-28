package com.deathknell.vellumnovel.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.vellumDataStore: DataStore<Preferences> by preferencesDataStore(name = "vellum_prefs")

enum class AppThemeMode(val displayName: String, val isDark: Boolean) {
    OBSIDIAN_INK("Obsidian Ink", true),
    AMOLED_MIDNIGHT("AMOLED Midnight", true),
    NORDIC_SLATE("Nordic Slate", true),
    VELLUM_PAPER("Vellum Paper", false),
    SEPIA_TEA("Sepia Tea", false),
    EINK_DAYLIGHT("E-Ink Daylight", false)
}

enum class LibraryLayoutMode(val displayName: String) {
    LIST("List"),
    BENTO("Bento 2-Col"),
    GRID("Grid 3-Col"),
    COMPACT("Grid 4-Col")
}

enum class ReaderFontOption(val displayName: String) {
    SERIF("Editorial Serif"),
    SANS("Clean Sans"),
    CURSIVE("Literary Italic"),
    MONO("Typewriter Mono"),
    OPEN_SPACED("Easy Reading")
}

enum class ReaderTextAlign(val displayName: String) {
    LEFT("Left"),
    JUSTIFY("Justify")
}

data class AutoFixConfig(
    val autoFixEnabled: Boolean = true,
    val fixMojibake: Boolean = true,
    val stripBoilerplate: Boolean = true,
    val unwrapHardLines: Boolean = true,
    val polishTypography: Boolean = true,
    val removeDuplicateTitle: Boolean = true,
    val applyReplaceRules: Boolean = true,
    val autoSplitFlatBooks: Boolean = true
)

data class AppPreferences(
    val themeMode: AppThemeMode = AppThemeMode.OBSIDIAN_INK,
    val dynamicColor: Boolean = false,
    val coverAuraEnabled: Boolean = true,
    val libraryLayout: LibraryLayoutMode = LibraryLayoutMode.LIST,
    val readerFont: ReaderFontOption = ReaderFontOption.SERIF,
    val fontSizeSp: Float = 18f,
    val lineHeightMultiplier: Float = 1.62f,
    val paragraphSpacingDp: Float = 14f,
    val horizontalMarginDp: Float = 22f,
    val textAlign: ReaderTextAlign = ReaderTextAlign.LEFT,
    val pagedMode: Boolean = false,
    val bionicReading: Boolean = false,
    val volumeKeyPaging: Boolean = true,
    val keepScreenOn: Boolean = false,
    val autoScrollSpeed: Float = 44f,
    val readerThemeOverride: String = "FOLLOW_APP",
    val autoFixConfig: AutoFixConfig = AutoFixConfig(),
    val ttsSpeed: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val ttsVoiceName: String = "",
    val isLoaded: Boolean = false
)

class PreferencesStore(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val COVER_AURA = booleanPreferencesKey("cover_aura")
        val LIBRARY_LAYOUT = stringPreferencesKey("library_layout")

        val READER_FONT = stringPreferencesKey("reader_font")
        val FONT_SIZE_SP = floatPreferencesKey("font_size_sp")
        val LINE_HEIGHT = floatPreferencesKey("line_height")
        val PARAGRAPH_SPACING = floatPreferencesKey("paragraph_spacing")
        val HORIZONTAL_MARGIN = floatPreferencesKey("horizontal_margin")
        val TEXT_ALIGN = stringPreferencesKey("text_align")
        val PAGED_MODE = booleanPreferencesKey("paged_mode")
        val BIONIC_READING = booleanPreferencesKey("bionic_reading")
        val VOLUME_KEY_PAGING = booleanPreferencesKey("volume_key_paging")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val AUTO_SCROLL_SPEED = floatPreferencesKey("auto_scroll_speed")
        val READER_THEME_OVERRIDE = stringPreferencesKey("reader_theme_override")

        val AUTO_FIX_ENABLED = booleanPreferencesKey("af_enabled")
        val FIX_MOJIBAKE = booleanPreferencesKey("af_mojibake")
        val STRIP_BOILERPLATE = booleanPreferencesKey("af_boilerplate")
        val UNWRAP_HARD_LINES = booleanPreferencesKey("af_unwrap")
        val POLISH_TYPOGRAPHY = booleanPreferencesKey("af_typography")
        val REMOVE_DUP_TITLE = booleanPreferencesKey("af_dup_title")
        val APPLY_REPLACE_RULES = booleanPreferencesKey("af_rules")
        val AUTO_SPLIT_FLAT = booleanPreferencesKey("af_auto_split")

        val TTS_SPEED = floatPreferencesKey("tts_speed")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val TTS_VOICE = stringPreferencesKey("tts_voice")
    }

    val preferencesFlow: Flow<AppPreferences> = context.vellumDataStore.data.map { p ->
        AppPreferences(
            themeMode = p[Keys.THEME_MODE]?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
                ?: AppThemeMode.OBSIDIAN_INK,
            dynamicColor = p[Keys.DYNAMIC_COLOR] ?: false,
            coverAuraEnabled = p[Keys.COVER_AURA] ?: true,
            libraryLayout = p[Keys.LIBRARY_LAYOUT]?.let { runCatching { LibraryLayoutMode.valueOf(it) }.getOrNull() }
                ?: LibraryLayoutMode.LIST,
            readerFont = p[Keys.READER_FONT]?.let { runCatching { ReaderFontOption.valueOf(it) }.getOrNull() }
                ?: ReaderFontOption.SERIF,
            fontSizeSp = (p[Keys.FONT_SIZE_SP] ?: 18f).coerceIn(13f, 30f),
            lineHeightMultiplier = (p[Keys.LINE_HEIGHT] ?: 1.62f).coerceIn(1.25f, 2.3f),
            paragraphSpacingDp = (p[Keys.PARAGRAPH_SPACING] ?: 14f).coerceIn(4f, 32f),
            horizontalMarginDp = (p[Keys.HORIZONTAL_MARGIN] ?: 22f).coerceIn(10f, 44f),
            textAlign = p[Keys.TEXT_ALIGN]?.let { runCatching { ReaderTextAlign.valueOf(it) }.getOrNull() }
                ?: ReaderTextAlign.LEFT,
            pagedMode = p[Keys.PAGED_MODE] ?: false,
            bionicReading = p[Keys.BIONIC_READING] ?: false,
            volumeKeyPaging = p[Keys.VOLUME_KEY_PAGING] ?: true,
            keepScreenOn = p[Keys.KEEP_SCREEN_ON] ?: false,
            autoScrollSpeed = (p[Keys.AUTO_SCROLL_SPEED] ?: 44f).coerceIn(12f, 200f),
            readerThemeOverride = p[Keys.READER_THEME_OVERRIDE] ?: "FOLLOW_APP",
            autoFixConfig = AutoFixConfig(
                autoFixEnabled = p[Keys.AUTO_FIX_ENABLED] ?: true,
                fixMojibake = p[Keys.FIX_MOJIBAKE] ?: true,
                stripBoilerplate = p[Keys.STRIP_BOILERPLATE] ?: true,
                unwrapHardLines = p[Keys.UNWRAP_HARD_LINES] ?: true,
                polishTypography = p[Keys.POLISH_TYPOGRAPHY] ?: true,
                removeDuplicateTitle = p[Keys.REMOVE_DUP_TITLE] ?: true,
                applyReplaceRules = p[Keys.APPLY_REPLACE_RULES] ?: true,
                autoSplitFlatBooks = p[Keys.AUTO_SPLIT_FLAT] ?: true
            ),
            ttsSpeed = (p[Keys.TTS_SPEED] ?: 1.0f).coerceIn(0.5f, 2.5f),
            ttsPitch = (p[Keys.TTS_PITCH] ?: 1.0f).coerceIn(0.5f, 1.8f),
            ttsVoiceName = p[Keys.TTS_VOICE] ?: "",
            isLoaded = true
        )
    }

    suspend fun updateThemeMode(mode: AppThemeMode) = context.vellumDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    suspend fun updateDynamicColor(enabled: Boolean) = context.vellumDataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    suspend fun updateCoverAura(enabled: Boolean) = context.vellumDataStore.edit { it[Keys.COVER_AURA] = enabled }
    suspend fun updateLibraryLayout(layout: LibraryLayoutMode) = context.vellumDataStore.edit { it[Keys.LIBRARY_LAYOUT] = layout.name }
    suspend fun updateReaderFont(font: ReaderFontOption) = context.vellumDataStore.edit { it[Keys.READER_FONT] = font.name }
    suspend fun updateFontSize(sizeSp: Float) = context.vellumDataStore.edit { it[Keys.FONT_SIZE_SP] = sizeSp.coerceIn(13f, 30f) }
    suspend fun updateLineHeight(mult: Float) = context.vellumDataStore.edit { it[Keys.LINE_HEIGHT] = mult.coerceIn(1.25f, 2.3f) }
    suspend fun updateParagraphSpacing(dp: Float) = context.vellumDataStore.edit { it[Keys.PARAGRAPH_SPACING] = dp.coerceIn(4f, 32f) }
    suspend fun updateHorizontalMargin(dp: Float) = context.vellumDataStore.edit { it[Keys.HORIZONTAL_MARGIN] = dp.coerceIn(10f, 44f) }
    suspend fun updateTextAlign(align: ReaderTextAlign) = context.vellumDataStore.edit { it[Keys.TEXT_ALIGN] = align.name }
    suspend fun updatePagedMode(enabled: Boolean) = context.vellumDataStore.edit { it[Keys.PAGED_MODE] = enabled }
    suspend fun updateBionicReading(enabled: Boolean) = context.vellumDataStore.edit { it[Keys.BIONIC_READING] = enabled }
    suspend fun updateVolumeKeyPaging(enabled: Boolean) = context.vellumDataStore.edit { it[Keys.VOLUME_KEY_PAGING] = enabled }
    suspend fun updateKeepScreenOn(enabled: Boolean) = context.vellumDataStore.edit { it[Keys.KEEP_SCREEN_ON] = enabled }
    suspend fun updateAutoScrollSpeed(speed: Float) = context.vellumDataStore.edit { it[Keys.AUTO_SCROLL_SPEED] = speed.coerceIn(12f, 200f) }
    suspend fun updateReaderThemeOverride(theme: String) = context.vellumDataStore.edit { it[Keys.READER_THEME_OVERRIDE] = theme }
    suspend fun updateTtsSpeed(speed: Float) = context.vellumDataStore.edit { it[Keys.TTS_SPEED] = speed.coerceIn(0.5f, 2.5f) }
    suspend fun updateTtsPitch(pitch: Float) = context.vellumDataStore.edit { it[Keys.TTS_PITCH] = pitch.coerceIn(0.5f, 1.8f) }
    suspend fun updateTtsVoice(voiceName: String) = context.vellumDataStore.edit { it[Keys.TTS_VOICE] = voiceName }

    suspend fun updateAutoFixConfig(transform: (AutoFixConfig) -> AutoFixConfig) {
        context.vellumDataStore.edit { p ->
            val current = AutoFixConfig(
                autoFixEnabled = p[Keys.AUTO_FIX_ENABLED] ?: true,
                fixMojibake = p[Keys.FIX_MOJIBAKE] ?: true,
                stripBoilerplate = p[Keys.STRIP_BOILERPLATE] ?: true,
                unwrapHardLines = p[Keys.UNWRAP_HARD_LINES] ?: true,
                polishTypography = p[Keys.POLISH_TYPOGRAPHY] ?: true,
                removeDuplicateTitle = p[Keys.REMOVE_DUP_TITLE] ?: true,
                applyReplaceRules = p[Keys.APPLY_REPLACE_RULES] ?: true,
                autoSplitFlatBooks = p[Keys.AUTO_SPLIT_FLAT] ?: true
            )
            val updated = transform(current)
            p[Keys.AUTO_FIX_ENABLED] = updated.autoFixEnabled
            p[Keys.FIX_MOJIBAKE] = updated.fixMojibake
            p[Keys.STRIP_BOILERPLATE] = updated.stripBoilerplate
            p[Keys.UNWRAP_HARD_LINES] = updated.unwrapHardLines
            p[Keys.POLISH_TYPOGRAPHY] = updated.polishTypography
            p[Keys.REMOVE_DUP_TITLE] = updated.removeDuplicateTitle
            p[Keys.APPLY_REPLACE_RULES] = updated.applyReplaceRules
            p[Keys.AUTO_SPLIT_FLAT] = updated.autoSplitFlatBooks
        }
    }
}
