package org.onekash.kashcal.data.contacts

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.contacts.ContactEventSyncFixture.Row
import org.onekash.kashcal.reminder.ReminderAlarmFixture.Companion.DAY
import org.onekash.kashcal.reminder.ReminderAlarmFixture.Companion.HOUR
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tests which events the birthday and anniversary sync keeps for the contacts' date rows: compact
 * dates and date-times give one each, and a linked contact, whose parts can each hold the date,
 * spelled with and without a year, gives one per day.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class ContactEventSyncRowsTest {

    private lateinit var fixture: ContactEventSyncFixture

    private fun contacts(type: ContactEventType, vararg rows: Row) = runBlocking {
        fixture = ContactEventSyncFixture(type)
        fixture.seedCalendar()
        fixture.rows = rows.toList()
    }

    @After
    fun tearDown() = fixture.close()

    private suspend fun years() = fixture.events().map { ContactEventUtils.decodeEventYear(it.description) }

    private fun oneEventWithTheYear(type: ContactEventType, dates: List<String>) = runBlocking {
        contacts(type, *dates.map { Row("ann", "Ann", it) }.toTypedArray())

        assertEquals(ContactEventSyncResult.Success(added = 1, updated = 0, deleted = 0), fixture.sync())
        assertEquals(listOf(1985), years())
        repeat(2) { assertEquals(ContactEventSyncResult.Success(0, 0, 0), fixture.sync()) }
        assertEquals(1, fixture.events().size)

        fixture.rows = emptyList()
        assertEquals(ContactEventSyncResult.Success(added = 0, updated = 0, deleted = 1), fixture.sync())
        assertTrue(fixture.events().isEmpty())
    }

    @Test
    fun `a birthday with and without its year is one event with the year`() =
        oneEventWithTheYear(ContactEventType.BIRTHDAY, listOf("1985-04-12", "--04-12"))

    @Test
    fun `a birthday without its year read first is still one event with the year`() =
        oneEventWithTheYear(ContactEventType.BIRTHDAY, listOf("--04-12", "1985-04-12"))

    @Test
    fun `an anniversary with and without its year is one event with the year`() =
        oneEventWithTheYear(ContactEventType.ANNIVERSARY, listOf("--04-12", "1985-04-12"))

    @Test
    fun `two years for one day keep the earlier one in either row order`() = runBlocking {
        contacts(ContactEventType.BIRTHDAY, Row("ann", "Ann", "1987-04-12"), Row("ann", "Ann", "1985-04-12"))
        fixture.sync()
        assertEquals(listOf(1985), years())

        fixture.rows = fixture.rows.reversed()
        assertEquals(ContactEventSyncResult.Success(0, 0, 0), fixture.sync())
        assertEquals(listOf(1985), years())
    }

    /** Phones and sync apps also store compact dates and dates with a time. */
    @Test
    fun `compact dates and date-times give birthdays`() = runBlocking {
        contacts(
            ContactEventType.BIRTHDAY,
            Row("a", "A", "19780310"), Row("b", "B", "--0412"), Row("c", "C", "1985-04-12T08:00:00.000Z"),
        )

        assertEquals(ContactEventSyncResult.Success(added = 3, updated = 0, deleted = 0), fixture.sync())

        assertEquals(
            mapOf(
                ContactEventType.BIRTHDAY.getCaldavUrl("a", 3, 10) to 1978,
                ContactEventType.BIRTHDAY.getCaldavUrl("b", 4, 12) to null,
                ContactEventType.BIRTHDAY.getCaldavUrl("c", 4, 12) to 1985,
            ),
            fixture.events().associate { it.caldavUrl to ContactEventUtils.decodeEventYear(it.description) },
        )
    }

    @Test
    fun `different days and different contacts stay separate events`() = runBlocking {
        contacts(
            ContactEventType.BIRTHDAY,
            Row("ann", "Ann", "1985-04-12"), Row("ann", "Ann", "1985-12-04"), Row("bob", "Bob", "1985-04-12"),
        )
        assertEquals(3, fixture.sync().added)
        assertEquals(3, fixture.events().size)
    }

    @Test
    fun `duplicates stored earlier go at the next sync with their reminders`() = runBlocking {
        contacts(ContactEventType.BIRTHDAY, Row("ann", "Ann", "1985-04-12"))
        fixture.sync()
        val kept = fixture.events().single()
        val extra = kept.copy(id = fixture.database.eventsDao().insert(kept.copy(id = 0, uid = "extra@kashcal.birthday")))
        val start = System.currentTimeMillis() / DAY * DAY + 2 * DAY
        fixture.reminders.insertOccurrence(extra, start)
        val reminderId = fixture.reminders.insertReminderRow(extra, start, "PT9H", start + 9 * HOUR)
        fixture.reminders.scheduler.scheduleAlarm(reminderId, start + 9 * HOUR)
        assertTrue("alarm set", reminderId in fixture.reminders.armedReminders())

        assertEquals(ContactEventSyncResult.Success(added = 0, updated = 0, deleted = 1), fixture.sync())

        assertEquals(listOf(kept.id), fixture.events().map { it.id })
        assertEquals(null, fixture.reminders.reminderRow(reminderId))
        assertTrue("alarm gone", reminderId !in fixture.reminders.armedReminders())
    }
}
