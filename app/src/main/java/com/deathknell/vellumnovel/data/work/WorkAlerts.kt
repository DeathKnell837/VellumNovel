package com.deathknell.vellumnovel.data.work

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.deathknell.vellumnovel.MainActivity
import com.deathknell.vellumnovel.R
import com.deathknell.vellumnovel.VellumApplication
import com.deathknell.vellumnovel.data.media.MediaDownload
import com.deathknell.vellumnovel.data.migration.BulkMoveState
import com.deathknell.vellumnovel.data.repository.DownloadProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What a notification says. [opensMoves] is about finding sources, everything else opens the library. */
data class WorkText(val title: String, val text: String, val done: Int = 0, val total: Int = 0, val opensMoves: Boolean = false)

/** The words of the notifications. No Android in it, so it can be tested. */
object WorkTexts {
    fun running(downloads: Collection<DownloadProgress>, moves: BulkMoveState, titleOf: (String) -> String): WorkText? {
        val active = downloads.filter { it.isActive }
        val now = active.firstOrNull { !it.isWaiting } ?: active.firstOrNull()
        return when {
            now != null -> WorkText(
                "Saving ${titleOf(now.novelId)}",
                (if (now.isWaiting || now.total <= 1) "Getting ready" else "${now.completed} of ${now.total} chapters") +
                    (active.size - 1).let { if (it > 0) ", ${novels(it)} waiting" else "" },
                now.completed, if (now.total > 1) now.total else 0
            )
            moves.running -> WorkText("Finding sources", "${moves.done} of ${moves.total} novels, ${moves.moved} moved", moves.done, moves.total, opensMoves = true)
            else -> null
        }
    }

    /** [ended] holds the last word on each novel. Null when there is nothing worth telling. */
    fun saved(ended: Collection<DownloadProgress>, titleOf: (String) -> String): WorkText? {
        val bad = ended.filter { it.error != null }
        val good = ended.filter { it.error == null && it.completed > 0 }
        return when {
            bad.isNotEmpty() -> WorkText(
                if (bad.size == 1) "Not everything was saved" else "${novels(bad.size)} are not fully saved",
                bad.joinToString(", ") { titleOf(it.novelId) } + ". Open the app to try again."
            )
            good.size == 1 -> WorkText("Saved for offline reading", titleOf(good[0].novelId) + if (good[0].total > 1) ", ${good[0].completed} chapters" else "")
            good.isNotEmpty() -> WorkText("${novels(good.size)} saved for offline reading", good.joinToString(", ") { titleOf(it.novelId) })
            else -> null
        }
    }

    fun mediaSaved(all: List<MediaDownload>): WorkText? {
        val good = all.filter { it.state == MediaDownload.State.DONE }
        val bad = all.filter { it.state == MediaDownload.State.FAILED }
        fun names(some: List<MediaDownload>) = some.map { it.item.title }.distinct().let { n -> n.take(3).joinToString(", ") + if (n.size > 3) " and more" else "" }
        return when {
            bad.isNotEmpty() -> WorkText("Not everything was saved", names(bad) + ". Open Downloads to try again.")
            good.size == 1 -> WorkText("Saved for offline", good[0].item.title)
            good.isNotEmpty() -> WorkText("${good.size} saved for offline", names(good))
            else -> null
        }
    }

    fun moved(s: BulkMoveState): WorkText? {
        if (s.total == 0) return null
        val left = s.total - s.moved - s.stay
        return WorkText(
            if (s.problem.isEmpty()) "Finding sources is done" else "Finding sources stopped",
            "${novels(s.moved)} moved" + (if (s.stay > 0) ", ${s.stay} stay where they are" else "") + (if (left > 0) ", $left left" else "") + ".", opensMoves = true
        )
    }

    private fun novels(n: Int) = if (n == 1) "1 novel" else "$n novels"
}

