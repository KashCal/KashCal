package org.onekash.kashcal.domain.share

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.icaldav.parser.ICalParser
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.sync.parser.icaldav.ICalEventMapper
import org.onekash.kashcal.util.IcsExporter
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.TimeZone

/** Tests that the share card's file gives an all-day event its own days in any phone zone. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class AllDayShareFileTest {

    private val phoneZone = TimeZone.getDefault()

    @After
    fun tearDown() = TimeZone.setDefault(phoneZone)

    /** Returns the row stored for an all-day event from [first] up to, not including, [end]. */
    private fun allDayEvent(first: String, end: String): Event {
        val ics = listOf(
            "BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Test//EN", "BEGIN:VEVENT", "UID:a@example.test",
            "DTSTAMP:20261201T000000Z", "DTSTART;VALUE=DATE:$first", "DTEND;VALUE=DATE:$end",
            "SUMMARY:Holiday", "END:VEVENT", "END:VCALENDAR", "",
        ).joinToString("\r\n")
        val parsed = ICalParser().parseAllEvents(ics).getOrNull()!!.single()
        return ICalEventMapper.toEntity(parsed, null, 1L, null, null).event
    }

    private fun sharedDates(event: Event): List<String> {
        val copy = singleOccurrenceForShare(event, event.startTs, event.endTs)
        return IcsExporter().shareCopyText(copy, fromDevice = false).lines()
            .filter { it.startsWith("DTSTART") || it.startsWith("DTEND") }.map { it.substringAfter(":") }
    }

    @Test
    fun `an all-day event is shared on its own days in every phone zone`() {
        val shared = listOf("America/Los_Angeles", "UTC", "Europe/Berlin", "Asia/Tokyo").associateWith { zone ->
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
            listOf(sharedDates(allDayEvent("20261226", "20261227")), sharedDates(allDayEvent("20261226", "20261229")))
        }

        val days = listOf(listOf("20261226", "20261227"), listOf("20261226", "20261229"))
        assertEquals(shared.mapValues { days }, shared)
    }
}
