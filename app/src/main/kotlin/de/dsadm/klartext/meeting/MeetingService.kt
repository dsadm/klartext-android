package de.dsadm.klartext.meeting

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import de.dsadm.klartext.MainActivity
import de.dsadm.klartext.R
import de.dsadm.klartext.stt.meeting.MeetingEnd
import de.dsadm.klartext.stt.meeting.MeetingRecorder
import de.dsadm.klartext.stt.meeting.MeetingRecording
import de.dsadm.klartext.stt.meeting.MeetingState
import de.dsadm.klartext.stt.meeting.MeetingStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Keeps a meeting recording alive while the screen is off or another app is open.
 * Foreground service of type microphone, not exported. The recording itself and its state
 * live in [MeetingRecorder] / [MeetingRecording]; the service only holds the foreground slot
 * and the notification, and ends itself as soon as the recording is over.
 */
@AndroidEntryPoint
class MeetingService : Service() {
    @Inject lateinit var store: MeetingStore

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val main = Handler(Looper.getMainLooper())
    /** Only touched on the main thread. */
    private var recorder: MeetingRecorder? = null
    private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        when (intent?.action) {
            ACTION_START -> start()
            ACTION_STOP -> recorder?.stop() ?: stopIfIdle()
            else -> stopIfIdle()
        }
        // After the process died there is nothing to resume; the file holds what was written.
        return START_NOT_STICKY
    }

    private fun start() {
        if (recorder != null) return // already recording; a second tap changes nothing
        if (!MeetingRecording.claim()) {
            stopIfIdle()
            return
        }
        // Started with startService() from the visible app, not startForegroundService(): if the
        // system refuses the foreground start (e.g. microphone permission revoked on Android 14+),
        // we can simply report it and stop, without the "did not call startForeground" crash.
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(System.currentTimeMillis()), foregroundType())
        } catch (_: RuntimeException) {
            MeetingRecording.ended(MeetingEnd.FAILED)
            stopIfIdle()
            return
        }
        val started = MeetingRecorder(applicationContext, store)
        recorder = started
        started.start { reason ->
            main.post {
                // Let go of the recorder BEFORE the state turns Idle: a start tapped right after
                // must find this service free, not "already recording".
                if (recorder === started) recorder = null
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                MeetingRecording.ended(reason)
                stopIfIdle()
            }
        }
        scope.launch {
            val recording = MeetingRecording.state.first { it !is MeetingState.Starting }
            // The chronometer in the notification counts from the real start, no further updates needed.
            if (recording is MeetingState.Recording) showStartedAt(recording.startedAt)
        }
    }

    @SuppressLint("MissingPermission") // checked via areNotificationsEnabled()
    private fun showStartedAt(startedAt: Long) {
        val manager = NotificationManagerCompat.from(this)
        if (recorder != null && manager.areNotificationsEnabled()) manager.notify(NOTIFICATION_ID, notification(startedAt))
    }

    /** Stops only if no start arrived after the last one handled here (stopSelf with start id). */
    private fun stopIfIdle() {
        if (recorder == null) stopSelf(lastStartId)
    }

    override fun onDestroy() {
        recorder?.stop() // the end callback still publishes the state
        scope.cancel()
        super.onDestroy()
    }

    private fun foregroundType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0

    private fun notification(startedAt: Long): Notification {
        createChannel()
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .putExtra(EXTRA_OPEN_MEETINGS, true)
                // SINGLE_TOP: an open app gets the request in onNewIntent instead of being recreated,
                // which would cancel a running transcription.
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, MeetingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_meeting)
            .setContentTitle(getString(R.string.meetings_notification_title))
            .setContentText(getString(R.string.meetings_notification_text))
            .setWhen(startedAt)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)
            .addAction(0, getString(R.string.meetings_notification_stop), stop)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.meetings_channel), NotificationManager.IMPORTANCE_LOW).apply {
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        /** MainActivity opens the meetings screen when the notification is tapped. */
        const val EXTRA_OPEN_MEETINGS = "de.dsadm.klartext.OPEN_MEETINGS"
        private const val ACTION_START = "de.dsadm.klartext.meeting.START"
        private const val ACTION_STOP = "de.dsadm.klartext.meeting.STOP"
        internal const val CHANNEL_ID = "meetings"
        private const val NOTIFICATION_ID = 20

        /** Call from the visible app (the start button); the service then goes foreground itself. */
        fun start(context: Context) {
            try {
                context.startService(Intent(context, MeetingService::class.java).setAction(ACTION_START))
            } catch (_: IllegalStateException) {
                // App not in the foreground after all: Android refuses to start the service.
                if (MeetingRecording.claim()) MeetingRecording.ended(MeetingEnd.FAILED)
            }
        }

        fun stop(context: Context) {
            try {
                context.startService(Intent(context, MeetingService::class.java).setAction(ACTION_STOP))
            } catch (_: IllegalStateException) {
                // Not allowed from the background; while recording, the foreground service lets us.
            }
        }
    }
}