/** Tells about long work outside the app: how far it is, and once when it is done. */
class WorkAlerts(
    private val context: Context,
    private val scope: CoroutineScope,
    private val downloads: Flow<Map<String, DownloadProgress>>,
    private val moves: Flow<BulkMoveState>,
    /** A title that may be seen by others on the lock screen. */
    private val titleOf: suspend (String) -> String,
    private val stopAll: () -> Unit,
    /** Comics, shows and films that are being saved. */
    private val media: Flow<WorkText?> = flowOf(null)
) {
    private val titles = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val ended = LinkedHashMap<String, DownloadProgress>()

    val now: StateFlow<WorkText?> = combine(downloads, moves, media) { d, m, saving ->
        d.values.filter { it.isActive }.forEach { known(it.novelId) }
        WorkTexts.running(d.values, m) { titles[it] ?: "a novel" } ?: saving
    }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, null)

    private suspend fun known(id: String): String = titles[id] ?: titleOf(id).also { titles[id] = it }

    /** The queue tells this about every novel it is done with. */
    fun downloadEnded(p: DownloadProgress) = synchronized(ended) { ended[p.novelId] = p; Unit }

    fun start() {
        scope.launch {
            now.map { it != null }.distinctUntilChanged().collect { busy ->
                // Android allows this only while the app is on the screen, which it is when the reader starts something.
                if (busy) showAgain()
            }
        }
        scope.launch {
            downloads.map { d -> d.values.any { it.isActive } }.distinctUntilChanged().collect { busy ->
                if (busy) return@collect
                val all = synchronized(ended) { ended.values.toList().also { ended.clear() } }
                all.forEach { known(it.novelId) }
                WorkTexts.saved(all) { titles[it] ?: "a novel" }?.let { tell(it, SAVED) }
                titles.clear()
            }
        }
        scope.launch {
            var ran = false
            moves.collect { s ->
                if (ran && !s.running) WorkTexts.moved(s)?.let { tell(it, MOVED) }
                ran = s.running
            }
        }
    }

    /** Comics, shows and films that are done, or could not be saved. */
    fun mediaEnded(all: List<MediaDownload>) { WorkTexts.mediaSaved(all)?.let { tell(it, MEDIA_SAVED) } }

    /** Starts the service, or has it send its notification once more. */
    fun showAgain() {
        if (now.value != null) runCatching { ContextCompat.startForegroundService(context, Intent(context, WorkService::class.java)) }
    }

    fun stop() = stopAll()

    private fun tell(t: WorkText, id: Int) {
        if (!mayNotify(context)) return
        runCatching {
            NotificationManagerCompat.from(context).notify(
                id, base(context, DONE, t).setAutoCancel(true).setStyle(NotificationCompat.BigTextStyle().bigText(t.text)).build()
            )
        }
    }

    companion object {
        private const val RUNNING = "work"
        private const val DONE = "work_done"
        private const val SAVED = 52
        private const val MOVED = 53
        private const val MEDIA_SAVED = 54

        fun mayNotify(context: Context): Boolean = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        private fun base(context: Context, channel: String, t: WorkText): NotificationCompat.Builder {
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannels(
                listOf(
                    NotificationChannel(RUNNING, "Downloads and moving", NotificationManager.IMPORTANCE_LOW)
                        .apply { description = "How far saving and finding sources is." },
                    NotificationChannel(DONE, "Finished downloads and moves", NotificationManager.IMPORTANCE_DEFAULT)
                        .apply { description = "Tells you once when it is done." }
                )
            )
            val open = Intent(context, MainActivity::class.java)
                .setAction(if (t.opensMoves) MainActivity.ACTION_OPEN_MOVES else MainActivity.ACTION_OPEN_LIBRARY)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(t.title)
                .setContentText(t.text)
                .setContentIntent(PendingIntent.getActivity(context, if (t.opensMoves) 3 else 2, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }

        internal fun progress(context: Context, t: WorkText): Notification = base(context, RUNNING, t)
            .setProgress(t.total, t.done, t.total == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .addAction(
                0, "Stop",
                PendingIntent.getService(context, 4, Intent(context, WorkService::class.java).setAction(WorkService.STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )
            .build()
    }
}

/** Keeps the app alive while something long runs. The work itself is done elsewhere. */
class WorkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var following: Job? = null
    private var awake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val alerts = (application as VellumApplication).container.alerts
        val first = WorkAlerts.progress(this, alerts.now.value ?: WorkText("Working", "Almost done"))
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, first)
        }
        if (intent?.action == STOP) alerts.stop()
        if (awake == null) awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vellumnovel:work").apply { acquire(LONGEST_MS) }
        if (following == null) following = scope.launch {
            alerts.now.collect { t ->
                if (t == null) return@collect end()
                getSystemService(NotificationManager::class.java).notify(ID, WorkAlerts.progress(this@WorkService, t))
                delay(700) // Android drops notifications that change too often
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15 gives this kind of work six hours a day. */
    override fun onTimeout(startId: Int, fgsType: Int) = end()

    private fun end() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        awake?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    companion object {
        const val STOP = "com.deathknell.vellumnovel.STOP_WORK"
        private const val ID = 51
        private const val LONGEST_MS = 3 * 3_600_000L
    }
}
