package com.deathknell.vellumnovel.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import com.deathknell.vellumnovel.MainActivity
import com.deathknell.vellumnovel.R
import com.deathknell.vellumnovel.VellumApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the voice going with the screen off and shows its controls in the notifications, on the
 * lock screen and to headset buttons. Android shows media controls without asking for the
 * notification permission, so none is asked for here.
 */
class ReadAloudService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val voice: TtsController get() = (application as VellumApplication).container.ttsController
    private lateinit var session: MediaSession
    private var following: Job? = null
    private var pausedJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Read aloud", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Play and pause while a book is read aloud"
                setShowBadge(false)
            }
        )
        session = MediaSession(this, "VellumNovel").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = voice.resume()
                override fun onPause() = voice.pause()
                override fun onSkipToNext() = voice.nextParagraph()
                override fun onSkipToPrevious() = voice.previousParagraph()
                override fun onStop() = voice.stop()
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val state = voice.state.value
        showInFront(state)
        when (intent?.action) {
            ACTION_TOGGLE -> voice.toggle()
            ACTION_NEXT -> voice.nextParagraph()
            ACTION_PREVIOUS -> voice.previousParagraph()
            ACTION_STOP -> voice.stop()
        }
        if (following == null) following = scope.launch {
            // The sentence changes every few seconds and isn't shown here.
            voice.state.map { it.copy(sentence = null) }.distinctUntilChanged().collect(::update)
        }
        return START_NOT_STICKY
    }

    private fun update(state: TtsState) {
        if (!state.isActive) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        describe(state)
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(state))
        if (state.status == ListenStatus.PAUSED) {
            // A forgotten pause shouldn't hold the app in memory all night.
            if (pausedJob == null) pausedJob = scope.launch {
                delay(PAUSE_LIMIT_MS)
                voice.stop()
            }
        } else {
            pausedJob?.cancel()
            pausedJob = null
        }
    }

    private fun describe(state: TtsState) {
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, state.chapterTitle.ifBlank { state.bookTitle })
                .putString(MediaMetadata.METADATA_KEY_ARTIST, state.bookTitle)
                .build()
        )
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP
                )
                .setState(
                    if (state.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                    state.speed
                )
                .build()
        )
    }

    private fun showInFront(state: TtsState) {
        val shown = notification(state)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION, shown, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION, shown)
        }
    }

    private fun notification(state: TtsState): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_listen)
            .setContentTitle(state.chapterTitle.ifBlank { state.bookTitle }.ifBlank { "Read aloud" })
            .setContentText(state.bookTitle)
            .setContentIntent(open)
            .setDeleteIntent(command(ACTION_STOP))
            .setOngoing(state.isPlaying)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(action(android.R.drawable.ic_media_previous, "Previous paragraph", ACTION_PREVIOUS))
            .addAction(
                if (state.isPlaying) action(android.R.drawable.ic_media_pause, "Pause", ACTION_TOGGLE)
                else action(android.R.drawable.ic_media_play, "Play", ACTION_TOGGLE)
            )
            .addAction(action(android.R.drawable.ic_media_next, "Next paragraph", ACTION_NEXT))
            .addAction(action(android.R.drawable.ic_menu_close_clear_cancel, "Stop", ACTION_STOP))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun action(icon: Int, title: String, name: String): Notification.Action =
        Notification.Action.Builder(Icon.createWithResource(this, icon), title, command(name)).build()

    private fun command(name: String): PendingIntent = PendingIntent.getService(
        this, name.hashCode(),
        Intent(this, ReadAloudService::class.java).setAction(name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** The app was swiped away. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        voice.stop()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        scope.cancel()
        session.release()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "read_aloud"
        private const val NOTIFICATION = 4101
        private const val PAUSE_LIMIT_MS = 10 * 60_000L
        private const val ACTION_TOGGLE = "com.deathknell.vellumnovel.listen.TOGGLE"
        private const val ACTION_NEXT = "com.deathknell.vellumnovel.listen.NEXT"
        private const val ACTION_PREVIOUS = "com.deathknell.vellumnovel.listen.PREVIOUS"
        private const val ACTION_STOP = "com.deathknell.vellumnovel.listen.STOP"

        fun start(context: Context) {
            // Android may refuse this when the app isn't in front. The voice still works then, only
            // without a promise that it goes on when the screen turns off.
            runCatching { context.startForegroundService(Intent(context, ReadAloudService::class.java)) }
        }
    }
}
