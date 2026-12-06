package org.onekash.kashcal.data.calendar_provider

import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.calendar_provider.DeviceRoundTripFixture.Companion.DAY
import org.onekash.kashcal.data.calendar_provider.DeviceRoundTripFixture.Companion.DAY0
import org.onekash.kashcal.data.calendar_provider.DeviceRoundTripFixture.Companion.DAY_CODE
import org.onekash.kashcal.data.calendar_provider.DeviceRoundTripFixture.Companion.EVENT_COLOR
import org.onekash.kashcal.data.calendar_provider.DeviceRoundTripFixture.Companion.EVENT_ZONE
import org.onekash.kashcal.data.calendar_provider.DeviceRoundTripFixture.Companion.HOUR
import org.onekash.kashcal.data.calendar_provider.DeviceRoundTripFixture.Companion.LOCAL_CAL
import org.onekash.kashcal.data.calendar_provider.DeviceRoundTripFixture.Companion.MINUTE
import org.onekash.kashcal.data.calendar_provider.DeviceRoundTripFixture.Companion.SYNCED_CAL
import org.onekash.kashcal.data.calendar_provider.DeviceRoundTripFixture.Companion.T0
import org.onekash.kashcal.data.calendar_provider.DeviceRoundTripFixture.Companion.occ
import org.onekash.kashcal.data.calendar_provider.DeviceRoundTripFixture.Companion.WEEK
import org.onekash.kashcal.domain.mapper.toFormState
import org.onekash.kashcal.domain.writer.DeviceEventDraft
import org.onekash.kashcal.error.CalendarError
import org.onekash.kashcal.error.CalendarErrorException
import org.onekash.kashcal.testutil.phoneLocalDate
import org.onekash.kashcal.testutil.phoneMidnight
import org.onekash.kashcal.ui.components.EventFormState
import org.onekash.kashcal.ui.components.toStartEndTs
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * Recurring device events written through the app's device writer and read
 * back through the occurrences the grid, reminders and quick view use: series
 * create and edit, one occurrence, this and future, and the deletes per scope.
 *
 * The series is weekly on Tuesdays at 10:00 New York from 2024-03-05. New York
 * moves its clocks forward on 2024-03-10, so from the second occurrence on the
 * same local time is an hour earlier in UTC; [occ] accounts for that.
 *
 * A series only has a sync id once its sync adapter has uploaded it. Tests
 * about exception rows mark the series synced first; the tests of a series
 * without a sync id (a local calendar's, or one not uploaded yet) pin the
 * EXDATE and standalone-event writes the app makes for it instead.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class DeviceRecurringRoundTripTest {

    private val f = DeviceRoundTripFixture()

    @Before
    fun setUp() = f.setUp()

    @After
    fun tearDown() = f.tearDown()


    private val weekly = "FREQ=WEEKLY;BYDAY=TU;COUNT=4"

    private fun seriesDraft(rrule: String? = weekly, calendarId: Long = SYNCED_CAL, title: String = "Standup"): DeviceEventDraft =
        f.draft(calendarId = calendarId, title = title, rrule = rrule, startTs = T0, endTs = T0 + HOUR, reminders = listOf(10))

    private suspend fun createSeries(draft: DeviceEventDraft = seriesDraft(), synced: Boolean = true): Long {
        val id = f.writer.createEvent(draft).getOrThrow().eventId
        if (synced) f.markSynced(id, "series-$id")
        return id
    }

    private suspend fun march() = f.inMarch()

    private fun exceptionRows(masterId: Long) =
        f.provider.rows(SqliteCalendarProvider.EVENTS, "${Events.ORIGINAL_ID} = ?", masterId.toString())

    // ---- create ----

    @Test
    fun `a weekly series is stored with a rule and a duration and no end`() = runTest {
        val id = createSeries()

        val row = f.eventRow(id)!!
        assertEquals(weekly, row[Events.RRULE])
        assertNull(row[Events.DTEND])
        assertEquals(HOUR, SqliteCalendarProvider.parsePlatformDuration(row[Events.DURATION]!!))
    }

    @Test
    fun `a weekly series shows each occurrence at the same local time with the series fields`() = runTest {
        val id = createSeries()

        val occurrences = march()
        assertEquals((0..3).map(::occ), occurrences.map { it.startTs })
        assertTrue(occurrences.all { it.eventId == id && it.endTs - it.startTs == HOUR })
        assertTrue(occurrences.all { it.title == "Standup" && it.eventColor == EVENT_COLOR && it.hasRrule })
        assertEquals((0..3).map { 20240305 + 7 * it }, occurrences.map { it.startDay })
    }

    @Test
    fun `a daily series with an end date stops on that date`() = runTest {
        createSeries(seriesDraft(rrule = "FREQ=DAILY;UNTIL=20240307T235959Z"))

        assertEquals(listOf(T0, T0 + DAY, T0 + 2 * DAY), march().map { it.startTs })
    }

    @Test
    fun `a yearly all-day series shows a day-long occurrence each year`() = runTest {
        createSeries(f.draft(title = "Birthday", isAllDay = true, startTs = DAY0, endTs = DAY0 + DAY - 1, rrule = "FREQ=YEARLY;COUNT=2", reminders = emptyList()))

        val both = f.repository.getInstancesForDayRange(20240301, 20250331, setOf(SYNCED_CAL))
        assertEquals(listOf(20240305, 20250305), both.map { it.startDay })
        assertTrue(both.all { it.isAllDay && it.endDay == it.startDay })
    }

    // ---- all events ----

    @Test
    fun `editing the whole series changes every occurrence`() = runTest {
        val id = createSeries()

        f.writer.updateEvent(id, seriesDraft(title = "Standup (new room)"))

        assertTrue(march().all { it.title == "Standup (new room)" })
        assertEquals(4, march().size)
    }

    @Test
    fun `changing the series rule changes which occurrences exist`() = runTest {
        val id = createSeries()

        f.writer.updateEvent(id, seriesDraft(rrule = "FREQ=WEEKLY;BYDAY=TU;COUNT=2"))

        assertEquals(listOf(occ(0), occ(1)), march().map { it.startTs })
    }

    @Test
    fun `turning a series into a one-off leaves one occurrence with an end time`() = runTest {
        val id = createSeries()

        f.writer.updateEvent(id, seriesDraft(rrule = null))

        assertEquals(listOf(T0), march().map { it.startTs })
        val row = f.eventRow(id)!!
        assertNull(row[Events.RRULE])
        assertEquals((T0 + HOUR).toString(), row[Events.DTEND])
        assertNull(row[Events.DURATION])
    }

    // ---- one occurrence ----

    private fun movedDraft(i: Int, title: String = "Standup (moved)") =
        seriesDraft(title = title).copy(rrule = null, startTs = occ(i) + 2 * HOUR, endTs = occ(i) + 3 * HOUR)

    @Test
    fun `editing one occurrence of a synced series replaces just that occurrence`() = runTest {
        val id = createSeries()

        f.writer.editSingleOccurrence(id, occ(1), movedDraft(1))

        val occurrences = march()
        assertEquals(listOf(occ(0), occ(1) + 2 * HOUR, occ(2), occ(3)), occurrences.map { it.startTs })
        assertEquals("Standup (moved)", occurrences[1].title)
        assertEquals(id, occurrences[1].originalId)
        assertTrue(listOf(0, 2, 3).all { occurrences[it].title == "Standup" })
    }

    @Test
    fun `editing the same occurrence again updates its exception instead of adding one`() = runTest {
        val id = createSeries()
        f.writer.editSingleOccurrence(id, occ(1), movedDraft(1))

        f.writer.editSingleOccurrence(id, occ(1), movedDraft(1, title = "Standup (moved again)"))

        assertEquals(1, exceptionRows(id).size)
        assertEquals("Standup (moved again)", march()[1].title)
        assertEquals(4, march().size)
    }

    @Test
    fun `a new occurrence exception carries the series guests, tags and reminder types`() = runTest {
        val guest = f.guest("ana@example.test", "Ana")
        val id = createSeries(seriesDraft().copy(attendees = listOf(guest), categories = listOf("Team")))
        f.provider.insertRow(SqliteCalendarProvider.REMINDERS, Reminders.EVENT_ID to id, Reminders.MINUTES to 30, Reminders.METHOD to Reminders.METHOD_EMAIL)

        // A drag builds its draft without reminders, guests or tags.
        f.writer.editSingleOccurrence(id, occ(1), movedDraft(1).copy(reminders = null))

        val moved = march()[1]
        assertEquals(listOf("Team"), moved.categories)
        assertEquals(listOf(10, 30), moved.reminders)
        assertEquals(listOf(10 to Reminders.METHOD_ALERT, 30 to Reminders.METHOD_EMAIL), f.provider.reminderRows(moved.eventId))
        assertTrue("ana@example.test" in f.reader.getAttendeesWithOwner(moved.eventId, SYNCED_CAL).attendees.map { it.email })
        assertEquals(EVENT_COLOR, moved.eventColor)
    }

    @Test
    fun `editing one occurrence of a series that was never synced replaces just that occurrence`() = runTest {
        val id = createSeries(seriesDraft(calendarId = LOCAL_CAL), synced = false)

        val copyId = f.writer.editSingleOccurrence(
            id, occ(1), movedDraft(1).copy(calendarId = LOCAL_CAL, reminders = listOf(5)),
        ).getOrThrow().eventId

        val occurrences = march()
        assertEquals(listOf(occ(0), occ(1) + 2 * HOUR, occ(2), occ(3)), occurrences.map { it.startTs })
        assertEquals("Standup (moved)", occurrences[1].title)
        assertTrue(listOf(0, 2, 3).all { occurrences[it].title == "Standup" })
        assertTrue(exceptionRows(id).isEmpty())
        // The draft's reminder minutes, not the series' 10, become alerts on the copy.
        assertEquals(listOf(5 to Reminders.METHOD_ALERT), f.provider.reminderRows(copyId))
    }

    @Test
    fun `an occurrence edited before the series first syncs stays replaced after it syncs`() = runTest {
        val id = createSeries(synced = false)
        f.writer.editSingleOccurrence(id, occ(1), movedDraft(1)).getOrThrow()
        val replaced = listOf(occ(0), occ(1) + 2 * HOUR, occ(2), occ(3))
        assertEquals(replaced, march().map { it.startTs })

        f.markSynced(id, "series-$id")

        assertEquals(replaced, march().map { it.startTs })
    }

    // ---- one occurrence switched between timed and all-day ----

    /** Occurrence 1 (Tue 12 Mar) of the timed series, saved as an all-day event on that day. */
    private fun allDayOnOccurrence1(title: String = "Offsite") =
        f.draft(title = title, isAllDay = true, startTs = DAY0 + WEEK, endTs = DAY0 + WEEK + DAY - 1, reminders = null)

    @Test
    fun `saving one occurrence of a timed series as all-day replaces that occurrence`() = runTest {
        val id = createSeries()

        val exception = f.writer.editSingleOccurrence(id, occ(1), allDayOnOccurrence1()).getOrThrow().eventId

        val occurrences = march()
        assertEquals(4, occurrences.size)
        val onTheDay = occurrences.filter { it.startDay == DAY_CODE + 7 }
        assertEquals(listOf("Offsite"), onTheDay.map { it.title })
        assertTrue(onTheDay.single().isAllDay)
        assertEquals(listOf(occ(0), occ(2), occ(3)), occurrences.filter { !it.isAllDay }.map { it.startTs })
        val row = f.eventRow(exception)!!
        assertEquals(occ(1).toString(), row[Events.ORIGINAL_INSTANCE_TIME])
        assertEquals("0", row[Events.ORIGINAL_ALL_DAY])
    }

    @Test
    fun `saving one occurrence of an all-day series as timed replaces that day`() = runTest {
        val id = createSeries(f.draft(title = "Gym", isAllDay = true, startTs = DAY0, endTs = DAY0 + DAY - 1, rrule = "FREQ=DAILY;COUNT=3", reminders = emptyList()))
        val nineAm = occ(0) - HOUR + DAY // Wed 6 Mar 09:00 New York

        val exception = f.writer.editSingleOccurrence(
            id, DAY0 + DAY, f.draft(title = "Gym (morning)", startTs = nineAm, endTs = nineAm + HOUR, reminders = null),
        ).getOrThrow().eventId

        val occurrences = march()
        assertEquals(listOf("Gym", "Gym (morning)", "Gym"), occurrences.map { it.title })
        val row = f.eventRow(exception)!!
        assertEquals((DAY0 + DAY).toString(), row[Events.ORIGINAL_INSTANCE_TIME])
        assertEquals("1", row[Events.ORIGINAL_ALL_DAY])
    }

    @Test
    fun `editing an occurrence saved all-day again updates the same exception`() = runTest {
        val id = createSeries()
        f.writer.editSingleOccurrence(id, occ(1), allDayOnOccurrence1()).getOrThrow()

        f.writer.editSingleOccurrence(id, occ(1), allDayOnOccurrence1(title = "Offsite (room 2)")).getOrThrow()
        assertEquals(1, exceptionRows(id).size)
        f.writer.editSingleOccurrence(id, occ(1), seriesDraft(title = "Standup (back)").copy(startTs = occ(1), endTs = occ(1) + HOUR, rrule = null)).getOrThrow()

        assertEquals(1, exceptionRows(id).size)
        val occurrences = march()
        assertEquals((0..3).map(::occ), occurrences.map { it.startTs })
        assertEquals("Standup (back)", occurrences[1].title)
    }

    @Test
    fun `an occurrence saved all-day reopens as itself and can be deleted`() = runTest {
        val id = createSeries()
        f.writer.editSingleOccurrence(id, occ(1), allDayOnOccurrence1()).getOrThrow()
        val shown = march().single { it.title == "Offsite" }

        // Opened and deleted the way the app does: the series id with the
        // exception's original time and the exception's own all-day flag.
        val opened = f.reader.getEventForEdit(id, shown.originalInstanceTime, isAllDay = shown.isAllDay)!!
        assertEquals("Offsite", opened.event.title)
        assertTrue(opened.event.isAllDay)

        f.writer.deleteSingleOccurrence(id, shown.originalInstanceTime!!, isAllDay = shown.isAllDay).getOrThrow()

        assertEquals(listOf(occ(0), occ(2), occ(3)), march().map { it.startTs })
        assertEquals(1, exceptionRows(id).size)
        assertEquals(Events.STATUS_CANCELED.toString(), exceptionRows(id).single()[Events.STATUS])
    }

    // ---- this and future ----

    @Test
    fun `this and future on an open-ended series ends the old series before the split and starts a new one`() = runTest {
        val id = createSeries(seriesDraft(rrule = "FREQ=WEEKLY;BYDAY=TU"))

        val newId = f.writer.editThisAndFuture(id, occ(2), seriesDraft(rrule = "FREQ=WEEKLY;BYDAY=TU", title = "Standup v2").copy(startTs = occ(2), endTs = occ(2) + HOUR))
            .getOrThrow().eventId

        assertNotEquals(id, newId)
        val occurrences = march()
        assertEquals((0..3).map(::occ), occurrences.map { it.startTs })
        assertEquals(listOf("Standup", "Standup", "Standup v2", "Standup v2"), occurrences.map { it.title })
        assertEquals(listOf(id, id, newId, newId), occurrences.map { it.eventId })
        assertTrue("the old series gains an end", f.eventRow(id)!![Events.RRULE]!!.contains("UNTIL="))
    }

    @Test
    fun `this and future on a counted series keeps the total number of occurrences`() = runTest {
        val id = createSeries()

        f.writer.editThisAndFuture(id, occ(2), seriesDraft(title = "Standup v2").copy(startTs = occ(2), endTs = occ(2) + HOUR))

        val occurrences = march()
        assertEquals((0..3).map(::occ), occurrences.map { it.startTs })
        assertEquals(listOf("Standup", "Standup", "Standup v2", "Standup v2"), occurrences.map { it.title })
    }

    @Test
    fun `this and future on a counted all-day series keeps the total number of occurrences`() = runTest {
        val id = createSeries(f.draft(title = "Gym", isAllDay = true, startTs = DAY0, endTs = DAY0 + DAY - 1, rrule = "FREQ=DAILY;COUNT=5", reminders = emptyList()))

        f.writer.editThisAndFuture(
            id, DAY0 + 2 * DAY,
            f.draft(title = "Gym v2", isAllDay = true, startTs = DAY0 + 2 * DAY, endTs = DAY0 + 3 * DAY - 1, rrule = "FREQ=DAILY;COUNT=5", reminders = emptyList()),
        ).getOrThrow()

        val occurrences = march()
        assertEquals((0..4).map { DAY_CODE + it }, occurrences.map { it.startDay })
        assertEquals(listOf("Gym", "Gym", "Gym v2", "Gym v2", "Gym v2"), occurrences.map { it.title })
    }

    @Test
    fun `this and future from the last occurrence of a counted series changes just that one`() = runTest {
        val id = createSeries()

        val newId = f.writer.editThisAndFuture(id, occ(3), seriesDraft(title = "Standup v2").copy(startTs = occ(3), endTs = occ(3) + HOUR))
            .getOrThrow().eventId

        val occurrences = march()
        assertEquals((0..3).map(::occ), occurrences.map { it.startTs })
        assertEquals(listOf("Standup", "Standup", "Standup", "Standup v2"), occurrences.map { it.title })
        assertTrue(f.eventRow(id)!![Events.RRULE]!!.contains("COUNT=3"))
        assertTrue(f.eventRow(newId)!![Events.RRULE]!!.contains("COUNT=1"))
    }

    @Test
    fun `this and future on a counted series writes nothing when its past occurrences can't be counted`() = runTest {
        val id = createSeries()
        val rowsBefore = f.provider.rows(SqliteCalendarProvider.EVENTS)
        for (failure in SqliteCalendarProvider.QueryFailure.entries) {
            f.provider.queryFailures[SqliteCalendarProvider.INSTANCES] = failure

            val result = f.writer.editThisAndFuture(id, occ(2), seriesDraft(title = "Standup v2").copy(startTs = occ(2), endTs = occ(2) + HOUR))

            f.provider.queryFailures.clear()
            assertTrue("$failure must fail the split", result.isFailure)
            val error = (result.exceptionOrNull() as CalendarErrorException).error
            assertTrue("$failure must be a write failure, was $error", error is CalendarError.DeviceCalendar.WriteFailed)
            assertEquals("$failure must write nothing", rowsBefore, f.provider.rows(SqliteCalendarProvider.EVENTS))
        }
    }

    @Test
    fun `this and future on a dated or endless series doesn't need to count its past occurrences`() = runTest {
        for (rule in listOf("FREQ=WEEKLY;BYDAY=TU", "FREQ=WEEKLY;BYDAY=TU;UNTIL=20240331T000000Z")) {
            for (failure in SqliteCalendarProvider.QueryFailure.entries) {
                val id = createSeries(seriesDraft(rrule = rule))
                f.provider.queryFailures[SqliteCalendarProvider.INSTANCES] = failure

                val result = f.writer.editThisAndFuture(id, occ(2), seriesDraft(rrule = rule, title = "Standup v2").copy(startTs = occ(2), endTs = occ(2) + HOUR))

                f.provider.queryFailures.clear()
                val label = "$rule with $failure"
                val newId = result.getOrThrow().eventId
                val occurrences = march()
                assertEquals(label, (0..3).map(::occ), occurrences.map { it.startTs })
                assertEquals(label, listOf(id, id, newId, newId), occurrences.map { it.eventId })
                f.writer.deleteEvent(newId).getOrThrow()
                f.writer.deleteEvent(id).getOrThrow()
            }
        }
    }

    @Ignore("The split counts the occurrences the phone shows before it, so a deleted earlier occurrence isn't counted and the new series gets one occurrence too many")
    @Test
    fun `this and future on a counted series with an earlier deleted occurrence keeps the total`() = runTest {
        val id = createSeries()
        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        f.writer.editThisAndFuture(id, occ(2), seriesDraft(title = "Standup v2").copy(startTs = occ(2), endTs = occ(2) + HOUR)).getOrThrow()

        val occurrences = f.inMarchAndApril()
        assertEquals(listOf(occ(0), occ(2), occ(3)), occurrences.map { it.startTs })
    }

    @Test
    fun `this and future removes the old series' exceptions from the split on`() = runTest {
        val id = createSeries(seriesDraft(rrule = "FREQ=WEEKLY;BYDAY=TU"))
        f.writer.editSingleOccurrence(id, occ(3), movedDraft(3))

        f.writer.editThisAndFuture(id, occ(2), seriesDraft(rrule = "FREQ=WEEKLY;BYDAY=TU").copy(startTs = occ(2), endTs = occ(2) + HOUR))

        assertTrue(exceptionRows(id).isEmpty())
        assertEquals((0..3).map(::occ), march().map { it.startTs })
    }

    @Ignore("The split deletes the old series' exceptions from the split on, cancelled ones included, and gives the new series no replacement, so a deleted future occurrence shows again")
    @Test
    fun `this and future keeps an occurrence deleted after the split deleted`() = runTest {
        val id = createSeries(seriesDraft(rrule = "FREQ=WEEKLY;BYDAY=TU"))
        f.writer.deleteSingleOccurrence(id, occ(3), isAllDay = false)

        val newId = f.writer.editThisAndFuture(id, occ(2), seriesDraft(rrule = "FREQ=WEEKLY;BYDAY=TU", title = "Standup v2").copy(startTs = occ(2), endTs = occ(2) + HOUR))
            .getOrThrow().eventId
        // Once its sync adapter uploads it, like the series before it.
        f.markSynced(newId, "series-$newId")

        assertEquals(listOf(occ(0), occ(1), occ(2)), march().map { it.startTs })
    }

    @Test
    fun `this and future from the first occurrence edits the whole series`() = runTest {
        val id = createSeries()

        val result = f.writer.editThisAndFuture(id, occ(0), seriesDraft(title = "Standup v2")).getOrThrow()

        assertEquals(id, result.eventId)
        assertTrue(march().all { it.title == "Standup v2" && it.eventId == id })
    }

    @Test
    fun `the new series of a this and future edit keeps the series guests and tags`() = runTest {
        val guest = f.guest("ana@example.test", "Ana")
        val id = createSeries(seriesDraft(rrule = "FREQ=WEEKLY;BYDAY=TU").copy(attendees = listOf(guest), categories = listOf("Team")))

        val newId = f.writer.editThisAndFuture(id, occ(2), seriesDraft(rrule = "FREQ=WEEKLY;BYDAY=TU").copy(startTs = occ(2), endTs = occ(2) + HOUR, reminders = null))
            .getOrThrow().eventId

        assertEquals(listOf("Team"), march().first { it.eventId == newId }.categories)
        assertTrue("ana@example.test" in f.reader.getAttendeesWithOwner(newId, SYNCED_CAL).attendees.map { it.email })
    }

    // ---- deletes ----

    @Test
    fun `deleting one occurrence of a synced series removes just that one, and again adds nothing`() = runTest {
        val id = createSeries()

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false)
        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false)

        assertEquals(listOf(occ(0), occ(2), occ(3)), march().map { it.startTs })
        assertEquals(1, exceptionRows(id).size)
        assertEquals(Events.STATUS_CANCELED.toString(), exceptionRows(id).single()[Events.STATUS])
    }

    @Test
    fun `deleting one occurrence of a series that was never synced removes just that one`() = runTest {
        val id = createSeries(seriesDraft(calendarId = LOCAL_CAL), synced = false)

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        assertEquals(listOf(occ(0), occ(2), occ(3)), march().map { it.startTs })
        assertTrue(exceptionRows(id).isEmpty())
    }

    // ---- one occurrence of a series without a sync id ----
    // The occurrence is excluded through the series' EXDATE and a changed occurrence is saved as
    // an event of its own (the repository's SeriesRow.hasSyncId says why).

    /** Occurrence 1 (Tue 12 Mar, 10:00 New York) as the series' UTC EXDATE stamp. */
    private val occ1Stamp = "20240312T140000Z"

    private fun storedExdate(id: Long) = f.eventRow(id)!![Events.EXDATE]

    @Test
    fun `excluding an occurrence carries the series' start, rule, length, zone and all-day flag`() = runTest {
        val id = createSeries(synced = false)
        val before = f.eventRow(id)!!

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        val update = f.provider.appEventUpdates.last()
        assertEquals(listOf(id), update.rowIds)
        assertTrue(
            update.columns.toString(),
            update.columns.containsAll(setOf(Events.EXDATE, Events.DTSTART, Events.RRULE, Events.DURATION, Events.EVENT_TIMEZONE, Events.ALL_DAY)),
        )
        val after = f.eventRow(id)!!
        for (column in listOf(Events.DTSTART, Events.RRULE, Events.DURATION, Events.EVENT_TIMEZONE, Events.ALL_DAY)) {
            assertEquals(column, before[column], after[column])
        }
        assertEquals(occ1Stamp, storedExdate(id))
    }

    @Test
    fun `deleting two occurrences of a never-synced series one after another keeps the rest`() = runTest {
        val id = createSeries(synced = false)

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()
        f.writer.deleteSingleOccurrence(id, occ(2), isAllDay = false).getOrThrow()

        assertEquals(listOf(occ(0), occ(3)), march().map { it.startTs })
    }

    @Test
    fun `deleting an occurrence a never-synced series already excludes writes nothing`() = runTest {
        val id = createSeries(synced = false)
        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()
        val updates = f.provider.appEventUpdates.size

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        assertEquals(updates, f.provider.appEventUpdates.size)
        assertEquals(occ1Stamp, storedExdate(id))
    }

    @Test
    fun `excluding an occurrence keeps the stamps already there in one form`() = runTest {
        val id = createSeries(synced = false)
        // Occurrence 2 (19 Mar, 10:00 New York), stored the way some apps write local stamps.
        f.provider.updateRow(SqliteCalendarProvider.EVENTS, id, Events.EXDATE to "America/New_York;20240319T100000")

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        assertEquals("20240319T140000Z,$occ1Stamp", storedExdate(id))
        assertEquals(listOf(occ(0), occ(3)), march().map { it.startTs })
    }

    @Test
    fun `an exclusion list with a stamp the app can't read is kept as stored and added to on a new line`() = runTest {
        val id = createSeries(synced = false)
        f.provider.updateRow(SqliteCalendarProvider.EVENTS, id, Events.EXDATE to "America/New_York;20240319T100000,garbage")

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        assertEquals("America/New_York;20240319T100000,garbage\n$occ1Stamp", storedExdate(id))
    }

    @Test
    fun `a stamp with a space after the comma counts as unreadable and is kept`() = runTest {
        val id = createSeries(synced = false)
        // The platform parses each piece untrimmed, so it can't read this list either.
        f.provider.updateRow(SqliteCalendarProvider.EVENTS, id, Events.EXDATE to "20240319T140000Z, 20240326T140000Z")

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        assertEquals("20240319T140000Z, 20240326T140000Z\n$occ1Stamp", storedExdate(id))
    }

    @Test
    fun `a date stamp on a timed series counts as unreadable and is kept`() = runTest {
        val id = createSeries(synced = false)
        f.provider.updateRow(SqliteCalendarProvider.EVENTS, id, Events.EXDATE to "20240319")

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        assertEquals("20240319\n$occ1Stamp", storedExdate(id))
    }

    @Test
    fun `an exclusion stored in another form for the same occurrence counts as already there`() = runTest {
        val id = createSeries(synced = false)
        // Occurrence 1 at 10:00 New York, written by another app as a local stamp.
        f.provider.updateRow(SqliteCalendarProvider.EVENTS, id, Events.EXDATE to "America/New_York;20240312T100000")
        val updates = f.provider.appEventUpdates.size
        val rows = f.provider.rows(SqliteCalendarProvider.EVENTS).size

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()
        val change = f.writer.editSingleOccurrence(id, occ(1), movedDraft(1))

        assertEquals(updates, f.provider.appEventUpdates.size)
        assertEquals(CalendarError.DeviceCalendar.EventNotFound, (change.exceptionOrNull() as CalendarErrorException).error)
        assertEquals(rows, f.provider.rows(SqliteCalendarProvider.EVENTS).size)
    }

    @Test
    fun `a local stamp without a prefix is read in UTC, as the platform reads it`() = runTest {
        val id = createSeries(synced = false)
        // 10:00 UTC on 19 Mar names no occurrence (they are at 14:00 UTC from 12 Mar on).
        f.provider.updateRow(SqliteCalendarProvider.EVENTS, id, Events.EXDATE to "20240319T100000")

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        assertEquals("20240319T100000Z,$occ1Stamp", storedExdate(id))
        assertEquals(listOf(occ(0), occ(2), occ(3)), march().map { it.startTs })
    }

    @Test
    fun `a prefix that isn't a zone id makes its stamps unreadable`() = runTest {
        val id = createSeries(synced = false)
        f.provider.updateRow(SqliteCalendarProvider.EVENTS, id, Events.EXDATE to "TZID=America/New_York;20240319T100000")

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        assertEquals("TZID=America/New_York;20240319T100000\n$occ1Stamp", storedExdate(id))
    }

    @Test
    fun `each line of a multi-line exclusion list is read with its own prefix`() = runTest {
        val id = createSeries(synced = false)
        f.provider.updateRow(
            SqliteCalendarProvider.EVENTS, id,
            Events.EXDATE to "America/New_York;20240319T100000\nAmerica/New_York;20240326T100000",
        )

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        assertEquals("20240319T140000Z,20240326T140000Z,$occ1Stamp", storedExdate(id))
        assertEquals(listOf(occ(0)), march().map { it.startTs })
    }

    @Test
    fun `a time that isn't midnight on an all-day series counts as unreadable and is kept`() = runTest {
        val id = createSeries(
            f.draft(title = "Gym", isAllDay = true, startTs = DAY0, endTs = DAY0 + DAY - 1, rrule = "FREQ=DAILY;COUNT=3", reminders = emptyList()),
            synced = false,
        )
        f.provider.updateRow(SqliteCalendarProvider.EVENTS, id, Events.EXDATE to "20240306T100000Z")

        f.writer.deleteSingleOccurrence(id, DAY0 + 2 * DAY, isAllDay = true).getOrThrow()

        assertEquals("20240306T100000Z\n20240307", storedExdate(id))
    }

    @Test
    fun `excluding an occurrence carries a stored RDATE and leaves out a column stored as null`() = runTest {
        val id = createSeries(synced = false)
        f.provider.updateRow(SqliteCalendarProvider.EVENTS, id, Events.RDATE to "20240330T140000Z", Events.ALL_DAY to null)

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        val update = f.provider.appEventUpdates.last()
        assertTrue(update.columns.toString(), Events.RDATE in update.columns)
        assertFalse(update.columns.toString(), Events.ALL_DAY in update.columns)
        assertEquals("20240330T140000Z", f.eventRow(id)!![Events.RDATE])
    }

    @Test
    fun `a series whose sync id is empty takes the exclusion path`() = runTest {
        val id = createSeries(synced = false)
        f.provider.updateRow(SqliteCalendarProvider.EVENTS, id, Events._SYNC_ID to "")

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        assertEquals(listOf(occ(0), occ(2), occ(3)), march().map { it.startTs })
        assertTrue(exceptionRows(id).isEmpty())
        assertEquals(occ1Stamp, storedExdate(id))
    }

    @Test
    fun `deleting one day of a never-synced all-day series removes just that day`() = runTest {
        val id = createSeries(
            f.draft(title = "Gym", isAllDay = true, startTs = DAY0, endTs = DAY0 + DAY - 1, rrule = "FREQ=DAILY;COUNT=3", reminders = emptyList()),
            synced = false,
        )

        f.writer.deleteSingleOccurrence(id, DAY0 + DAY, isAllDay = true).getOrThrow()

        assertEquals(listOf(DAY_CODE, DAY_CODE + 2), march().map { it.startDay })
        assertEquals("20240306", storedExdate(id))
    }

    @Test
    fun `the changed copy of a never-synced series' occurrence is an event of its own with the series' guests, tags and reminder types`() = runTest {
        val guest = f.guest("ana@example.test", "Ana")
        val id = createSeries(seriesDraft().copy(attendees = listOf(guest), categories = listOf("Team")), synced = false)
        f.provider.insertRow(SqliteCalendarProvider.REMINDERS, Reminders.EVENT_ID to id, Reminders.MINUTES to 30, Reminders.METHOD to Reminders.METHOD_EMAIL)

        // The draft's color and availability differ from the series', so the copy shows
        // which ones it got.
        val draftColor = 0xFF445566.toInt()
        val draft = movedDraft(1).copy(reminders = null, availability = Events.AVAILABILITY_BUSY, eventColor = draftColor)

        val copyId = f.writer.editSingleOccurrence(id, occ(1), draft).getOrThrow().eventId

        val moved = march()[1]
        assertEquals(copyId, moved.eventId)
        assertNull(moved.originalId)
        val row = f.eventRow(copyId)!!
        assertNull(row[Events.RRULE])
        assertNull(row[Events.ORIGINAL_ID])
        assertEquals((occ(1) + 3 * HOUR).toString(), row[Events.DTEND])
        assertEquals(Events.AVAILABILITY_BUSY.toString(), row[Events.AVAILABILITY])
        assertEquals(f.eventRow(id)!![Events.ORGANIZER], row[Events.ORGANIZER])
        assertEquals(listOf("Team"), moved.categories)
        assertEquals(listOf(10 to Reminders.METHOD_ALERT, 30 to Reminders.METHOD_EMAIL), f.provider.reminderRows(copyId))
        assertTrue("ana@example.test" in f.reader.getAttendeesWithOwner(copyId, SYNCED_CAL).attendees.map { it.email })
        assertEquals(draftColor, moved.eventColor)
    }

    @Test
    fun `changing an occurrence a never-synced series already excludes writes nothing`() = runTest {
        val id = createSeries(synced = false)
        f.writer.editSingleOccurrence(id, occ(1), movedDraft(1)).getOrThrow()
        val rows = f.provider.rows(SqliteCalendarProvider.EVENTS).size

        // A second save from a screen still showing the original occurrence.
        val result = f.writer.editSingleOccurrence(id, occ(1), movedDraft(1, title = "Standup (again)"))

        assertEquals(CalendarError.DeviceCalendar.EventNotFound, (result.exceptionOrNull() as CalendarErrorException).error)
        assertEquals(rows, f.provider.rows(SqliteCalendarProvider.EVENTS).size)
        assertEquals(listOf("Standup", "Standup (moved)", "Standup", "Standup"), march().map { it.title })
    }

    /**
     * An exception row for occurrence 1 on a series without a sync id, as an older version of the
     * app or another calendar app leaves it: seeded directly, so the provider's drop doesn't run.
     */
    private fun seedLeftover(
        id: Long,
        status: Int = Events.STATUS_CONFIRMED,
        syncId: String? = null,
    ): Long = f.provider.insertRow(
        SqliteCalendarProvider.EVENTS,
        Events.CALENDAR_ID to SYNCED_CAL, Events.TITLE to "Standup (moved)", Events.DTSTART to occ(1) + 2 * HOUR,
        Events.DTEND to occ(1) + 3 * HOUR, Events.EVENT_TIMEZONE to EVENT_ZONE, Events.ORIGINAL_ID to id,
        Events.ORIGINAL_INSTANCE_TIME to occ(1), Events.STATUS to status, Events._SYNC_ID to syncId,
    )

    @Test
    fun `deleting an occurrence of a never-synced series that has a moved exception row removes both`() = runTest {
        val id = createSeries(synced = false)
        val leftover = seedLeftover(id)

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        assertNull(f.eventRow(leftover))
        assertEquals(occ1Stamp, storedExdate(id))
        assertEquals(listOf(occ(0), occ(2), occ(3)), march().map { it.startTs })
    }

    @Test
    fun `deleting an occurrence of a never-synced series that has a cancelled exception row excludes it`() = runTest {
        val id = createSeries(synced = false)
        val leftover = seedLeftover(id, status = Events.STATUS_CANCELED)

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        assertNull(f.eventRow(leftover))
        assertEquals(occ1Stamp, storedExdate(id))
        assertEquals(listOf(occ(0), occ(2), occ(3)), march().map { it.startTs })
    }

    @Test
    fun `an occurrence already excluded but with a leftover exception row loses the row and the series isn't rewritten`() = runTest {
        val id = createSeries(synced = false)
        f.provider.updateRow(SqliteCalendarProvider.EVENTS, id, Events.EXDATE to occ1Stamp)
        val leftover = seedLeftover(id, status = Events.STATUS_CANCELED)
        val updates = f.provider.appEventUpdates.size

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        assertNull(f.eventRow(leftover))
        assertEquals(updates, f.provider.appEventUpdates.size)
        assertEquals(occ1Stamp, storedExdate(id))
    }

    @Test
    fun `an exception row with its own sync id is left in place and the occurrence is still excluded`() = runTest {
        // An app delete of a synced row only marks it deleted for its adapter to send a server
        // delete, so such a row is not the app's to remove.
        val id = createSeries(synced = false)
        val leftover = seedLeftover(id, syncId = "exception-on-server")

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        assertEquals(Events.STATUS_CONFIRMED.toString(), f.eventRow(leftover)!![Events.STATUS])
        assertEquals("0", f.eventRow(leftover)!![Events.DELETED])
        assertEquals(occ1Stamp, storedExdate(id))
    }

    @Test
    fun `exception rows of another occurrence or with their own recurrence are left in place`() = runTest {
        val id = createSeries(synced = false)
        val otherOccurrence = f.provider.insertRow(
            SqliteCalendarProvider.EVENTS,
            Events.CALENDAR_ID to SYNCED_CAL, Events.TITLE to "Standup (moved)", Events.DTSTART to occ(2) + 2 * HOUR,
            Events.DTEND to occ(2) + 3 * HOUR, Events.EVENT_TIMEZONE to EVENT_ZONE, Events.ORIGINAL_ID to id,
            Events.ORIGINAL_INSTANCE_TIME to occ(2), Events.STATUS to Events.STATUS_CONFIRMED,
        )
        // Deleting a row with its own rule would also delete that row's exceptions.
        val ownRule = f.provider.insertRow(
            SqliteCalendarProvider.EVENTS,
            Events.CALENDAR_ID to SYNCED_CAL, Events.TITLE to "Standup (split)", Events.DTSTART to occ(1),
            Events.DURATION to "PT1H", Events.RRULE to "FREQ=DAILY;COUNT=2", Events.EVENT_TIMEZONE to EVENT_ZONE,
            Events.ORIGINAL_ID to id, Events.ORIGINAL_INSTANCE_TIME to occ(1),
        )
        val ownDates = f.provider.insertRow(
            SqliteCalendarProvider.EVENTS,
            Events.CALENDAR_ID to SYNCED_CAL, Events.TITLE to "Standup (dates)", Events.DTSTART to occ(1),
            Events.DURATION to "PT1H", Events.RDATE to occ1Stamp, Events.EVENT_TIMEZONE to EVENT_ZONE,
            Events.ORIGINAL_ID to id, Events.ORIGINAL_INSTANCE_TIME to occ(1),
        )

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        assertEquals("0", f.eventRow(otherOccurrence)!![Events.DELETED])
        assertEquals("0", f.eventRow(ownRule)!![Events.DELETED])
        assertEquals("0", f.eventRow(ownDates)!![Events.DELETED])
        assertEquals(occ1Stamp, storedExdate(id))
    }

    @Test
    fun `a series deleted while its occurrence is being excluded keeps the leftover row and reports not found`() = runTest {
        val id = createSeries(synced = false)
        val leftover = seedLeftover(id, status = Events.STATUS_CANCELED)
        // Stands in for another app deleting the series between the read and the batch: the
        // leftover's delete takes the series with it, so the series update matches no row.
        f.provider.db.execSQL(
            "CREATE TRIGGER drop_series AFTER DELETE ON ${SqliteCalendarProvider.EVENTS} " +
                "BEGIN DELETE FROM ${SqliteCalendarProvider.EVENTS} WHERE ${Events._ID} = $id; END",
        )

        val result = f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false)

        assertEquals(CalendarError.DeviceCalendar.EventNotFound, (result.exceptionOrNull() as CalendarErrorException).error)
        assertEquals(Events.STATUS_CANCELED.toString(), f.eventRow(leftover)!![Events.STATUS])
        assertNull(storedExdate(id))
    }

    @Test
    fun `an occurrence of a never-synced series is not written when its exception rows can't be read`() = runTest {
        val id = createSeries(synced = false)
        val leftover = seedLeftover(id, status = Events.STATUS_CANCELED)
        for (failure in SqliteCalendarProvider.QueryFailure.entries) {
            f.provider.exactProjectionFailures[setOf(Events._ID)] = failure
            val updates = f.provider.appEventUpdates.size

            val result = f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false)

            f.provider.exactProjectionFailures.clear()
            assertTrue("$failure must fail", result.isFailure)
            assertEquals("$failure must keep the row", Events.STATUS_CANCELED.toString(), f.eventRow(leftover)!![Events.STATUS])
            assertEquals("$failure must not update the series", updates, f.provider.appEventUpdates.size)
            assertNull("$failure must not write EXDATE", storedExdate(id))
        }
    }

    @Test
    fun `an occurrence left by an older version can be deleted after the series shows again`() = runTest {
        // The older version's write: a cancelled exception row inserted through the provider,
        // which drops the whole series.
        val id = createSeries(synced = false)
        val values = SqliteCalendarProvider.valuesOf(
            listOf(
                Events.CALENDAR_ID to SYNCED_CAL, Events.TITLE to "Standup", Events.DTSTART to occ(1),
                Events.DTEND to occ(1) + HOUR, Events.EVENT_TIMEZONE to EVENT_ZONE, Events.ORIGINAL_ID to id,
                Events.ORIGINAL_INSTANCE_TIME to occ(1), Events.STATUS to Events.STATUS_CANCELED,
            ),
        )
        f.context.contentResolver.insert(Events.CONTENT_URI, values)
        assertTrue(march().none { it.eventId == id })
        // Another occurrence's delete re-expands the series; the old row hides nothing, so
        // occurrence 1 shows again.
        f.writer.deleteSingleOccurrence(id, occ(2), isAllDay = false).getOrThrow()
        assertEquals(listOf(occ(0), occ(1), occ(3)), march().filter { it.eventId == id }.map { it.startTs })

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        assertEquals(listOf(occ(0), occ(3)), march().map { it.startTs })
        assertTrue(exceptionRows(id).isEmpty())
    }

    @Test
    fun `deleting an occurrence whose series is gone still cancels its exception row`() = runTest {
        val id = createSeries(synced = false)
        val leftover = seedLeftover(id)
        f.provider.db.execSQL("DELETE FROM ${SqliteCalendarProvider.EVENTS} WHERE ${Events._ID} = ?", arrayOf<Any>(id))

        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        assertEquals(Events.STATUS_CANCELED.toString(), f.eventRow(leftover)!![Events.STATUS])
    }

    @Test
    fun `the export read of a never-synced series lists a deleted occurrence in its EXDATE`() = runTest {
        val id = createSeries(synced = false)
        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false).getOrThrow()

        val export = f.reader.getEventWithExceptionsForExport(id)!!

        assertEquals(occ1Stamp, export.master.exdate)
        assertTrue(export.exceptions.isEmpty())
    }

    @Test
    fun `deleting this and future ends the series before that occurrence`() = runTest {
        val id = createSeries()

        f.writer.deleteThisAndFuture(id, occ(2), isAllDay = false)

        assertEquals(listOf(occ(0), occ(1)), march().map { it.startTs })
    }

    // ---- ending the old series keeps what it stored ----

    private val timeColumns = setOf(Events.DTSTART, Events.DURATION, Events.EVENT_TIMEZONE, Events.ALL_DAY)

    /** The columns of the one read the ending update is built from (with the series' sync id). */
    private val seriesReadColumns = timeColumns +
        setOf(Events.RRULE, Events.RDATE, Events.EXDATE, Events._SYNC_ID)

    /** The columns of the last app update of series [id], the one that ended it. */
    private fun endingUpdateOf(id: Long) = f.provider.appEventUpdates.last { id in it.rowIds }.columns

    private fun timeFields(id: Long) = f.eventRow(id)!!.filterKeys { it in timeColumns }

    private class SeriesCase(val label: String, val draft: DeviceEventDraft, val splitAt: Long, val length: Long)

    /** Endless, counted and dated rules on both calendars, and an all-day series. */
    private fun seriesCases(): List<SeriesCase> = buildList {
        for (rule in listOf("FREQ=WEEKLY;BYDAY=TU", "FREQ=WEEKLY;BYDAY=TU;COUNT=4", "FREQ=WEEKLY;BYDAY=TU;UNTIL=20240331T000000Z")) {
            for (calendar in listOf(SYNCED_CAL, LOCAL_CAL)) {
                add(SeriesCase("$rule in calendar $calendar", seriesDraft(rrule = rule, calendarId = calendar), occ(2), HOUR))
            }
        }
        val allDay = f.draft(title = "Gym", isAllDay = true, startTs = DAY0, endTs = DAY0 + DAY - 1, rrule = "FREQ=DAILY;COUNT=5", reminders = emptyList())
        add(SeriesCase("all-day daily", allDay, DAY0 + 2 * DAY, DAY - 1))
    }

    private suspend fun createCase(case: SeriesCase): Long = createSeries(case.draft, synced = case.draft.calendarId == SYNCED_CAL)

    private suspend fun occurrencesBefore(split: Long) =
        march().filter { it.startTs < split }.map { Triple(it.eventId, it.startTs, it.title) }

    @Test
    fun `deleting this and future keeps the series' stored start, length, zone and all-day flag`() = runTest {
        for (case in seriesCases()) {
            val id = createCase(case)
            val stored = timeFields(id)
            val rule = f.eventRow(id)!![Events.RRULE]
            val before = occurrencesBefore(case.splitAt)

            f.writer.deleteThisAndFuture(id, case.splitAt, isAllDay = case.draft.isAllDay).getOrThrow()

            assertEquals(case.label, stored, timeFields(id))
            assertTrue(case.label, endingUpdateOf(id).containsAll(timeColumns + Events.RRULE))
            assertNotEquals(case.label, rule, f.eventRow(id)!![Events.RRULE])
            assertEquals(case.label, before, occurrencesBefore(case.splitAt))
            assertTrue(case.label, march().none { it.eventId == id && it.startTs >= case.splitAt })
            f.writer.deleteEvent(id).getOrThrow()
        }
    }

    @Test
    fun `this and future keeps the old series' stored start, length, zone and all-day flag`() = runTest {
        for (case in seriesCases()) {
            val id = createCase(case)
            val stored = timeFields(id)
            val rule = f.eventRow(id)!![Events.RRULE]
            val before = occurrencesBefore(case.splitAt)
            val future = case.draft.copy(title = "${case.draft.title} v2", startTs = case.splitAt, endTs = case.splitAt + case.length)

            val newId = f.writer.editThisAndFuture(id, case.splitAt, future).getOrThrow().eventId

            assertNotEquals(case.label, id, newId)
            assertEquals(case.label, stored, timeFields(id))
            assertTrue(case.label, endingUpdateOf(id).containsAll(timeColumns + Events.RRULE))
            assertNotEquals(case.label, rule, f.eventRow(id)!![Events.RRULE])
            assertEquals(case.label, before, occurrencesBefore(case.splitAt))
            f.writer.deleteEvent(newId).getOrThrow()
            f.writer.deleteEvent(id).getOrThrow()
        }
    }

    @Test
    fun `ending a series a sync adapter stored without a zone or all-day flag leaves them unset`() = runTest {
        val id = f.provider.insertRow(
            SqliteCalendarProvider.EVENTS,
            Events.CALENDAR_ID to SYNCED_CAL, Events.TITLE to "Standup", Events.DTSTART to T0,
            Events.DURATION to "P3600S", Events.RRULE to "FREQ=WEEKLY", Events._SYNC_ID to "adapter-series",
        )

        f.writer.deleteThisAndFuture(id, T0 + 2 * WEEK, isAllDay = false).getOrThrow()

        val row = f.eventRow(id)!!
        assertNull(row[Events.EVENT_TIMEZONE])
        assertNull(row[Events.ALL_DAY])
        assertEquals("P3600S", row[Events.DURATION])
        assertEquals(T0.toString(), row[Events.DTSTART])
        assertTrue(row[Events.RRULE]!!.contains("UNTIL="))
        assertEquals(setOf(Events.DTSTART, Events.DURATION, Events.RRULE), endingUpdateOf(id))
    }

    @Test
    fun `ending a series writes nothing when its stored start and length can't be read`() = runTest {
        val id = createSeries(seriesDraft(rrule = "FREQ=WEEKLY;BYDAY=TU"))
        val rowsBefore = f.provider.rows(SqliteCalendarProvider.EVENTS)
        for (failure in SqliteCalendarProvider.QueryFailure.entries) {
            // Only the read of the fields the ending update carries fails; the series itself
            // reads fine.
            f.provider.exactProjectionFailures[seriesReadColumns] = failure

            val deleted = f.writer.deleteThisAndFuture(id, occ(2), isAllDay = false)
            val split = f.writer.editThisAndFuture(id, occ(2), seriesDraft(rrule = "FREQ=WEEKLY;BYDAY=TU").copy(startTs = occ(2), endTs = occ(2) + HOUR))

            f.provider.exactProjectionFailures.clear()
            assertTrue("$failure must fail the delete", deleted.isFailure)
            assertTrue("$failure must fail the split", split.isFailure)
            assertEquals("$failure must write nothing", rowsBefore, f.provider.rows(SqliteCalendarProvider.EVENTS))
        }
    }

    @Test
    fun `ending a series writes nothing when the series can't be read`() = runTest {
        val id = createSeries(seriesDraft(rrule = "FREQ=WEEKLY;BYDAY=TU"))
        val rowsBefore = f.provider.rows(SqliteCalendarProvider.EVENTS)
        for (failure in SqliteCalendarProvider.QueryFailure.entries) {
            f.provider.queryFailures[SqliteCalendarProvider.EVENTS] = failure

            val deleted = f.writer.deleteThisAndFuture(id, occ(2), isAllDay = false)
            val split = f.writer.editThisAndFuture(id, occ(2), seriesDraft(rrule = "FREQ=WEEKLY;BYDAY=TU").copy(startTs = occ(2), endTs = occ(2) + HOUR))

            f.provider.queryFailures.clear()
            assertTrue("$failure must fail the delete", deleted.isFailure)
            assertTrue("$failure must fail the split", split.isFailure)
            assertEquals("$failure must write nothing", rowsBefore, f.provider.rows(SqliteCalendarProvider.EVENTS))
        }
    }

    @Test
    fun `deleting this and future from the first occurrence removes the whole series`() = runTest {
        val id = createSeries()

        f.writer.deleteThisAndFuture(id, occ(0), isAllDay = false)

        assertTrue(march().isEmpty())
    }

    @Test
    fun `deleting a synced series removes every occurrence and the exceptions the app created`() = runTest {
        val id = createSeries()
        f.writer.editSingleOccurrence(id, occ(1), movedDraft(1))
        f.writer.deleteSingleOccurrence(id, occ(2), isAllDay = false)

        f.writer.deleteEvent(id)

        assertTrue(march().isEmpty())
        assertEquals("1", f.eventRow(id)!![Events.DELETED])
        assertTrue("never-synced exceptions go with it", exceptionRows(id).isEmpty())
    }

    // ---- reminders and quick view follow the edits ----

    @Test
    fun `a moved occurrence's reminder fires at its new time`() = runTest {
        val id = createSeries()
        f.writer.editSingleOccurrence(id, occ(1), movedDraft(1))

        val next = f.repository.getNextUpcomingReminder(setOf(SYNCED_CAL), afterMs = occ(0) + HOUR)

        assertEquals(occ(1) + 2 * HOUR - 10 * MINUTE, next?.triggerTime)
    }

    @Test
    fun `a deleted occurrence's reminder doesn't fire and the next one does`() = runTest {
        val id = createSeries()
        f.writer.deleteSingleOccurrence(id, occ(1), isAllDay = false)

        val next = f.repository.getNextUpcomingReminder(setOf(SYNCED_CAL), afterMs = occ(0) + HOUR)

        assertEquals(occ(2) - 10 * MINUTE, next?.triggerTime)
    }

    @Test
    fun `the quick view opens a series at its next occurrence and none once it has ended`() = runTest {
        val id = createSeries()

        assertEquals(occ(2), f.reader.resolveQuickViewOccurrenceStart(id, nowMs = occ(1) + 2 * DAY))
        assertNull(f.reader.resolveQuickViewOccurrenceStart(id, nowMs = occ(3) + 2 * DAY))
    }

    @Test
    fun `the quick view skips a deleted occurrence`() = runTest {
        val id = createSeries()
        f.writer.deleteSingleOccurrence(id, occ(2), isAllDay = false)

        assertEquals(occ(3), f.reader.resolveQuickViewOccurrenceStart(id, nowMs = occ(1) + 2 * DAY))
    }

    @Ignore("The next-occurrence lookup pads its window back a day and matches on overlap, so an occurrence that ended within the last day is returned instead of the next one")
    @Test
    fun `the quick view opens the next occurrence, not one that ended yesterday`() = runTest {
        val id = createSeries()

        // A day after the second occurrence started: it ended 23 hours ago.
        assertEquals(occ(2), f.reader.resolveQuickViewOccurrenceStart(id, nowMs = occ(1) + DAY))
    }

    // ---- export read ----

    @Test
    fun `the export read returns the series, every exception including cancelled ones, and their reminders`() = runTest {
        val id = createSeries()
        f.writer.editSingleOccurrence(id, occ(1), movedDraft(1))
        f.writer.deleteSingleOccurrence(id, occ(2), isAllDay = false)

        val export = f.reader.getEventWithExceptionsForExport(id)!!

        assertEquals(id, export.master.id)
        assertEquals(listOf(occ(1), occ(2)), export.exceptions.map { it.originalInstanceTime })
        assertEquals(listOf(Events.STATUS_CONFIRMED, Events.STATUS_CANCELED), export.exceptions.map { it.status })
        assertEquals(listOf(10), export.remindersById[id])
        assertEquals(listOf(10), export.remindersById[export.exceptions[0].id])
        assertFalse(export.exceptions.any { it.rrule != null })
    }

    @Test
    fun `an all-day series occurrence can be moved and deleted`() = runTest {
        val id = createSeries(f.draft(title = "Gym", isAllDay = true, startTs = DAY0, endTs = DAY0 + DAY - 1, rrule = "FREQ=DAILY;COUNT=3", reminders = emptyList()))

        f.writer.editSingleOccurrence(id, DAY0 + DAY, f.draft(title = "Gym (moved)", isAllDay = true, startTs = DAY0 + 5 * DAY, endTs = DAY0 + 6 * DAY - 1, reminders = emptyList()))
        f.writer.deleteSingleOccurrence(id, DAY0 + 2 * DAY, isAllDay = true)

        assertEquals(listOf(DAY_CODE, DAY_CODE + 5), march().map { it.startDay })
    }

    // ---- multi-day all-day series (#444) ----

    private val tripRule = "FREQ=WEEKLY;INTERVAL=2;BYDAY=FR"

    /** The start and end the form saves for an all-day event over [first]..[last]. */
    private fun allDaySpan(first: LocalDate, last: LocalDate): Pair<Long, Long> =
        EventFormState(isAllDay = true, dateMillis = phoneMidnight(first), endDateMillis = phoneMidnight(last)).toStartEndTs()

    private fun tripDraft(first: LocalDate, last: LocalDate, title: String = "Trip", rrule: String? = tripRule): DeviceEventDraft {
        val (start, end) = allDaySpan(first, last)
        return f.draft(title = title, isAllDay = true, startTs = start, endTs = end, rrule = rrule, reminders = emptyList())
    }

    private suspend fun createTrip(): Long = createSeries(tripDraft(LocalDate.of(2027, 1, 29), LocalDate.of(2027, 1, 31)))

    /** Each shown occurrence's first and last day, from 25 Jan to 31 Mar 2027. */
    private suspend fun tripSpans(): List<Pair<Int, Int>> =
        f.repository.getInstancesForDayRange(20270125, 20270331, setOf(SYNCED_CAL))
            .sortedBy { it.startTs }.map { it.startDay to it.endDay }

    private val threeDaySpans = listOf(
        20270129 to 20270131, 20270212 to 20270214, 20270226 to 20270228, 20270312 to 20270314, 20270326 to 20270328,
    )

    @Test
    fun `a multi-day all-day series shows every occurrence over all its days`() = runTest {
        val id = createTrip()

        assertEquals("P3D", f.eventRow(id)!![Events.DURATION])
        assertEquals(threeDaySpans, tripSpans())
    }

    @Test
    fun `editing a multi-day all-day series keeps every occurrence's days`() = runTest {
        val id = createTrip()

        f.writer.updateEvent(id, tripDraft(LocalDate.of(2027, 1, 29), LocalDate.of(2027, 1, 31), title = "Ski trip")).getOrThrow()

        assertEquals("P3D", f.eventRow(id)!![Events.DURATION])
        assertEquals(threeDaySpans, tripSpans())
    }

    @Test
    fun `this and future on a multi-day all-day series keeps both halves' days`() = runTest {
        val id = createTrip()
        val (feb12, _) = allDaySpan(LocalDate.of(2027, 2, 12), LocalDate.of(2027, 2, 12))

        val newId = f.writer.editThisAndFuture(id, feb12, tripDraft(LocalDate.of(2027, 2, 12), LocalDate.of(2027, 2, 14), title = "Ski trip"))
            .getOrThrow().eventId

        assertEquals("P3D", f.eventRow(newId)!![Events.DURATION])
        assertEquals(threeDaySpans, tripSpans())
    }

    @Test
    fun `editing one occurrence of a multi-day all-day series keeps every occurrence's days`() = runTest {
        val id = createTrip()
        val (feb12, _) = allDaySpan(LocalDate.of(2027, 2, 12), LocalDate.of(2027, 2, 12))

        f.writer.editSingleOccurrence(id, feb12, tripDraft(LocalDate.of(2027, 2, 12), LocalDate.of(2027, 2, 14), title = "Ski trip", rrule = null))
            .getOrThrow()

        assertEquals(threeDaySpans, tripSpans())
    }

    @Test
    fun `a multi-day all-day series reopens with its last day as the end date`() = runTest {
        val id = createTrip()

        val opened = f.reader.getEventForEdit(id, occurrenceTs = null, isAllDay = true)!!
        val form = opened.event.toFormState(opened.reminders, calendarColor = null, calendarName = "Work", deviceCalendarGroups = emptyList())

        assertEquals(LocalDate.of(2027, 1, 29), phoneLocalDate(form.dateMillis))
        assertEquals(LocalDate.of(2027, 1, 31), phoneLocalDate(form.endDateMillis))
    }
}
