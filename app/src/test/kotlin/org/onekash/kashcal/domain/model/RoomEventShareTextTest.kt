package org.onekash.kashcal.domain.model

import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.contacts.ContactEventType
import org.onekash.kashcal.data.contacts.ContactEventUtils
import org.onekash.kashcal.data.db.entity.Event
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.Locale
import java.util.TimeZone

/** Tests the text sent when a Room event is shared: which day, which title and the layout. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33], qualifiers = "en-rUS")
class RoomEventShareTextTest {

    private val phoneZone = TimeZone.getDefault()
    private val phoneLocale = Locale.getDefault()
    private val resources: Resources =
        ApplicationProvider.getApplicationContext<android.content.Context>().resources

    @Before
    fun setUp() {
        Locale.setDefault(Locale.US)
        phoneIn("America/Los_Angeles")
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(phoneZone)
        Locale.setDefault(phoneLocale)
    }

    private fun phoneIn(zone: String) = TimeZone.setDefault(TimeZone.getTimeZone(zone))

    private fun at(time: String) = Instant.parse(time).toEpochMilli()

    private fun event(start: String, end: String, allDay: Boolean = false, rrule: String? = null) = Event(
        id = 1, uid = "e@example.test", calendarId = 1, title = "Standup", startTs = at(start), endTs = at(end),
        isAllDay = allDay, timezone = "America/Los_Angeles".takeUnless { allDay }, rrule = rrule, dtstamp = 0L,
    )

    private fun contactEvent(type: ContactEventType, year: Int?): Event {
        val start = ContactEventUtils.getStartTimestamp(4, 12, year)
        return Event(
            id = 1, uid = "", calendarId = 1, title = "Ann", startTs = start, endTs = start + DAY_MS - 1,
            isAllDay = true, timezone = "UTC", rrule = ContactEventUtils.yearlyRuleFor(4, 12), dtstamp = 0L,
            description = year?.let(ContactEventUtils::encodeEventYear), caldavUrl = type.getCaldavUrl("ann", 4, 12),
        )
    }

    private fun shared(event: Event, occurrence: String?, timePattern: String = "h:mm a"): String =
        event.buildShareText(occurrence?.let(::at), timePattern, resources)

    private fun text(vararg lines: String) = (lines.toList() + listOf("", "Shared from KashCal", "")).joinToString("\n")

    @Test
    fun `a one-off event is shared with its title, time and location`() {
        val event = event("2026-12-26T16:00:00Z", "2026-12-26T16:30:00Z")
        assertEquals(text("Standup", "Sat, Dec 26, 2026 8:00 AM - 8:30 AM"), shared(event, "2026-12-26T16:00:00Z"))
        assertEquals(
            text("Standup", "Sat, Dec 26, 2026 08:00 - 08:30", "Location: Room 4B"),
            shared(event.copy(location = "Room 4B"), null, timePattern = "HH:mm"),
        )
    }

    @Test
    fun `an event over midnight is shared with both dates`() {
        val event = event("2026-12-27T06:00:00Z", "2026-12-27T10:00:00Z")
        assertEquals(
            text("Standup", "Sat, Dec 26, 2026 10:00 PM - Sun, Dec 27, 2026 2:00 AM"),
            shared(event, "2026-12-27T06:00:00Z"),
        )
    }

    @Test
    fun `a repeating event is shared on the opened day`() {
        val series = event("2026-11-20T16:00:00Z", "2026-11-20T16:30:00Z", rrule = "FREQ=DAILY")
        assertEquals(text("Standup", "Sat, Dec 26, 2026 8:00 AM - 8:30 AM"), shared(series, "2026-12-26T16:00:00Z"))
    }

    @Test
    fun `a repeating all-day event is shared on the opened days in every phone zone`() {
        val series = event("2026-11-20T00:00:00Z", "2026-11-21T23:59:59.999Z", allDay = true, rrule = "FREQ=WEEKLY")
        for (zone in listOf("America/Los_Angeles", "UTC", "Asia/Tokyo")) {
            phoneIn(zone)
            assertEquals(
                zone,
                text("Standup", "Fri, Dec 25, 2026 - Sat, Dec 26, 2026 (All day)"),
                shared(series, "2026-12-25T00:00:00Z"),
            )
        }
    }

    @Test
    fun `a birthday or anniversary is shared under its full title on the opened day`() {
        val day = "Mon, Apr 12, 2027 (All day)"
        fun sharedOn2027(type: ContactEventType, year: Int?) =
            shared(contactEvent(type, year), "2027-04-12T00:00:00Z")

        assertEquals(text("Ann's 42nd Birthday", day), sharedOn2027(ContactEventType.BIRTHDAY, 1985))
        assertEquals(text("Ann's 42nd Anniversary", day), sharedOn2027(ContactEventType.ANNIVERSARY, 1985))
        assertEquals(text("Ann's Birthday", day), sharedOn2027(ContactEventType.BIRTHDAY, null))
    }

    @Test
    fun `a one-off event moved while open is shared at its new time`() {
        val moved = event("2026-12-28T16:00:00Z", "2026-12-28T16:30:00Z")
        assertEquals(text("Standup", "Mon, Dec 28, 2026 8:00 AM - 8:30 AM"), shared(moved, "2026-12-26T16:00:00Z"))
    }

    @Test
    fun `a changed occurrence is shared at its own time`() {
        val changed = event("2026-12-28T16:00:00Z", "2026-12-28T16:30:00Z")
            .copy(originalEventId = 9, originalInstanceTime = at("2026-12-26T16:00:00Z"))
        assertEquals(text("Standup", "Mon, Dec 28, 2026 8:00 AM - 8:30 AM"), shared(changed, "2026-12-26T16:00:00Z"))
    }

    @Test
    fun `a series opened without an occurrence is shared at its start`() {
        val series = event("2026-11-20T16:00:00Z", "2026-11-20T16:30:00Z", rrule = "FREQ=DAILY")
        assertEquals(text("Standup", "Fri, Nov 20, 2026 8:00 AM - 8:30 AM"), shared(series, null))
    }

    @Test
    fun `only a series starts on the opened occurrence`() {
        val opened = at("2026-12-26T16:00:00Z")
        val oneOff = event("2026-12-28T16:00:00Z", "2026-12-28T16:30:00Z")
        val series = event("2026-11-20T16:00:00Z", "2026-11-20T16:30:00Z", rrule = "FREQ=DAILY")
        val changed = oneOff.copy(originalEventId = 9, originalInstanceTime = opened)

        assertEquals(oneOff.startTs, oneOff.startOfOccurrence(opened))
        assertEquals(changed.startTs, changed.startOfOccurrence(opened))
        assertEquals(opened, series.startOfOccurrence(opened))
        assertEquals(series.startTs, series.startOfOccurrence(null))
    }

    private companion object {
        const val DAY_MS = 86_400_000L
    }
}
