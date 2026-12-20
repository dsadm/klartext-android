package de.dsadm.klartext.meeting

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Start and stop of the recording service, as a seam so the ViewModel needs no Context. */
interface MeetingControl {
    fun start()
    fun stop()
}

class ServiceMeetingControl @Inject constructor(@ApplicationContext private val context: Context) : MeetingControl {
    override fun start() = MeetingService.start(context)
    override fun stop() = MeetingService.stop(context)
}

/** Off for the app as a whole, or only the channel "Meeting-Aufnahme" blocked. */
fun meetingNotificationsOff(context: Context): Boolean {
    val manager = NotificationManagerCompat.from(context)
    if (!manager.areNotificationsEnabled()) return true
    val channel = manager.getNotificationChannelCompat(MeetingService.CHANNEL_ID) ?: return false
    return channel.importance == NotificationManagerCompat.IMPORTANCE_NONE
}
