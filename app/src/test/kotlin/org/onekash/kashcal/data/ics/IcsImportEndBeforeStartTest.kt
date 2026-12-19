package org.onekash.kashcal.data.ics

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.db.KashCalDatabase
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.data.preferences.KashCalDataStore
import org.onekash.kashcal.data.repository.AccountRepositoryImpl
import org.onekash.kashcal.domain.coordinator.EventCoordinator
import org.onekash.kashcal.domain.generator.OccurrenceGenerator
import org.onekash.kashcal.domain.initializer.LocalCalendarInitializer
import org.onekash.kashcal.domain.reader.EventReader
import org.onekash.kashcal.domain.writer.EventWriter
import org.onekash.kashcal.testutil.TestDataStoreFactory
import org.onekash.kashcal.testutil.TestDatabases
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Imports a phone calendar export (#468) whose weekly series carry `DTEND:19691231T190000`
 * (epoch 0 written as New York local time) before a DTSTART years later. The import must keep
 * each series where its DTSTART puts it; reading the DTEND as the start made every weekly
 * occurrence decades long, thousands of them covered each day, and the Month view froze drawing
 * them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class IcsImportEndBeforeStartTest {

    private lateinit var db: KashCalDatabase
    private lateinit var coordinator: EventCoordinator
    private lateinit var localCalendars: LocalCalendarInitializer

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = TestDatabases.inMemory(context).allowMainThreadQueries().build()
        val generator = OccurrenceGenerator(db, db.occurrencesDao(), db.eventsDao(), TestDataStoreFactory.createDefault())
        val accounts = AccountRepositoryImpl(
            accountsDao = db.accountsDao(),
            addressBookDao = db.addressBookDao(),
            calendarsDao = db.calendarsDao(),
            eventsDao = db.eventsDao(),
            pendingOperationsDao = db.pendingOperationsDao(),
            credentialManager = org.onekash.kashcal.data.credential.FakeCredentialManager(),
            reminderScheduler = mockk(relaxed = true),
            workManager = mockk(relaxed = true),
            contactSystemAccountRegistrar = mockk(relaxed = true),
            contactsProviderRepository = org.onekash.kashcal.sync.contacts.FakeContactsProviderRepository(),
        )
        val dataStore = mockk<KashCalDataStore> {
            every { defaultReminderMinutes } returns flowOf(15)
            every { defaultAllDayReminder } returns flowOf(1440)
        }
        localCalendars = LocalCalendarInitializer(db)
        coordinator = EventCoordinator(
            eventWriter = EventWriter(db, generator),
            eventReader = EventReader(db),
            occurrenceGenerator = generator,
            localCalendarInitializer = localCalendars,
            icsSubscriptionRepository = mockk(),
            contactBirthdayRepository = mockk(),
            contactAnniversaryRepository = mockk(),
            accountRepository = accounts,
            syncScheduler = mockk(relaxed = true),
            reminderScheduler = mockk(relaxed = true),
            widgetUpdateManager = mockk(relaxed = true),
            inviteNotifier = mockk(relaxed = true),
            icsRefreshScheduleReconciler = mockk(relaxed = true),
            dataStore = dataStore,
        )
    }

    @After
    fun tearDown() = db.close()

    private suspend fun importReporterFile(): Pair<Long, List<Event>> {
        val text = requireNotNull(javaClass.classLoader!!.getResource("ics/issue_468_dtend_before_dtstart.ics")).readText()
        val calendarId = localCalendars.ensureLocalCalendarExists()
        val result = coordinator.importIcsFile(requireNotNull(IcsParserService.parseForImport(text)), calendarId)
        assertEquals("the file's confirmed events are created", 80, result.created)
        assertEquals("its cancelled events are skipped", 44, result.ignored.size)
        return calendarId to db.eventsDao().getAllMasterEventsForCalendar(calendarId)
    }

    @Test
    fun `each weekly series starts on its own DTSTART`() = runBlocking {
        val (_, events) = importReporterFile()
        val series = events.filter { it.rrule?.startsWith("FREQ=WEEKLY") == true }

        val firsts = series.map { db.occurrencesDao().getForEvent(it.id).minOf { o -> o.startDay } }.sorted()
        assertEquals(listOf(20211220, 20260305), firsts)
        series.forEach { assertEquals("no DTEND means it ends at its start", it.startTs, it.endTs) }
    }

    @Test
    fun `no occurrence outlasts the file's longest event`() = runBlocking {
        importReporterFile()
        val occurrences = db.occurrencesDao().getInRangeOnce(Long.MIN_VALUE / 4, Long.MAX_VALUE / 4)

        // The file's longest events are all-day, three days each.
        val longest = occurrences.maxOf { it.endTs - it.startTs }
        assertTrue("longest occurrence lasts $longest ms", longest < 3 * 86_400_000L)
        val busiest = occurrences.map { it.startDay }.distinct()
            .maxOf { day -> occurrences.count { it.startDay <= day && it.endDay >= day } }
        assertTrue("busiest day holds $busiest occurrences", busiest <= 3)
    }
}
