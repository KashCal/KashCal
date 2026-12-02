package org.onekash.kashcal.domain.insights

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.calendar_provider.DeviceCalendar
import org.onekash.kashcal.data.calendar_provider.DeviceCalendarInstance
import org.onekash.kashcal.data.calendar_provider.FakeCalendarProviderRepository
import org.onekash.kashcal.data.db.KashCalDatabase
import org.onekash.kashcal.data.db.entity.Account
import org.onekash.kashcal.data.db.entity.Calendar
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.data.db.entity.Occurrence
import org.onekash.kashcal.data.preferences.KashCalDataStore
import org.onekash.kashcal.domain.model.AccountProvider
import org.onekash.kashcal.testutil.TestDatabases
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class InsightsRepositoryRecapTest {

    private lateinit var database: KashCalDatabase
    private lateinit var repository: InsightsRepository
    private lateinit var dataStore: KashCalDataStore
    private val calendarProviderRepository = FakeCalendarProviderRepository()
    private val testDispatcher = StandardTestDispatcher()
    private val zone = ZoneId.of("America/New_York")

    private var workId = 0L
    private var hiddenId = 0L
    private var feedId = 0L
    private var birthdaysId = 0L

    private val yearStart = LocalDate.of(2026, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
    private val yearEnd = LocalDate.of(2027, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()

    @Before
    fun setup() = runTest(testDispatcher) {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = TestDatabases.inMemory(context).allowMainThreadQueries().build()
        dataStore = KashCalDataStore(context)
        repository = InsightsRepository(
            context = context,
            occurrencesDao = database.occurrencesDao(),
            calendarsDao = database.calendarsDao(),
            calendarProviderRepository = calendarProviderRepository,
            dataStore = dataStore,
            ioDispatcher = testDispatcher,
        )
        val local = database.accountsDao().insert(
            Account(provider = AccountProvider.LOCAL, email = "me@example.test", displayName = "Jane Doe"),
        )
        val ics = database.accountsDao().insert(Account(provider = AccountProvider.ICS, email = "feeds"))
        val contacts = database.accountsDao().insert(Account(provider = AccountProvider.CONTACTS, email = "birthdays"))
        workId = insertCalendar(local, "Work", visible = true)
        hiddenId = insertCalendar(local, "Hidden", visible = false)
        feedId = insertCalendar(ics, "Holidays", visible = true)
        birthdaysId = insertCalendar(contacts, "Birthdays", visible = true)
    }

    @After
    fun teardown() {
        database.close()
    }

    private suspend fun insertCalendar(accountId: Long, name: String, visible: Boolean): Long =
        database.calendarsDao().insert(
            Calendar(
                accountId = accountId,
                caldavUrl = "https://example.test/$name/",
                displayName = name,
                color = 0xFF0000FF.toInt(),
                isVisible = visible,
            ),
        )

    private fun code(d: LocalDate) = d.year * 10000 + d.monthValue * 100 + d.dayOfMonth

    private suspend fun insert(
        calendarId: Long,
        title: String,
        date: LocalDate = LocalDate.of(2026, 3, 2),
        rrule: String? = null,
        exceptionOf: Long? = null,
        allDay: Boolean = false,
    ): Long {
        val start = if (allDay) date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        else date.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val end = if (allDay) start + 86_400_000 else start + 3_600_000
        val eventId = database.eventsDao().insert(
            Event(
                uid = "u-$title-${System.nanoTime()}@example.test",
                calendarId = calendarId,
                title = title,
                startTs = start,
                endTs = end,
                isAllDay = allDay,
                rrule = rrule,
                originalEventId = exceptionOf,
                dtstamp = 0,
            ),
        )
        database.occurrencesDao().insert(
            Occurrence(
                eventId = exceptionOf ?: eventId,
                exceptionEventId = if (exceptionOf != null) eventId else null,
                calendarId = calendarId,
                startTs = start,
                endTs = end,
                startDay = code(date),
                endDay = code(date),
            ),
        )
        return eventId
    }

    private fun deviceInstance(
        calendarId: Long,
        title: String,
        hasRrule: Boolean = false,
        originalId: Long? = null,
        date: LocalDate = LocalDate.of(2026, 4, 1),
    ): DeviceCalendarInstance {
        val start = date.atTime(15, 0).atZone(zone).toInstant().toEpochMilli()
        return DeviceCalendarInstance(
            instanceId = System.nanoTime(), eventId = System.nanoTime(), title = title,
            description = "", location = "", startTs = start, endTs = start + 3_600_000,
            startDay = code(date), endDay = code(date), isAllDay = false, hasRrule = hasRrule,
            rrule = if (hasRrule) "FREQ=WEEKLY" else null, reminders = emptyList(),
            calendarId = calendarId, calendarDisplayName = "Phone", calendarColor = 0xFF888888.toInt(),
            eventColor = null, status = 1, availability = 0, hasAlarm = false, selfAttendeeStatus = 0,
            isWritable = true, originalId = originalId, originalInstanceTime = null, timezone = "UTC",
            eventStartTs = start,
        )
    }

    @Test
    fun `returns room occurrences with title and the calendar's account names`() = runTest(testDispatcher) {
        insert(workId, "Standup")
        val r = repository.getRecapOccurrences(yearStart, yearEnd, zone)
        assertEquals(listOf("Standup"), r.occurrences.map { it.title })
        assertEquals(20260302, r.occurrences.single().startDay)
        val cal = r.calendars.getValue(workId)
        assertEquals("Work", cal.name)
        assertEquals(setOf("me@example.test", "Jane Doe"), cal.accountNames)
    }

    @Test
    fun `leaves out feed and birthday calendars`() = runTest(testDispatcher) {
        insert(workId, "Standup")
        insert(feedId, "Holiday", allDay = true)
        insert(birthdaysId, "Sam's birthday", allDay = true)
        val r = repository.getRecapOccurrences(yearStart, yearEnd, zone)
        assertEquals(listOf("Standup"), r.occurrences.map { it.title })
        assertFalse(r.calendars.containsKey(feedId))
        assertFalse(r.calendars.containsKey(birthdaysId))
    }

    @Test
    fun `leaves out a hidden room calendar`() = runTest(testDispatcher) {
        insert(workId, "Standup")
        insert(hiddenId, "Secret")
        val r = repository.getRecapOccurrences(yearStart, yearEnd, zone)
        assertEquals(listOf("Standup"), r.occurrences.map { it.title })
    }

    @Test
    fun `all-day rows keep their UTC day code`() = runTest(testDispatcher) {
        insert(workId, "Trip", date = LocalDate.of(2026, 3, 1), allDay = true)
        val r = repository.getRecapOccurrences(yearStart, yearEnd, zone)
        assertEquals(20260301, r.occurrences.single().startDay)
        assertTrue(r.occurrences.single().isAllDay)
    }

    @Test
    fun `series occurrences and edited occurrences are repeating`() = runTest(testDispatcher) {
        val master = insert(workId, "Gym", rrule = "FREQ=WEEKLY")
        insert(workId, "Gym moved", date = LocalDate.of(2026, 3, 9), exceptionOf = master)
        insert(workId, "Dentist", date = LocalDate.of(2026, 3, 10))
        val byTitle = repository.getRecapOccurrences(yearStart, yearEnd, zone).occurrences.associateBy { it.title }
        assertTrue(byTitle.getValue("Gym").isRepeating)
        assertTrue(byTitle.getValue("Gym moved").isRepeating)
        assertFalse(byTitle.getValue("Dentist").isRepeating)
    }

    @Test
    fun `device occurrences of visible calendars come with account names`() = runTest(testDispatcher) {
        dataStore.setDeviceCalendarsEnabled(true)
        dataStore.setEnabledDeviceCalendarIds(setOf(7L, 8L))
        dataStore.setHiddenDeviceCalendarIds(setOf(8L))
        calendarProviderRepository.instances = listOf(
            deviceInstance(7, "Swim", hasRrule = true),
            deviceInstance(7, "Swim moved", originalId = 42),
            deviceInstance(7, "Lunch"),
            deviceInstance(8, "Hidden dentist"),
        )
        calendarProviderRepository.calendars = listOf(
            DeviceCalendar(id = 7, displayName = "Phone", color = 0, accountName = "user@example.test",
                accountType = "com.google", visible = true, accessLevel = 700),
        )
        val r = repository.getRecapOccurrences(yearStart, yearEnd, zone)
        assertEquals(setOf(7L), calendarProviderRepository.dayRangeCalls.single().calendarIds)
        assertFalse(r.occurrences.any { it.title == "Hidden dentist" })
        val byTitle = r.occurrences.associateBy { it.title }
        assertTrue(byTitle.getValue("Swim").isRepeating)
        assertTrue(byTitle.getValue("Swim moved").isRepeating)
        assertFalse(byTitle.getValue("Lunch").isRepeating)
        assertEquals(setOf("user@example.test"), r.calendars.getValue(-7L).accountNames)
        assertEquals("Phone", r.calendars.getValue(-7L).name)
    }

    @Test
    fun `device query reaches one day past each end of the range`() = runTest(testDispatcher) {
        dataStore.setDeviceCalendarsEnabled(true)
        dataStore.setEnabledDeviceCalendarIds(setOf(7L))
        repository.getRecapOccurrences(yearStart, yearEnd, zone)
        val call = calendarProviderRepository.dayRangeCalls.single()
        assertEquals(20251231 to 20270101, call.startDayCode to call.endDayCode)
    }

    @Test
    fun `a revoked calendar permission falls back to room occurrences`() = runTest(testDispatcher) {
        insert(workId, "Standup")
        dataStore.setDeviceCalendarsEnabled(true)
        dataStore.setEnabledDeviceCalendarIds(setOf(7L))
        calendarProviderRepository.shouldThrowSecurityException = true
        val r = repository.getRecapOccurrences(yearStart, yearEnd, zone)
        assertEquals(listOf("Standup"), r.occurrences.map { it.title })
    }
}
