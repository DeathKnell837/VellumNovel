package com.deathknell.vellumnovel.data.work

import android.content.Context
import com.deathknell.vellumnovel.BuildConfig
import com.deathknell.vellumnovel.data.engine.LocalBookImporter
import com.deathknell.vellumnovel.data.local.PreferencesStore
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.migration.BulkImportCoordinator
import com.deathknell.vellumnovel.data.repository.LibraryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Everything that looks after the library: backup, chapter checks, storage, clean up, files from other apps. */
class CareCenter(
    context: Context,
    db: VellumDatabase,
    private val preferences: PreferencesStore,
    library: LibraryRepository,
    importer: LocalBookImporter,
    imports: BulkImportCoordinator,
    private val scope: CoroutineScope,
    /** The source ids of added plugins. */
    pluginIds: () -> Set<String> = { emptySet() },
    /** Many novels are being moved to another source. */
    isMoving: () -> Boolean = { false },
    /** Also checks saved Comics and Watch items for new chapters or episodes. */
    onCheckMedia: (suspend () -> List<NewChapters>)? = null,
    /** How much the saved comics, shows and films take. */
    mediaBytes: () -> Long = { 0L },
    pluginsNow: suspend () -> PluginSetup? = { null },
    bringBackPlugins: suspend (PluginSetup) -> Unit = {}
) {
    val state = CareState(context)
    val backups = BackupRunner(context, db, preferences, state, scope, pluginsNow, bringBackPlugins)
    val checks = ChapterChecks(context, db, preferences, library, state, scope, onCheckMedia = onCheckMedia)
    val opener = BookOpener(context, db, preferences, importer, imports, scope)
    val cleanup = CleanupRunner(context, db, scope)
    val storage = StorageCare(
        context, db, scope,
        importRunning = { imports.state.value.isActive || opener.state.value is OpeningState.Working },
        keepForUndo = { cleanup.undo.value?.hiddenIds.orEmpty() },
        pluginIds = pluginIds,
        mediaBytes = mediaBytes
    )
    val appUpdates = AppUpdates(
        context, state, scope, BuildConfig.UPDATE_FEED, BuildConfig.UPDATE_FILES, BuildConfig.VERSION_NAME,
        works = !BuildConfig.TEST_APP && !BuildConfig.DEBUG,
        appIsBusy = { isMoving() || imports.state.value.isActive || opener.state.value is OpeningState.Working || backups.state.value is BackupState.Working }
    )
    private val scheduler = CareScheduler(context)

    /** Called once when the app starts. Follows the settings from then on. */
    fun start() {
        scope.launch {
            preferences.preferencesFlow.map { it.updates }.distinctUntilChanged().collect {
                scheduler.chapterChecks(WorkPlans.chapterChecks(it))
            }
        }
        checks.follow()
        cleanup.dropOldUndo()
        if (state.notes.value.autoBackup) scheduler.autoBackup(WorkPlans.autoBackup(state.notes.value))
    }

    fun setAutoBackup(change: (CareNotes) -> CareNotes) {
        state.update(change)
        scheduler.autoBackup(WorkPlans.autoBackup(state.notes.value))
    }
}
