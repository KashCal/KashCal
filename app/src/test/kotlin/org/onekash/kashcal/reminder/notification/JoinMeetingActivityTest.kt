package org.onekash.kashcal.reminder.notification

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class JoinMeetingActivityTest {

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val teams = "https://teams.microsoft.com/l/meetup-join/19%3ameeting_x%40thread.v2/0"

    private fun launch(url: String?, notificationId: Int = 7): JoinMeetingActivity {
        val intent = Intent(app, JoinMeetingActivity::class.java).apply {
            action = JoinMeetingActivity.ACTION_JOIN_MEETING
            if (url != null) putExtra(JoinMeetingActivity.EXTRA_JOIN_URL, url)
            putExtra(JoinMeetingActivity.EXTRA_NOTIFICATION_ID, notificationId)
        }
        return Robolectric.buildActivity(JoinMeetingActivity::class.java, intent).create().get()
    }

    private fun postNotification(id: Int) {
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("c", "c", NotificationManager.IMPORTANCE_DEFAULT))
        manager.notify(id, Notification.Builder(app, "c").setSmallIcon(android.R.drawable.ic_dialog_info).build())
    }

    @Test
    fun `join opens the meeting in a new task, clears the notification and finishes`() {
        postNotification(7)

        val activity = launch(teams, notificationId = 7)

        val started = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals(teams, started.dataString)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertNull(shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(7))
        assertTrue(activity.isFinishing)
    }

    @Test
    fun `an unsafe scheme opens nothing`() {
        val activity = launch("javascript:alert(1)")

        assertNull(shadowOf(activity).nextStartedActivity)
        assertTrue(activity.isFinishing)
    }

    @Test
    fun `a missing url opens nothing`() {
        val activity = launch(null)

        assertNull(shadowOf(activity).nextStartedActivity)
        assertTrue(activity.isFinishing)
    }

    @Test
    fun `two notifications' join actions keep their own urls`() {
        val zoom = "https://zoom.us/j/123456789"
        // Same request code on purpose: only the action and identifier tell them apart.
        val room = JoinMeetingActivity.pendingIntent(app, JoinMeetingActivity.ACTION_JOIN_MEETING, teams, 1, 5)
        val device = JoinMeetingActivity.pendingIntent(app, JoinMeetingActivity.ACTION_DEVICE_JOIN_MEETING, zoom, 2, 5)
        val device2 = JoinMeetingActivity.pendingIntent(
            app, JoinMeetingActivity.ACTION_DEVICE_JOIN_MEETING, "https://meet.google.com/abc-defg-hij", 3, 5
        )

        assertEquals(teams, shadowOf(room).savedIntent.getStringExtra(JoinMeetingActivity.EXTRA_JOIN_URL))
        assertEquals(zoom, shadowOf(device).savedIntent.getStringExtra(JoinMeetingActivity.EXTRA_JOIN_URL))
        assertEquals(
            "https://meet.google.com/abc-defg-hij",
            shadowOf(device2).savedIntent.getStringExtra(JoinMeetingActivity.EXTRA_JOIN_URL)
        )
        assertTrue(room != device && device != device2)
        assertNotNull(shadowOf(room).savedIntent.component)
        assertEquals(JoinMeetingActivity::class.java.name, shadowOf(room).savedIntent.component!!.className)
    }
}
