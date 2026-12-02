package org.onekash.kashcal.domain.recap

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.calendar_provider.FakeCalendarProviderRepository
import org.onekash.kashcal.data.db.KashCalDatabase
import org.onekash.kashcal.data.db.entity.Account
import org.onekash.kashcal.data.db.entity.Calendar
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.data.db.entity.Occurrence
import org.onekash.kashcal.data.preferences.KashCalDataStore
import org.onekash.kashcal.domain.insights.InsightsRepository
import org.onekash.kashcal.domain.model.AccountProvider
import org.onekash.kashcal.testutil.TestDatabases
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class YearRecapReaderTest {

    private lateinit var database: KashCalDatabase
    private lateinit var dataStore: KashCalDataStore
    private lateinit var reader: YearRecapReader
    private val provider = FakeCalendarProviderRepository()
    private val dispatcher = StandardTestDispatcher()
    private val zone = ZoneId.of("America/New_York")

    @Before
    fun setup() = runTest(dispatcher) {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = TestDatabases.inMemory(context).allowMainThreadQueries().build()
        dataStore = KashCalDataStore(context)
        dataStore.setSyncPastDays(365)
        dataStore.setDeviceCalendarsEnabled(false)
        val repository = InsightsRepository(
            context, database.occurrencesDao(), database.calendarsDao(), provider, dataStore, dispatcher,
        )
        reader = YearRecapReader(repository, dataStore)
        val account = database.accountsDao().insert(Account(provider = AccountProvider.LOCAL, email = "me@example.test"))
        val calendar = database.calendarsDao().insert(
            Calendar(accountId = account, caldavUrl = "https://example.test/work/", displayName = "Work", color = 1),
        )
        for (date in listOf(LocalDate.of(2026, 3, 2), LocalDate.of(2026, 9, 14))) {
            val start = date.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
            val id = database.eventsDao().insert(
                Event(uid = "u$date@example.test", calendarId = calendar, title = "Standup",
                    startTs = start, endTs = start + 3_600_000, dtstamp = 0),
            )
            val code = date.year * 10000 + date.monthValue * 100 + date.dayOfMonth
            database.occurrencesDao().insert(
                Occurrence(eventId = id, calendarId = calendar, startTs = start, endTs = start + 3_600_000,
                    startDay = code, endDay = code),
            )
        }
    }

    @After
    fun teardown() {
        database.close()
    }

    @Test
    fun `outside the window there is no recap`() = runTest(dispatcher) {
        assertNull(reader.load(LocalDate.of(2026, 11, 30), zone))
    }

    @Test
    fun `in December the recap covers this year`() = runTest(dispatcher) {
        val recap = reader.load(LocalDate.of(2026, 12, 1), zone)
        assertNotNull(recap)
        assertEquals(2026, recap!!.year)
        assertEquals(2, recap.eventCount)
        assertNull(recap.sinceDate)
    }

    @Test
    fun `in January the recap covers last year`() = runTest(dispatcher) {
        assertEquals(2026, reader.load(LocalDate.of(2027, 1, 31), zone)?.year)
    }

    @Test
    fun `a short lookback starts the range later and sets the since date`() = runTest(dispatcher) {
        dataStore.setSyncPastDays(180)
        val recap = reader.load(LocalDate.of(2026, 12, 1), zone)!!
        assertEquals(LocalDate.of(2026, 6, 4), recap.sinceDate)
        // The March event is before the range; the September one is counted.
        assertEquals(1, recap.eventCount)
    }

    @Test
    fun `since date follows the lookback rule`() {
        val dec1 = LocalDate.of(2026, 12, 1)
        val jan31 = LocalDate.of(2027, 1, 31)
        assertEquals(LocalDate.of(2026, 9, 2), YearRecapReader.sinceDateFor(2026, dec1, 90))
        assertEquals(LocalDate.of(2026, 6, 4), YearRecapReader.sinceDateFor(2026, dec1, 180))
        assertEquals(LocalDate.of(2026, 11, 2), YearRecapReader.sinceDateFor(2026, jan31, 90))
        assertEquals(LocalDate.of(2026, 8, 4), YearRecapReader.sinceDateFor(2026, jan31, 180))
        assertNull(YearRecapReader.sinceDateFor(2026, jan31, 365))
        assertNull(YearRecapReader.sinceDateFor(2026, dec1, 365))
        assertNull(YearRecapReader.sinceDateFor(2026, jan31, Int.MAX_VALUE))
    }

    @Test
    fun `a failure while loading is thrown`() = runTest(dispatcher) {
        database.close()
        val thrown = runCatching { reader.load(LocalDate.of(2026, 12, 1), zone) }
        assertTrue(thrown.exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun `the shown year is stored and read back`() = runTest(dispatcher) {
        reader.markShown(2026)
        assertEquals(2026, reader.lastShownYear())
    }
}
