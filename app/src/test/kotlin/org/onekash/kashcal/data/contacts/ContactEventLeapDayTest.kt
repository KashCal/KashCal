package org.onekash.kashcal.data.contacts

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.contacts.ContactEventSyncFixture.Row
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.domain.model.toEventForDuplicate
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.Year
import java.time.ZoneOffset

/**
 * Tests that a February 29 birthday or anniversary is shown every year, on February 28 when the
 * year has no February 29, through the real sync and occurrence generator.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class ContactEventLeapDayTest {

    private lateinit var fixture: ContactEventSyncFixture

    private fun contacts(type: ContactEventType, startDate: String) = runBlocking {
        fixture = ContactEventSyncFixture(type)
        fixture.seedCalendar()
        fixture.rows = listOf(Row("ann", "Ann", startDate))
    }

    @After
    fun tearDown() = fixture.close()

    private fun utcMidnight(date: LocalDate) = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    /** The dates of [event] from 2026 to 2029, whatever today is. */
    private suspend fun datesFrom2026To2029(event: Event): List<LocalDate> {
        fixture.generator.generateOccurrences(
            event, utcMidnight(LocalDate.of(2026, 1, 1)), utcMidnight(LocalDate.of(2029, 12, 31)),
        )
        return fixture.dates(event).filter { it.year in 2026..2029 }
    }

    private fun shownEveryYear(type: ContactEventType, startDate: String) = runBlocking {
        contacts(type, startDate)
        fixture.sync()

        assertEquals(
            listOf(
                LocalDate.of(2026, 2, 28), LocalDate.of(2027, 2, 28),
                LocalDate.of(2028, 2, 29), LocalDate.of(2029, 2, 28),
            ),
            datesFrom2026To2029(fixture.events().single()),
        )
    }

    @Test
    fun `a February 29 birthday is shown every year`() =
        shownEveryYear(ContactEventType.BIRTHDAY, "1992-02-29")

    @Test
    fun `a February 29 birthday without a year is shown every year`() =
        shownEveryYear(ContactEventType.BIRTHDAY, "--02-29")

    @Test
    fun `a February 29 anniversary is shown every year`() =
        shownEveryYear(ContactEventType.ANNIVERSARY, "1992-02-29")

    @Test
    fun `an event stored with the plain yearly rule is repaired once`() = runBlocking {
        contacts(ContactEventType.BIRTHDAY, "1992-02-29")
        fixture.sync()
        val stored = fixture.events().single().copy(rrule = ContactEventUtils.YEARLY_RRULE)
        fixture.database.eventsDao().update(stored)
        fixture.generator.regenerateOccurrences(stored)

        assertEquals(ContactEventSyncResult.Success(added = 0, updated = 1, deleted = 0), fixture.sync())

        val nextYear = LocalDate.now(ZoneOffset.UTC).year + 1
        val expected = LocalDate.of(nextYear, 2, if (Year.isLeap(nextYear.toLong())) 29 else 28)
        val dates = fixture.dates(fixture.events().single())
        assertTrue("$expected in $dates", expected in dates)
        assertEquals(ContactEventSyncResult.Success(0, 0, 0), fixture.sync())
    }

    @Test
    fun `a February 28 birthday stays on February 28 with the plain yearly rule`() = runBlocking {
        contacts(ContactEventType.BIRTHDAY, "1992-02-28")
        fixture.sync()

        val event = fixture.events().single()
        assertEquals(ContactEventUtils.YEARLY_RRULE, event.rrule)
        assertTrue(datesFrom2026To2029(event).all { it.monthValue == 2 && it.dayOfMonth == 28 })
    }

    @Test
    fun `a duplicated February 29 birthday moved to June 1 is on June 1 every year`() = runBlocking {
        contacts(ContactEventType.BIRTHDAY, "1992-02-29")
        fixture.sync()
        val copy = fixture.events().single().toEventForDuplicate(utcMidnight(LocalDate.of(2027, 2, 28)))
        val start = utcMidnight(LocalDate.of(2027, 6, 1))
        val moved = copy.copy(id = 0, uid = "copy@test", caldavUrl = null, startTs = start, endTs = start + 86_399_999)
        val saved = moved.copy(id = fixture.database.eventsDao().insert(moved))

        assertEquals(
            listOf(LocalDate.of(2027, 6, 1), LocalDate.of(2028, 6, 1), LocalDate.of(2029, 6, 1)),
            datesFrom2026To2029(saved),
        )
    }
}
