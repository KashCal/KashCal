package org.onekash.kashcal.data.contacts

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.mockk.coEvery
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.contacts.ContactEventSyncFixture.Row
import org.onekash.kashcal.reminder.notification.ReminderNotificationChannels
import org.onekash.kashcal.reminder.notification.ReminderNotificationManager
import org.onekash.kashcal.reminder.receiver.ReminderAlarmReceiver
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.TimeZone

/**
 * Tests the title a birthday or anniversary reminder shows when its alarm fires, through the real
 * sync, scheduler, receiver and notification builder. The reminder row stores only the contact's
 * name, as rows written by earlier versions do; the phone is west of UTC and the date is January 1.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class ContactEventReminderTitleTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var savedZone: TimeZone
    private var fixture: ContactEventSyncFixture? = null
    private val nextYear = LocalDate.now(ZoneOffset.UTC).year + 1

    @Before
    fun setUp() {
        savedZone = TimeZone.getDefault()
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun tearDown() {
        fixture?.close()
        TimeZone.setDefault(savedZone)
    }

    private fun firedTitle(type: ContactEventType, startDate: String): String? = runBlocking {
        val contacts = ContactEventSyncFixture(type).also { fixture = it }
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
        contacts.seedCalendar()
        coEvery { contacts.dataStore.getTimeFormat() } returns "system"
        contacts.rows = listOf(Row("ann", "Ann", startDate))
        contacts.sync()
        val newYear = LocalDate.of(nextYear, 1, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val reminderId = contacts.reminders.insertReminderRow(
            contacts.events().single(), newYear, "-PT15H", System.currentTimeMillis() - 1_000,
        )
        assertEquals("Ann", contacts.reminders.reminderRow(reminderId)?.eventTitle)

        fire(contacts, reminderId)
    }

    /** Fires [reminderId]'s alarm and returns the title of the notification it posts. */
    private suspend fun fire(contacts: ContactEventSyncFixture, reminderId: Long): String? {
        val channels = ReminderNotificationChannels(context).apply { createChannels() }
        ReminderAlarmReceiver().handleAlarm(
            contacts.reminders.scheduler,
            ReminderNotificationManager(context, channels, contacts.dataStore),
            reminderId,
        )

        val posted = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications
        return posted.mapNotNull { it.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() }.firstOrNull()
    }

    @Test
    fun `another event's reminder shows the title it was scheduled with`() = runBlocking {
        val contacts = ContactEventSyncFixture(ContactEventType.BIRTHDAY).also { fixture = it }
        contacts.reminders.seedCalendar()
        coEvery { contacts.dataStore.getTimeFormat() } returns "system"
        val start = System.currentTimeMillis() + 600_000
        val event = contacts.reminders.insertEvent("Standup", start, listOf("-PT15M"))
        val reminderId = contacts.reminders.insertReminderRow(event, start, "-PT15M", System.currentTimeMillis() - 1_000)
        contacts.database.eventsDao().update(event.copy(title = "Renamed since"))

        assertEquals("Standup", fire(contacts, reminderId))
    }

    @Test
    fun `a birthday reminder shows whose birthday and the age`() {
        val age = ContactEventUtils.formatOrdinal(nextYear - 1990)
        assertEquals("Ann's $age Birthday", firedTitle(ContactEventType.BIRTHDAY, "1990-01-01"))
    }

    @Test
    fun `an anniversary reminder shows whose anniversary and the count`() {
        val years = ContactEventUtils.formatOrdinal(nextYear - 2017)
        assertEquals("Ann's $years Anniversary", firedTitle(ContactEventType.ANNIVERSARY, "2017-01-01"))
    }

    @Test
    fun `a birthday without a year still says it is a birthday`() {
        assertEquals("Ann's Birthday", firedTitle(ContactEventType.BIRTHDAY, "--01-01"))
    }

    @Test
    @Config(qualifiers = "de")
    fun `the title is in the app's language`() {
        assertEquals("${nextYear - 1990}. Geburtstag von Ann", firedTitle(ContactEventType.BIRTHDAY, "1990-01-01"))
    }
}
