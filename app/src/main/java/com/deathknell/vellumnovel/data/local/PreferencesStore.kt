package com.deathknell.vellumnovel.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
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

/** What to do with NSFW covers wherever they appear. */
enum class NsfwCoverMode(val displayName: String) {
    SHOW("Show"),
    BLUR("Blur"),
    HIDE("Hide")
}

/** Which part of the library is on screen. */
enum class LibraryContentView {
    ALL,
    /** Everything but NSFW books, for who wants them out of sight. */
    SAFE,
    NSFW
}

data class ContentPrefs(
    val libraryView: LibraryContentView = LibraryContentView.ALL,
    val coverMode: NsfwCoverMode = NsfwCoverMode.SHOW,
    /** Leaves NSFW books out of Continue reading, history and new chapters. */
    val hideNsfwInRecent: Boolean = false,
    /** Leaves NSFW novels out of Discover. */
    val hideNsfwInDiscover: Boolean = false,
    val sortAfterImport: Boolean = true
)

/** Who a novel should be about. */
enum class LeadWish { ANY, MALE, FEMALE }

/** What Discover should look for and leave out. Everything starts open, except that finished reading stays away. */
data class TastePrefs(
    val completedOnly: Boolean = false,
    val lead: LeadWish = LeadWish.ANY,
    val hideMachineTranslated: Boolean = false,
    val hideAlreadyRead: Boolean = true,
    val hideInLibrary: Boolean = false,
    /** Also show novels whose site does not say who the lead is, how they were translated or how long they are. */
    val showNotStated: Boolean = true,
    /** Lower-case tag names. */
    val likedTags: List<String> = emptyList(),
    val avoidedTags: List<String> = emptyList(),
    val minChapters: Int = 0
)

enum class UpdateCheckInterval(val displayName: String, val hours: Long) {
    OFF("Off", 0L),
    TWICE_DAILY("Every 12 hours", 12L),
    DAILY("Once a day", 24L),
    WEEKLY("Once a week", 168L)
}

data class UpdatePrefs(
    val interval: UpdateCheckInterval = UpdateCheckInterval.OFF,
    val wifiOnly: Boolean = true,
    val notify: Boolean = true,
    val chargingOnly: Boolean = false
)

data class AppPreferences(
    /** Paper by default, the look picked for Novels. The dark ones stay a tap away for reading at night. */
    val themeMode: AppThemeMode = AppThemeMode.VELLUM_PAPER,
    val dynamicColor: Boolean = false,
    val coverAuraEnabled: Boolean = true,
    val libraryLayout: LibraryLayoutMode = LibraryLayoutMode.LIST,
    val readerFont: ReaderFontOption = ReaderFontOption.SANS,
    val fontSizeSp: Float = 14f,
    val lineHeightMultiplier: Float = 1.42f,
    val paragraphSpacingDp: Float = 10f,
    val horizontalMarginDp: Float = 18f,
    val textAlign: ReaderTextAlign = ReaderTextAlign.LEFT,
    val pagedMode: Boolean = false,
    val holdToScroll: Boolean = true,
    val bionicReading: Boolean = false,
    val volumeKeyPaging: Boolean = true,
    val keepScreenOn: Boolean = false,
    val autoScrollSpeed: Float = 64f,
    val readerThemeOverride: String = "FOLLOW_APP",
    val autoFixConfig: AutoFixConfig = AutoFixConfig(),
    val ttsSpeed: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val ttsVoiceName: String = "",
    val content: ContentPrefs = ContentPrefs(),
    val taste: TastePrefs = TastePrefs(),
    val updates: UpdatePrefs = UpdatePrefs(),
    /** Moves a book to Reading when it is opened and to Completed after its last chapter. */
    val autoShelves: Boolean = true,
    /** Sort, shelf and filters of the library page, written by LibraryChoices. */
    val libraryChoices: String = "",
    /** Built-in sources the reader switched off, by id. */
    val sourcesOff: Set<String> = emptySet(),
    /** Favourite sources, by id. */
    val sourcesPinned: Set<String> = emptySet(),
    /** Search and lists only show what the favourites have. */
    val pinnedOnly: Boolean = false,
    /** Light by day and dark by night, as the phone does. Then [darkTheme] and [lightTheme] take turns. */
    val followPhone: Boolean = false,
    val darkTheme: AppThemeMode = AppThemeMode.OBSIDIAN_INK,
    val lightTheme: AppThemeMode = AppThemeMode.VELLUM_PAPER,
    val isLoaded: Boolean = false
) {
    fun themeFor(phoneIsDark: Boolean): AppThemeMode = when {
        !followPhone -> themeMode
        phoneIsDark -> darkTheme
        else -> lightTheme
    }
}

