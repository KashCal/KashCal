package org.onekash.kashcal.reminder.notification

import android.app.Activity
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationCompat
import org.onekash.kashcal.R
import org.onekash.kashcal.util.text.shouldOpenExternally

/**
 * Opens a meeting from a reminder notification's Join action, clears that notification and
 * finishes without drawing anything.
 *
 * The action can't wrap the meeting's VIEW intent directly: a notification's PendingIntent must
 * name its target class (CWE-927), and on Android 12+ a receiver or service started from a
 * notification can't start an activity (the notification trampoline restriction), so an activity
 * of this app has to start it. A URL failing [shouldOpenExternally], or none, opens nothing.
 */
class JoinMeetingActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, NO_NOTIFICATION)
        if (notificationId != NO_NOTIFICATION) {
            getSystemService(NotificationManager::class.java)?.cancel(notificationId)
        }
        val url = intent.getStringExtra(EXTRA_JOIN_URL)
        if (url != null && shouldOpenExternally(url)) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) {
                // No app opens it, or the app that would refuses this caller. Never log the URL:
                // it can carry the meeting's passcode.
                Log.w(TAG, "Couldn't open the meeting link: ${e.javaClass.simpleName}")
            }
        }
        finish()
    }

    companion object {
        private const val TAG = "JoinMeetingActivity"
        private const val NO_NOTIFICATION = -1

        /** Join action of a Room event's reminder. */
        const val ACTION_JOIN_MEETING = "org.onekash.kashcal.JOIN_MEETING"

        /** Join action of a device-calendar event's reminder. */
        const val ACTION_DEVICE_JOIN_MEETING = "org.onekash.kashcal.DEVICE_JOIN_MEETING"

        const val EXTRA_JOIN_URL = "join_url"
        const val EXTRA_NOTIFICATION_ID = "join_notification_id"

        /**
         * Adds Join for [url] on notification [notificationId] to [builder] ([pendingIntent]).
         * Callers add it before Snooze and Dismiss, so Join is the first action.
         */
        fun addJoinAction(
            builder: NotificationCompat.Builder,
            context: Context,
            action: String,
            url: String,
            notificationId: Int,
            requestCode: Int,
        ) {
            builder.addAction(
                android.R.drawable.presence_video_online,
                context.getString(R.string.action_join),
                pendingIntent(context, action, url, notificationId, requestCode)
            )
        }

        /**
         * Returns the Join action's PendingIntent for [url] on notification [notificationId].
         *
         * Two PendingIntents are the same one when their request code and intent match apart from
         * extras, and then the later one's URL replaces the earlier's. The per-source [action]
         * and the identifier holding [notificationId] keep each notification's Join its own.
         */
        internal fun pendingIntent(
            context: Context,
            action: String,
            url: String,
            notificationId: Int,
            requestCode: Int,
        ): PendingIntent {
            val intent = Intent(context, JoinMeetingActivity::class.java).apply {
                this.action = action
                identifier = "$action:$notificationId"
                putExtra(EXTRA_JOIN_URL, url)
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            }
            return PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
