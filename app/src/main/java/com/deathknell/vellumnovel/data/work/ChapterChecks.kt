package com.deathknell.vellumnovel.data.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.deathknell.vellumnovel.MainActivity
import com.deathknell.vellumnovel.R
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.PreferencesStore
import com.deathknell.vellumnovel.data.local.VellumDatabase
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.repository.LibraryRepository
import com.deathknell.vellumnovel.data.repository.UpdateCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

/** Looks for new chapters, by hand from the page or by itself from [ChapterCheckWorker]. */
class ChapterChecks(
    private val context: Context,
    private val db: VellumDatabase,
    private val preferences: PreferencesStore,
    private val library: LibraryRepository,
    private val notes: CareState,
    private val scope: CoroutineScope,
    private val onCheckMedia: (suspend () -> List<NewChapters>)? = null
) {
    private val busy = AtomicBoolean(false)
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    fun checkNow() {
        scope.launch { check(byItself = false) }
    }

    /** Returns false when it could not run at all. */
    suspend fun check(byItself: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (library.updateCheckRunning.value || !busy.compareAndSet(false, true)) return@withContext true
        _running.value = true
        val startedAt = System.currentTimeMillis()
        try {
            val media = try {
                withTimeoutOrNull(MEDIA_MS) { onCheckMedia?.invoke() }.orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (db.novelDao().getLibraryOnce().none { LibraryRepository.isOnlineSource(it.sourceId) }) {
                note(startedAt, media, if (media.isEmpty()) CheckEnd.NOTHING_TO_CHECK else CheckEnd.DONE)
                if (byItself) tell(media)
                return@withContext true
            }
            // Android ends background work after ten minutes. Stopping a little sooner keeps what was found.
            val limit = if (byItself) 9 * 60_000L else 60 * 60_000L
            val finished = withTimeoutOrNull(limit) { library.checkAllLibraryUpdates() } != null
            val found = foundSince(startedAt) + media
            note(startedAt, found, if (finished) endOf(library.updateCheck.value) else CheckEnd.STOPPED_EARLY, library.updateCheck.value)
            if (byItself) tell(found)
            true
        } catch (ce: CancellationException) {
            // The phone took the Wi-Fi or the battery away. What was found so far is saved.
            withContext(NonCancellable) { note(startedAt, foundSince(startedAt), CheckEnd.STOPPED_EARLY) }
            throw ce
        } catch (e: Exception) {
            note(startedAt, foundSince(startedAt), CheckEnd.SOME_LEFT, UpdateCheck(problem = PlainError.of(e)))
            false
        } finally {
            _running.value = false
            busy.set(false)
        }
    }

    /** The repository writes each new chapter down when it finds it, so this works however the check ended. */
    private suspend fun foundSince(startedAt: Long): List<NewChapters> {
        val byNovel = db.chapterUpdateDao().getAllOnce().filter { it.foundAt >= startedAt }.groupBy { it.novelId }
        return byNovel.mapNotNull { (id, rows) ->
            val novel = db.novelDao().getById(id) ?: return@mapNotNull null
            val nsfw = db.contentRatingDao().getById(id)?.effective == ContentRating.NSFW
            NewChapters(id, novel.title, rows.size, nsfw)
        }
    }

    private fun note(at: Long, found: List<NewChapters>, end: CheckEnd, check: UpdateCheck = UpdateCheck()) = notes.update {
        it.copy(
            lastCheckAt = at, lastCheckNovels = found.size, lastCheckChapters = found.sumOf { n -> n.count },
            lastCheckEnd = end.name, lastCheckSite = check.siteCheck?.sourceName.orEmpty(),
            lastCheckLeft = check.couldNotCheck, lastCheckProblem = check.problem.orEmpty()
        )
    }

    /** Recent starts checks of its own. Their result belongs on the page too. */
    fun follow() {
        scope.launch(Dispatchers.IO) {
            var startedAt = 0L
            library.updateCheckRunning.collect { running ->
                if (running) {
                    startedAt = if (busy.get()) 0L else System.currentTimeMillis()
                } else if (startedAt > 0L) {
                    val check = library.updateCheck.value
                    if (check.total > 0) note(startedAt, foundSince(startedAt), endOf(check), check)
                    startedAt = 0L
                }
            }
        }
    }

    private suspend fun tell(found: List<NewChapters>) {
        val prefs = preferences.preferencesFlow.first()
        if (!prefs.updates.notify || !mayNotify(context)) return
        val notice = ChapterNotices.compose(found, prefs.content.hideNsfwInRecent) ?: return
        makeChannel(context)
        val open = PendingIntent.getActivity(
            context, 1,
            Intent(context, MainActivity::class.java)
                .setAction(if (found.all { it.isMedia }) (if (found.any { it.isVideo }) MainActivity.ACTION_OPEN_WATCH else MainActivity.ACTION_OPEN_COMICS) else MainActivity.ACTION_OPEN_RECENT)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val style = NotificationCompat.InboxStyle().setBigContentTitle(notice.title)
        notice.lines.forEach { style.addLine(it) }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(notice.title)
            .setContentText(notice.text)
            .setStyle(style)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .build()
        // One id: a new notification takes the place of the last one.
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification) }
    }

    companion object {
        fun endOf(check: UpdateCheck): CheckEnd = when {
            check.siteCheck != null -> CheckEnd.SITE_CHECK
            check.couldNotCheck > 0 -> CheckEnd.SOME_LEFT
            else -> CheckEnd.DONE
        }

        const val CHANNEL = "new_chapters"
        private const val NOTIFICATION_ID = 41
        private const val MEDIA_MS = 3 * 60_000L

        fun mayNotify(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return false
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
            val channel = context.getSystemService(NotificationManager::class.java)?.getNotificationChannel(CHANNEL) ?: return true
            return channel.importance != NotificationManager.IMPORTANCE_NONE
        }

        fun makeChannel(context: Context) {
            val channel = NotificationChannel(CHANNEL, "New chapters", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Tells you when what you saved has new chapters or episodes."
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }
}
