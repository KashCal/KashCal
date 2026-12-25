package org.onekash.kashcal.data.ics

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.db.KashCalDatabase
import org.onekash.kashcal.data.db.entity.Account
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.data.db.entity.IcsSubscription
import org.onekash.kashcal.data.repository.AccountRepository
import org.onekash.kashcal.domain.generator.OccurrenceGenerator
import org.onekash.kashcal.domain.model.AccountProvider
import org.onekash.kashcal.reminder.ReminderAlarmFixture
import org.onekash.kashcal.testutil.TestDataStoreFactory
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * A feed can cancel one day of a series with a component that has a RECURRENCE-ID and
 * STATUS:CANCELLED and no EXDATE on the series. These tests subscribe to such feeds over HTTP,
 * with the real parser, database and occurrence generator, and read which days are left.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class IcsCancelledOccurrenceFeedTest {

    private lateinit var fixture: ReminderAlarmFixture
    private lateinit var db: KashCalDatabase
    private lateinit var server: MockWebServer
    private lateinit var repository: IcsSubscriptionRepository

    private val newYork = ZoneId.of("America/New_York")
    private val local = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val date = DateTimeFormatter.ofPattern("yyyyMMdd")

    private val seriesStart: ZonedDateTime =
        LocalDate.now(newYork).plusDays(2).atTime(LocalTime.of(10, 0)).atZone(newYork)
    private val changed: ZonedDateTime = seriesStart.plusDays(2)

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        fixture = ReminderAlarmFixture(context, withProductionCallback = true)
        db = fixture.database
        val icsAccountId = runBlocking {
            db.accountsDao().insert(
                Account(provider = AccountProvider.ICS, email = IcsSubscription.ACCOUNT_EMAIL)
            )
        }
        val accountRepository = mockk<AccountRepository>()
        coEvery {
            accountRepository.getAccountByProviderAndEmail(AccountProvider.ICS, IcsSubscription.ACCOUNT_EMAIL)
        } coAnswers { db.accountsDao().getById(icsAccountId) }
        repository = IcsSubscriptionRepository(
            database = db,
            icsSubscriptionsDao = db.icsSubscriptionsDao(),
            accountRepository = accountRepository,
            calendarsDao = db.calendarsDao(),
            eventsDao = db.eventsDao(),
            occurrenceGenerator = OccurrenceGenerator(
                db, db.occurrencesDao(), db.eventsDao(), TestDataStoreFactory.createDefault()
            ),
            icsFetcher = OkHttpIcsFetcher(),
            reminderScheduler = fixture.scheduler,
            eventReader = fixture.eventReader,
            context = context,
        )
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
        fixture.close()
    }

    private fun feed(vararg vevents: List<String>) =
        (listOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Test//Feed//EN") +
            vevents.flatMap { listOf("BEGIN:VEVENT") + it + "END:VEVENT" } +
            listOf("END:VCALENDAR", "")).joinToString("\r\n")

    /** Five daily occurrences from [seriesStart]; [changed] is the third. */
    private fun series(vararg extra: String) = listOf(
        "UID:series@example.test",
        "DTSTAMP:20261201T000000Z",
        "SUMMARY:Standup",
        "DTSTART;TZID=America/New_York:${local.format(seriesStart)}",
        "DTEND;TZID=America/New_York:${local.format(seriesStart.plusHours(1))}",
        "RRULE:FREQ=DAILY;COUNT=5",
    ) + extra

    private fun changedDay(
        start: ZonedDateTime = changed,
        cancelled: Boolean = false,
        sequence: Int = 0,
        dtstamp: String = "20261201T000000Z",
        recurrenceId: String = "RECURRENCE-ID;TZID=America/New_York:${local.format(changed)}",
    ) = listOfNotNull(
        "UID:series@example.test",
        "DTSTAMP:$dtstamp",
        "SEQUENCE:$sequence",
        recurrenceId,
        "SUMMARY:Standup",
        "DTSTART;TZID=America/New_York:${local.format(start)}",
        "DTEND;TZID=America/New_York:${local.format(start.plusHours(1))}",
        "STATUS:CANCELLED".takeIf { cancelled },
    )

    private fun subscribe(body: String): IcsSubscription = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))
        val added = repository.addSubscription(server.url("/feed.ics").toString(), "Feed", 0xFF3366CC.toInt())
        assertTrue("subscribing failed: $added", added is IcsSubscriptionRepository.SubscriptionResult.Success)
        (added as IcsSubscriptionRepository.SubscriptionResult.Success).subscription
    }

    private fun refresh(sub: IcsSubscription, body: String) = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))
        val result = repository.refreshSubscription(sub.id)
        assertTrue("refresh failed: $result", result is IcsSubscriptionRepository.SyncResult.Success)
    }

    private fun storedEvents(sub: IcsSubscription): List<Event> = runBlocking {
        db.eventsDao().getByCalendarIdAndCaldavUrlPrefix(sub.calendarId, IcsSubscription.eventSourcePrefix(sub.id))
    }

    /** The start times the feed's series shows, in order. */
    private fun shownStarts(sub: IcsSubscription): List<Instant> = runBlocking {
        val master = storedEvents(sub).single { it.rrule != null }
        db.occurrencesDao().getForEvent(master.id)
            .filter { !it.isCancelled }
            .map { Instant.ofEpochMilli(it.startTs) }
            .sorted()
    }

    private val allDays: List<Instant> = (0L..4L).map { seriesStart.plusDays(it).toInstant() }
    private val withoutChanged: List<Instant> = allDays - changed.toInstant()

    @Test
    fun `an Outlook feed's cancelled day is not shown and the days around it are`() {
        val body = checkNotNull(javaClass.classLoader)
            .getResource("ics/outlook_recurring_with_exceptions.ics").readText()

        val shown = shownStarts(subscribe(body))

        // 10:10 in India.
        assertTrue("the changed Friday", Instant.parse("2025-04-04T04:40:00Z") in shown)
        assertTrue("the Monday before", Instant.parse("2025-04-07T04:40:00Z") in shown)
        assertFalse("the cancelled Tuesday", Instant.parse("2025-04-08T04:40:00Z") in shown)
        assertTrue("the Wednesday after", Instant.parse("2025-04-09T04:40:00Z") in shown)
    }

    @Test
    fun `cancelling a day that was moved removes the moved day and does not bring the original back`() {
        val moved = changed.plusHours(5)
        val sub = subscribe(feed(series(), changedDay(start = moved)))
        assertEquals((withoutChanged + moved.toInstant()).sorted(), shownStarts(sub))

        refresh(sub, feed(series(), changedDay(start = moved, cancelled = true, sequence = 1)))

        assertEquals(withoutChanged, shownStarts(sub))
    }

    @Test
    fun `a cancelled day comes back when the feed no longer cancels it`() {
        val sub = subscribe(feed(series(), changedDay(cancelled = true)))
        assertEquals(withoutChanged, shownStarts(sub))

        refresh(sub, feed(series()))

        assertEquals(allDays, shownStarts(sub))
    }

    @Test
    fun `a day cancelled by a refresh loses its reminder and the other days keep theirs`() = runBlocking {
        val alarm = arrayOf("BEGIN:VALARM", "ACTION:DISPLAY", "DESCRIPTION:Standup", "TRIGGER:-PT10M", "END:VALARM")
        val sub = subscribe(feed(series(*alarm)))
        suspend fun remindedStarts() = db.scheduledRemindersDao()
            .getPendingForEvent(storedEvents(sub).single { it.rrule != null }.id)
            .map { Instant.ofEpochMilli(it.occurrenceTime) }
        assertTrue("precondition: the day has a reminder", changed.toInstant() in remindedStarts())

        refresh(sub, feed(series(*alarm), changedDay(cancelled = true)))

        val reminded = remindedStarts()
        assertFalse("the cancelled day", changed.toInstant() in reminded)
        assertTrue("the first day", seriesStart.toInstant() in reminded)
    }

    @Test
    fun `of a live and a cancelled copy of one day the higher SEQUENCE counts`() {
        val live = changedDay(sequence = 1)
        assertEquals(allDays, shownStarts(subscribe(feed(series(), changedDay(cancelled = true), live))))
    }

    @Test
    fun `a cancelled copy with the higher SEQUENCE removes the live copy`() {
        val cancelled = changedDay(cancelled = true, sequence = 1)
        assertEquals(withoutChanged, shownStarts(subscribe(feed(series(), changedDay(), cancelled))))
    }

    @Test
    fun `at equal SEQUENCE the copy with the later DTSTAMP counts`() {
        val cancelled = changedDay(cancelled = true, dtstamp = "20261202T000000Z")
        assertEquals(withoutChanged, shownStarts(subscribe(feed(series(), changedDay(), cancelled))))
    }

    @Test
    fun `a day cancelled by date alone is removed from a timed series`() {
        val byDate = changedDay(cancelled = true, recurrenceId = "RECURRENCE-ID;VALUE=DATE:${date.format(changed)}")
        assertEquals(withoutChanged, shownStarts(subscribe(feed(series(), byDate))))
    }

    @Test
    fun `a newer copy cancelled by date alone removes the live copy of that day`() {
        val live = changedDay(start = changed.plusHours(5))
        val byDate = changedDay(
            cancelled = true,
            sequence = 1,
            recurrenceId = "RECURRENCE-ID;VALUE=DATE:${date.format(changed)}",
        )
        assertEquals(withoutChanged, shownStarts(subscribe(feed(series(), live, byDate))))
    }

    @Test
    fun `an excluded date the series already has is kept beside the cancelled day`() {
        val first = "EXDATE;TZID=America/New_York:${local.format(seriesStart)}"
        val sub = subscribe(feed(series(first), changedDay(cancelled = true)))
        assertEquals(withoutChanged.drop(1), shownStarts(sub))
    }

    @Test
    fun `cancelled events with no live series store nothing`() {
        val oneOff = listOf(
            "UID:one@example.test",
            "DTSTAMP:20261201T000000Z",
            "SUMMARY:Review",
            "DTSTART;TZID=America/New_York:${local.format(seriesStart)}",
            "STATUS:CANCELLED",
        )
        val sub = subscribe(feed(series("STATUS:CANCELLED"), changedDay(cancelled = true), oneOff))
        assertEquals(emptyList<Event>(), storedEvents(sub))
    }
}