class PreferencesStore(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val FOLLOW_PHONE = booleanPreferencesKey("follow_phone")
        val DARK_THEME = stringPreferencesKey("dark_theme")
        val LIGHT_THEME = stringPreferencesKey("light_theme")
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
        val HOLD_TO_SCROLL = booleanPreferencesKey("hold_to_scroll")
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

        val CONTENT_VIEW = stringPreferencesKey("content_view")
        val NSFW_COVERS = stringPreferencesKey("nsfw_covers")
        val NSFW_HIDE_RECENT = booleanPreferencesKey("nsfw_hide_recent")
        val NSFW_HIDE_DISCOVER = booleanPreferencesKey("nsfw_hide_discover")
        val NSFW_SORT_AFTER_IMPORT = booleanPreferencesKey("nsfw_sort_after_import")

        val TASTE_COMPLETED = booleanPreferencesKey("taste_completed")
        val TASTE_LEAD = stringPreferencesKey("taste_lead")
        val TASTE_NO_MTL = booleanPreferencesKey("taste_no_mtl")
        val TASTE_NOT_STATED = booleanPreferencesKey("taste_show_not_stated")
        val TASTE_HIDE_READ = booleanPreferencesKey("taste_hide_read")
        val TASTE_HIDE_LIBRARY = booleanPreferencesKey("taste_hide_library")
        val TASTE_LIKED = stringPreferencesKey("taste_liked")
        val SOURCES_OFF = stringPreferencesKey("sources_off")
        val SOURCES_PINNED = stringPreferencesKey("sources_pinned")
        val PINNED_ONLY = booleanPreferencesKey("pinned_only")
        val TASTE_AVOIDED = stringPreferencesKey("taste_avoided")
        val TASTE_MIN_CHAPTERS = intPreferencesKey("taste_min_chapters")

        val UPDATE_INTERVAL = stringPreferencesKey("update_interval")
        val UPDATE_WIFI_ONLY = booleanPreferencesKey("update_wifi_only")
        val UPDATE_NOTIFY = booleanPreferencesKey("update_notify")
        val UPDATE_CHARGING = booleanPreferencesKey("update_charging_only")
        val AUTO_SHELVES = booleanPreferencesKey("auto_shelves")
        val LIBRARY_CHOICES = stringPreferencesKey("library_choices")
        val DONE_ONCE = stringSetPreferencesKey("done_once")

        val TTS_SPEED = floatPreferencesKey("tts_speed")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val TTS_VOICE = stringPreferencesKey("tts_voice")
    }

    val preferencesFlow: Flow<AppPreferences> = context.vellumDataStore.data.map { p ->
        AppPreferences(
            themeMode = p[Keys.THEME_MODE]?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
                ?: AppThemeMode.VELLUM_PAPER,
            dynamicColor = p[Keys.DYNAMIC_COLOR] ?: false,
            coverAuraEnabled = p[Keys.COVER_AURA] ?: true,
            libraryLayout = p[Keys.LIBRARY_LAYOUT]?.let { runCatching { LibraryLayoutMode.valueOf(it) }.getOrNull() }
                ?: LibraryLayoutMode.LIST,
            readerFont = p[Keys.READER_FONT]?.let { runCatching { ReaderFontOption.valueOf(it) }.getOrNull() }
                ?: ReaderFontOption.SANS,
            fontSizeSp = (p[Keys.FONT_SIZE_SP] ?: 14f).coerceIn(11f, 30f),
            lineHeightMultiplier = (p[Keys.LINE_HEIGHT] ?: 1.42f).coerceIn(1.15f, 2.2f),
            paragraphSpacingDp = (p[Keys.PARAGRAPH_SPACING] ?: 10f).coerceIn(2f, 32f),
            horizontalMarginDp = (p[Keys.HORIZONTAL_MARGIN] ?: 18f).coerceIn(6f, 42f),
            textAlign = p[Keys.TEXT_ALIGN]?.let { runCatching { ReaderTextAlign.valueOf(it) }.getOrNull() }
                ?: ReaderTextAlign.LEFT,
            pagedMode = p[Keys.PAGED_MODE] ?: false,
            holdToScroll = p[Keys.HOLD_TO_SCROLL] ?: true,
            bionicReading = p[Keys.BIONIC_READING] ?: false,
            volumeKeyPaging = p[Keys.VOLUME_KEY_PAGING] ?: true,
            keepScreenOn = p[Keys.KEEP_SCREEN_ON] ?: false,
            autoScrollSpeed = (p[Keys.AUTO_SCROLL_SPEED] ?: 64f).coerceIn(15f, 220f),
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
            content = readContent(p),
            taste = readTaste(p),
            updates = readUpdates(p),
            autoShelves = p[Keys.AUTO_SHELVES] ?: true,
            libraryChoices = p[Keys.LIBRARY_CHOICES] ?: "",
            sourcesOff = p[Keys.SOURCES_OFF].orEmpty().split(',').filter { it.isNotEmpty() }.toSet(),
            sourcesPinned = p[Keys.SOURCES_PINNED].orEmpty().split(',').filter { it.isNotEmpty() }.toSet(),
            pinnedOnly = p[Keys.PINNED_ONLY] ?: false,
            followPhone = p[Keys.FOLLOW_PHONE] ?: false,
            darkTheme = lastTheme(p, Keys.DARK_THEME, dark = true, fallback = AppThemeMode.OBSIDIAN_INK),
            lightTheme = lastTheme(p, Keys.LIGHT_THEME, dark = false, fallback = AppThemeMode.VELLUM_PAPER),
            isLoaded = true
        )
    }

    private fun lastTheme(p: Preferences, key: Preferences.Key<String>, dark: Boolean, fallback: AppThemeMode): AppThemeMode =
        listOfNotNull(p[key], p[Keys.THEME_MODE])
            .firstNotNullOfOrNull { name -> AppThemeMode.entries.firstOrNull { it.name == name && it.isDark == dark } } ?: fallback

    private fun readContent(p: Preferences) = ContentPrefs(
        libraryView = enumOr(p[Keys.CONTENT_VIEW], LibraryContentView.ALL),
        coverMode = enumOr(p[Keys.NSFW_COVERS], NsfwCoverMode.SHOW),
        hideNsfwInRecent = p[Keys.NSFW_HIDE_RECENT] ?: false,
        hideNsfwInDiscover = p[Keys.NSFW_HIDE_DISCOVER] ?: false,
        sortAfterImport = p[Keys.NSFW_SORT_AFTER_IMPORT] ?: true
    )

    private fun readTaste(p: Preferences) = TastePrefs(
        completedOnly = p[Keys.TASTE_COMPLETED] ?: false,
        lead = LeadWish.entries.firstOrNull { it.name == p[Keys.TASTE_LEAD] } ?: LeadWish.ANY,
        hideMachineTranslated = p[Keys.TASTE_NO_MTL] ?: false,
        hideAlreadyRead = p[Keys.TASTE_HIDE_READ] ?: true,
        hideInLibrary = p[Keys.TASTE_HIDE_LIBRARY] ?: false,
        showNotStated = p[Keys.TASTE_NOT_STATED] ?: true,
        likedTags = p[Keys.TASTE_LIKED]?.let(::splitTags) ?: emptyList(),
        avoidedTags = p[Keys.TASTE_AVOIDED]?.let(::splitTags) ?: emptyList(),
        minChapters = (p[Keys.TASTE_MIN_CHAPTERS] ?: 0).coerceIn(0, 5000)
    )

    private fun readUpdates(p: Preferences) = UpdatePrefs(
        interval = enumOr(p[Keys.UPDATE_INTERVAL], UpdateCheckInterval.OFF),
        wifiOnly = p[Keys.UPDATE_WIFI_ONLY] ?: true,
        notify = p[Keys.UPDATE_NOTIFY] ?: true,
        chargingOnly = p[Keys.UPDATE_CHARGING] ?: false
    )

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback

    private fun splitTags(csv: String): List<String> =
        csv.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()

    suspend fun updateContent(transform: (ContentPrefs) -> ContentPrefs) = context.vellumDataStore.edit { p ->
        val v = transform(readContent(p))
        p[Keys.CONTENT_VIEW] = v.libraryView.name
        p[Keys.NSFW_COVERS] = v.coverMode.name
        p[Keys.NSFW_HIDE_RECENT] = v.hideNsfwInRecent
        p[Keys.NSFW_HIDE_DISCOVER] = v.hideNsfwInDiscover
        p[Keys.NSFW_SORT_AFTER_IMPORT] = v.sortAfterImport
    }

    suspend fun updateTaste(transform: (TastePrefs) -> TastePrefs) = context.vellumDataStore.edit { p ->
        val v = transform(readTaste(p))
        p[Keys.TASTE_COMPLETED] = v.completedOnly
        p[Keys.TASTE_LEAD] = v.lead.name
        p[Keys.TASTE_NO_MTL] = v.hideMachineTranslated
        p[Keys.TASTE_NOT_STATED] = v.showNotStated
        p[Keys.TASTE_HIDE_READ] = v.hideAlreadyRead
        p[Keys.TASTE_HIDE_LIBRARY] = v.hideInLibrary
        p[Keys.TASTE_LIKED] = v.likedTags.joinToString(",")
        p[Keys.TASTE_AVOIDED] = v.avoidedTags.joinToString(",")
        p[Keys.TASTE_MIN_CHAPTERS] = v.minChapters
    }

    suspend fun updateUpdates(transform: (UpdatePrefs) -> UpdatePrefs) = context.vellumDataStore.edit { p ->
        val v = transform(readUpdates(p))
        p[Keys.UPDATE_INTERVAL] = v.interval.name
        p[Keys.UPDATE_WIFI_ONLY] = v.wifiOnly
        p[Keys.UPDATE_NOTIFY] = v.notify
        p[Keys.UPDATE_CHARGING] = v.chargingOnly
    }

    suspend fun setSourceOn(id: String, on: Boolean) = context.vellumDataStore.edit { p ->
        val off = p[Keys.SOURCES_OFF].orEmpty().split(',').filter { it.isNotEmpty() }.toSet()
        p[Keys.SOURCES_OFF] = (if (on) off - id else off + id).joinToString(",")
    }

    suspend fun setSourcesPinned(ids: Set<String>, on: Boolean) = context.vellumDataStore.edit { p ->
        val pinned = p[Keys.SOURCES_PINNED].orEmpty().split(',').filter { it.isNotEmpty() }.toSet()
        p[Keys.SOURCES_PINNED] = (if (on) pinned + ids else pinned - ids).joinToString(",")
    }

    suspend fun setPinnedOnly(on: Boolean) = context.vellumDataStore.edit { it[Keys.PINNED_ONLY] = on }

    suspend fun updateAutoShelves(enabled: Boolean) = context.vellumDataStore.edit { it[Keys.AUTO_SHELVES] = enabled }

    suspend fun updateLibraryChoices(encoded: String) = context.vellumDataStore.edit { it[Keys.LIBRARY_CHOICES] = encoded }

    /** Runs [block] a single time in the life of the install, for one-off library repairs. */
    suspend fun runOnce(name: String, block: suspend () -> Unit) {
        val done = context.vellumDataStore.data.first()[Keys.DONE_ONCE].orEmpty()
        if (name in done) return
        block()
        context.vellumDataStore.edit { it[Keys.DONE_ONCE] = it[Keys.DONE_ONCE].orEmpty() + name }
    }

    /** What the reader typed over a book's details, as text. Read and written by NovelEdits. */
    fun novelEdit(novelId: String): Flow<String?> =
        context.vellumDataStore.data.map { it[stringPreferencesKey("novel_edit:$novelId")] }.distinctUntilChanged()

    suspend fun setNovelEdit(novelId: String, edit: String?) = context.vellumDataStore.edit { p ->
        val key = stringPreferencesKey("novel_edit:$novelId")
        if (edit == null) p.remove(key) else p[key] = edit
    }

    /** Every setting as text, for backups: name -> "type:value". */
    suspend fun exportAll(): Map<String, String> =
        context.vellumDataStore.data.first().asMap().entries.mapNotNull { (k, v) ->
            when (v) {
                is Boolean -> k.name to "b:$v"
                is Float -> k.name to "f:$v"
                is Int -> k.name to "i:$v"
                is Long -> k.name to "l:$v"
                is String -> k.name to "s:$v"
                else -> null
            }
        }.toMap()

    suspend fun importAll(values: Map<String, String>) {
        context.vellumDataStore.edit { p ->
            for ((name, encoded) in values) {
                val raw = encoded.substringAfter(':')
                when (encoded.substringBefore(':')) {
                    "b" -> p[booleanPreferencesKey(name)] = raw == "true"
                    "f" -> raw.toFloatOrNull()?.let { p[floatPreferencesKey(name)] = it }
                    "i" -> raw.toIntOrNull()?.let { p[intPreferencesKey(name)] = it }
                    "l" -> raw.toLongOrNull()?.let { p[longPreferencesKey(name)] = it }
                    "s" -> p[stringPreferencesKey(name)] = raw
                }
            }
        }
    }

    suspend fun updateThemeMode(mode: AppThemeMode) = context.vellumDataStore.edit {
        it[Keys.THEME_MODE] = mode.name
        it[if (mode.isDark) Keys.DARK_THEME else Keys.LIGHT_THEME] = mode.name
    }

    suspend fun updateFollowPhone(enabled: Boolean) = context.vellumDataStore.edit { it[Keys.FOLLOW_PHONE] = enabled }
    suspend fun updateDynamicColor(enabled: Boolean) = context.vellumDataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    suspend fun updateCoverAura(enabled: Boolean) = context.vellumDataStore.edit { it[Keys.COVER_AURA] = enabled }
    suspend fun updateLibraryLayout(layout: LibraryLayoutMode) = context.vellumDataStore.edit { it[Keys.LIBRARY_LAYOUT] = layout.name }
    suspend fun updateReaderFont(font: ReaderFontOption) = context.vellumDataStore.edit { it[Keys.READER_FONT] = font.name }
    suspend fun updateFontSize(sizeSp: Float) = context.vellumDataStore.edit { it[Keys.FONT_SIZE_SP] = sizeSp.coerceIn(11f, 30f) }
    suspend fun updateLineHeight(mult: Float) = context.vellumDataStore.edit { it[Keys.LINE_HEIGHT] = mult.coerceIn(1.15f, 2.2f) }
    suspend fun updateParagraphSpacing(dp: Float) = context.vellumDataStore.edit { it[Keys.PARAGRAPH_SPACING] = dp.coerceIn(2f, 32f) }
    suspend fun updateHorizontalMargin(dp: Float) = context.vellumDataStore.edit { it[Keys.HORIZONTAL_MARGIN] = dp.coerceIn(6f, 42f) }
    suspend fun updateTextAlign(align: ReaderTextAlign) = context.vellumDataStore.edit { it[Keys.TEXT_ALIGN] = align.name }
    suspend fun updatePagedMode(enabled: Boolean) = context.vellumDataStore.edit { it[Keys.PAGED_MODE] = enabled }
    suspend fun updateHoldToScroll(enabled: Boolean) = context.vellumDataStore.edit { it[Keys.HOLD_TO_SCROLL] = enabled }
    suspend fun updateBionicReading(enabled: Boolean) = context.vellumDataStore.edit { it[Keys.BIONIC_READING] = enabled }
    suspend fun updateVolumeKeyPaging(enabled: Boolean) = context.vellumDataStore.edit { it[Keys.VOLUME_KEY_PAGING] = enabled }
    suspend fun updateKeepScreenOn(enabled: Boolean) = context.vellumDataStore.edit { it[Keys.KEEP_SCREEN_ON] = enabled }
    suspend fun updateAutoScrollSpeed(speed: Float) = context.vellumDataStore.edit { it[Keys.AUTO_SCROLL_SPEED] = speed.coerceIn(15f, 220f) }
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
