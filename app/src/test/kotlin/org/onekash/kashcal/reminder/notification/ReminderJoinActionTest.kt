package org.onekash.kashcal.reminder.notification

import android.app.Notification
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.db.entity.ScheduledReminder
import org.onekash.kashcal.data.preferences.KashCalDataStore
import org.onekash.kashcal.domain.meeting.resolveMeetingDisplay
import org.onekash.kashcal.reminder.device.DeviceCalendarReminderNotificationManager
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * Tests the Join action and the header text of the Room and device reminder notifications for an
 * event with a meeting link.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class ReminderJoinActionTest {

    private lateinit var context: Context
    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var dataStoreFile: File
    private lateinit var room: ReminderNotificationManager
    private lateinit var device: DeviceCalendarReminderNotificationManager
    private lateinit var channels: ReminderNotificationChannels

    private val teams = "https://teams.microsoft.com/l/meetup-join/19%3ameeting_x%40thread.v2/0"
    private val meet = "https://meet.google.com/abc-defg-hij"

    @Before
    fun setup() {
        context = RuntimeEnvironment.getApplication()
        channels = ReminderNotificationChannels(context)
        channels.createChannels()
        dataStoreScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        dataStoreFile = File(context.filesDir, "join_prefs_${System.nanoTime()}.preferences_pb")
        val dataStore = KashCalDataStore(context, PreferenceDataStoreFactory.create(scope = dataStoreScope) { dataStoreFile })
        room = ReminderNotificationManager(context, channels, dataStore)
        device = DeviceCalendarReminderNotificationManager(context, channels, dataStore)
    }

    @After
    fun tearDown() {
        dataStoreScope.cancel()
        dataStoreFile.delete()
    }

    private fun reminder(location: String?) = ScheduledReminder(
        id = 42L,
        eventId = 100L,
        occurrenceTime = System.currentTimeMillis() + 900_000,
        triggerTime = System.currentTimeMillis(),
        reminderOffset = "-PT15M",
        eventTitle = "Video interview",
        eventLocation = location,
        calendarColor = 0xFF0000,
    )

    private fun titles(notification: Notification) = notification.actions.map { it.title.toString() }

    private fun subText(notification: Notification) =
        notification.extras.getCharSequence(NotificationCompat.EXTRA_SUB_TEXT)?.toString()

    @Test
    fun `a room reminder with a meeting location has join first and names the platform`() = runBlocking {
        val notification = room.buildNotification(reminder(teams))

        assertEquals(listOf("Join", "Snooze", "Dismiss"), titles(notification))
        assertEquals("Microsoft Teams", subText(notification))
        val join = shadowOf(notification.actions[0].actionIntent).savedIntent
        assertEquals(JoinMeetingActivity::class.java.name, join.component!!.className)
        assertEquals(JoinMeetingActivity.ACTION_JOIN_MEETING, join.action)
        assertEquals(teams, join.getStringExtra(JoinMeetingActivity.EXTRA_JOIN_URL))
        assertEquals(channels.getNotificationId(42L), join.getIntExtra(JoinMeetingActivity.EXTRA_NOTIFICATION_ID, -1))
    }

    @Test
    fun `a room reminder without a link keeps snooze and dismiss only`() = runBlocking {
        val notification = room.buildNotification(reminder("Room 4B"))

        assertEquals(listOf("Snooze", "Dismiss"), titles(notification))
        assertEquals("Room 4B", subText(notification))
    }

    @Test
    fun `a room reminder takes the link the alarm resolved from the event`() = runBlocking {
        val meeting = resolveMeetingDisplay("Room 4B", meet, null)
        val notification = room.buildNotification(reminder("Room 4B"), meeting)

        assertEquals("Join", titles(notification).first())
        assertEquals("Room 4B · Google Meet", subText(notification))
    }

    @Test
    fun `a device reminder with a join url has join first and keeps it through snooze`() = runBlocking {
        val notification = device.buildNotification(
            eventId = 100L,
            occurrenceTs = System.currentTimeMillis() + 900_000,
            title = "Sync",
            location = "Room 4B",
            isAllDay = false,
            calendarColor = 0xFF0000,
            calendarId = 1L,
            triggerTime = System.currentTimeMillis(),
            notificationId = 20001,
            joinUrl = meet,
        )

        assertEquals(listOf("Join", "Snooze", "Dismiss"), titles(notification))
        assertEquals("Room 4B · Google Meet", subText(notification))
        val join = shadowOf(notification.actions[0].actionIntent).savedIntent
        assertEquals(JoinMeetingActivity.ACTION_DEVICE_JOIN_MEETING, join.action)
        assertEquals(meet, join.getStringExtra(JoinMeetingActivity.EXTRA_JOIN_URL))
        val snooze = shadowOf(notification.actions[1].actionIntent).savedIntent
        assertEquals(meet, snooze.getStringExtra(DeviceCalendarReminderNotificationManager.EXTRA_JOIN_URL))
    }

    @Test
    fun `a device reminder with a meeting location names the platform without the url`() = runBlocking {
        val notification = device.buildNotification(
            eventId = 100L,
            occurrenceTs = System.currentTimeMillis() + 900_000,
            title = "Sync",
            location = teams,
            isAllDay = false,
            calendarColor = 0xFF0000,
            calendarId = 1L,
            triggerTime = System.currentTimeMillis(),
            notificationId = 20001,
            joinUrl = teams,
        )

        assertEquals("Microsoft Teams", subText(notification))
    }
}
