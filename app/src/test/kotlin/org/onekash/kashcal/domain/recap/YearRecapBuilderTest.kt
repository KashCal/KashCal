package org.onekash.kashcal.domain.recap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.onekash.kashcal.domain.insights.RecapCalendar
import org.onekash.kashcal.domain.insights.RecapOccurrence
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class YearRecapBuilderTest {

    private val ny = ZoneId.of("America/New_York")
    private val tokyo = ZoneId.of("Asia/Tokyo")

    private val work = RecapCalendar(name = "Work", color = 1, accountNames = setOf("me@example.test"))
    private val family = RecapCalendar(name = "Family", color = 2, accountNames = setOf("me@example.test"))
    private val calendars = mapOf(1L to work, 2L to family)

    private fun code(d: LocalDate) = d.year * 10000 + d.monthValue * 100 + d.dayOfMonth

    private fun timed(
        start: LocalDateTime,
        minutes: Long,
        zone: ZoneId = ny,
        calendarId: Long = 1,
        title: String = "Meeting",
        repeating: Boolean = false,
    ): RecapOccurrence {
        val s = start.atZone(zone).toInstant().toEpochMilli()
        val e = s + minutes * 60_000
        return RecapOccurrence(
            startTs = s, endTs = e,
            startDay = code(start.toLocalDate()),
            endDay = code(java.time.Instant.ofEpochMilli(e).atZone(zone).toLocalDate()),
            isAllDay = false, calendarId = calendarId, title = title, isRepeating = repeating,
        )
    }

    /** An all-day row as stored: UTC midnight, UTC day code. */
    private fun allDay(date: LocalDate, calendarId: Long = 1, title: String = "Holiday"): RecapOccurrence {
        val s = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        return RecapOccurrence(
            startTs = s, endTs = s + 86_400_000, startDay = code(date), endDay = code(date),
            isAllDay = true, calendarId = calendarId, title = title, isRepeating = false,
        )
    }

    private fun build(
        occ: List<RecapOccurrence>,
        today: LocalDate = LocalDate.of(2026, 12, 1),
        zone: ZoneId = ny,
        since: LocalDate? = null,
    ) = YearRecapBuilder.build(occ, calendars, year = 2026, today = today, zone = zone, sinceDate = since)

    private fun at(m: Int, d: Int, h: Int, min: Int = 0) = LocalDateTime.of(2026, m, d, h, min)

    @Test
    fun `overlapping events count their shared time once`() {
        val r = build(listOf(timed(at(3, 2, 9), 60), timed(at(3, 2, 9, 30), 60)))
        assertEquals(90L, r.timedMinutes)
        assertEquals(2, r.eventCount)
    }

    @Test
    fun `a timed event crossing into next year counts only its part inside the year`() {
        val r = build(listOf(timed(LocalDateTime.of(2026, 12, 31, 23, 0), 120)))
        assertEquals(60L, r.timedMinutes)
    }

    @Test
    fun `all-day events count as events and add no hours`() {
        val r = build(listOf(allDay(LocalDate.of(2026, 3, 1)), timed(at(3, 2, 9), 30)))
        assertEquals(2, r.eventCount)
        assertEquals(1, r.timedEventCount)
        assertEquals(30L, r.timedMinutes)
    }

    @Test
    fun `all-day events land on their own date in zones west and east of UTC`() {
        for (zone in listOf(ny, tokyo)) {
            val r = build(
                listOf(
                    allDay(LocalDate.of(2026, 3, 1)),
                    allDay(LocalDate.of(2027, 1, 1)),
                    allDay(LocalDate.of(2025, 12, 31)),
                ),
                zone = zone,
            )
            assertEquals("zone $zone", 1, r.eventCount)
            assertEquals("zone $zone", 1, r.monthlyCounts[2])
            assertEquals("zone $zone", 0, r.monthlyCounts[1])
        }
    }

    @Test
    fun `events planned later in December are counted`() {
        val r = build(listOf(timed(at(12, 20, 10), 60)), today = LocalDate.of(2026, 12, 1))
        assertEquals(1, r.eventCount)
        assertEquals(1, r.monthlyCounts[11])
    }

    @Test
    fun `calendar shares add to 100 and show highest first`() {
        val r = build(listOf(timed(at(4, 1, 9), 90, calendarId = 1), timed(at(4, 1, 9), 30, calendarId = 2)))
        assertEquals(listOf(75, 25), r.calendarShares.map { it.percent })
        assertEquals("Work", r.calendarShares.first().name)
        assertEquals(1, r.calendarShares.first().color)
    }

    @Test
    fun `a calendar named like an account does not show its name`() {
        val email = mapOf(1L to RecapCalendar("me@example.test", 1, setOf("me@example.test")))
        val owner = mapOf(1L to RecapCalendar(" jane doe ", 1, setOf("me@example.test", "Jane Doe")))
        val plain = mapOf(1L to RecapCalendar("Work", 1, setOf("me@example.test", "Jane Doe")))
        val occ = listOf(timed(at(4, 1, 9), 60))
        fun shows(cals: Map<Long, RecapCalendar>) =
            YearRecapBuilder.build(occ, cals, 2026, LocalDate.of(2026, 12, 1), ny, null).calendarShares.first().showsName
        assertFalse(shows(email))
        assertFalse(shows(owner))
        assertTrue(shows(plain))
    }

    @Test
    fun `busiest month and day count events`() {
        val occ = listOf(
            timed(at(3, 17, 9), 30), timed(at(3, 17, 11), 30), timed(at(3, 17, 14), 30),
            timed(at(3, 2, 9), 30), timed(at(5, 4, 9), 30),
        )
        val r = build(occ)
        assertEquals(3, r.busiestMonth)
        assertEquals(LocalDate.of(2026, 3, 17), r.busiestDay?.date)
        assertEquals(3, r.busiestDay?.count)
    }

    @Test
    fun `repeats group by title ignoring case and spaces`() {
        val occ = List(6) { timed(at(2, it + 1, 7), 60, title = "Gym") } +
            List(4) { timed(at(3, it + 1, 7), 60, title = " gym ") } +
            List(3) { timed(at(4, it + 1, 7), 60, title = "Piano") } +
            List(2) { timed(at(5, it + 1, 7), 60, title = "  ") }
        val r = build(occ)
        assertEquals("Gym", r.topRepeats.first().title)
        assertEquals(10, r.topRepeats.first().count)
        assertEquals(listOf("Gym", "Piano"), r.topRepeats.map { it.title })
    }

    @Test
    fun `repeats keep only the top three`() {
        val occ = listOf("A" to 5, "B" to 4, "C" to 3, "D" to 2).flatMap { (t, n) ->
            List(n) { timed(at(6, it + 1, 8), 30, title = t) }
        }
        assertEquals(listOf("A", "B", "C"), build(occ).topRepeats.map { it.title })
    }

    @Test
    fun `free days stop at today in December`() {
        // 1 Jan to 1 Dec is 335 days; two of them are busy.
        val r = build(listOf(timed(at(1, 5, 9), 60), timed(at(6, 1, 9), 60), timed(at(12, 20, 9), 60)))
        assertEquals(333, r.freeDays)
    }

    @Test
    fun `free days cover the whole year in January`() {
        val r = build(listOf(timed(at(1, 5, 9), 60)), today = LocalDate.of(2027, 1, 10))
        assertEquals(364, r.freeDays)
        // The longest run is 6 January to 31 December.
        assertEquals(LocalDate.of(2026, 1, 6), r.longestFreeRun?.start)
        assertEquals(LocalDate.of(2026, 12, 31), r.longestFreeRun?.end)
    }

    @Test
    fun `a single free day is not a stretch`() {
        // 1 to 10 December, busy every day but the 4th and the 7th: no two free days in a row.
        val busy = (1..10).filter { it != 4 && it != 7 }.map { timed(at(12, it, 9), 60) }
        val r = build(busy, today = LocalDate.of(2026, 12, 10), since = LocalDate.of(2026, 12, 1))
        assertEquals(2, r.freeDays)
        assertNull(r.longestFreeRun)
    }

    @Test
    fun `two free days in a row are a stretch`() {
        val busy = (1..10).filter { it != 4 && it != 5 }.map { timed(at(12, it, 9), 60) }
        val r = build(busy, today = LocalDate.of(2026, 12, 10), since = LocalDate.of(2026, 12, 1))
        assertEquals(LocalDate.of(2026, 12, 4), r.longestFreeRun?.start)
        assertEquals(LocalDate.of(2026, 12, 5), r.longestFreeRun?.end)
    }

    @Test
    fun `pages follow the leave-out rules`() {
        // One calendar, events in two months, few repeats: top calendar, busiest month and
        // repeats are left out, and the Free spirit persona replaces the free days page.
        val thin = build(listOf(timed(at(1, 5, 9), 60), timed(at(2, 5, 9), 60)))
        assertEquals(Persona.FREE_SPIRIT, thin.persona.persona)
        assertEquals(listOf(RecapPage.COVER, RecapPage.HOURS, RecapPage.PERSONA, RecapPage.LAST), thin.pages)
        // Two calendars, three months, ten repeats of one title: every page except free days,
        // which the Free spirit persona replaces.
        val full = build(
            List(10) { timed(at(it + 1, 3, 9), 60, title = "Gym") } +
                timed(at(3, 4, 9), 60, calendarId = 2),
        )
        assertEquals(Persona.FREE_SPIRIT, full.persona.persona)
        assertEquals(
            listOf(
                RecapPage.COVER, RecapPage.HOURS, RecapPage.TOP_CALENDAR, RecapPage.BUSIEST_MONTH,
                RecapPage.PERSONA, RecapPage.REPEATS, RecapPage.LAST,
            ),
            full.pages,
        )
    }

    @Test
    fun `free days page shows when the persona is not free spirit`() {
        // A busy year: every weekday from January to November has two hours of meetings.
        var d = LocalDate.of(2026, 1, 1)
        val occ = mutableListOf<RecapOccurrence>()
        while (d.isBefore(LocalDate.of(2026, 12, 1))) {
            if (d.dayOfWeek.value <= 5) occ += timed(d.atTime(10, 0), 120, repeating = true)
            d = d.plusDays(1)
        }
        val r = build(occ)
        assertTrue(r.persona.persona != Persona.FREE_SPIRIT)
        assertTrue(RecapPage.FREE_DAYS in r.pages)
    }

    @Test
    fun `no timed events mark the hours page as event count only`() {
        val r = build(listOf(allDay(LocalDate.of(2026, 5, 1))))
        assertTrue(r.hoursEventCountOnly)
        assertEquals(0L, r.timedMinutes)
    }

    @Test
    fun `an empty year builds with steady and the four fixed pages`() {
        val r = build(emptyList())
        assertEquals(Persona.STEADY, r.persona.persona)
        assertEquals(listOf(RecapPage.COVER, RecapPage.HOURS, RecapPage.PERSONA, RecapPage.LAST), r.pages)
        assertTrue(r.hoursEventCountOnly)
        assertNull(r.busiestMonth)
    }

    @Test
    fun `since date passes through and starts the range`() {
        val since = LocalDate.of(2026, 6, 4)
        val r = build(listOf(timed(at(5, 1, 9), 60), timed(at(7, 1, 9), 60)), since = since)
        assertEquals(since, r.sinceDate)
        assertEquals(1, r.eventCount)
    }

    @Test
    fun `an evening that runs past midnight is a late day`() {
        // Ten evenings from 21:00 to 01:00 and nothing early: a night owl.
        val occ = List(10) { timed(at(3, it + 1, 21), 240) }
        val r = build(occ)
        assertEquals(Persona.NIGHT_OWL, r.persona.persona)
        assertEquals(10, r.persona.evidence)
    }

    @Test
    fun `a trip lasting days is not a late day`() {
        // Ten two-day timed trips from 10:00 to 10:00: no evenings, so no night owl.
        val trips = List(10) { timed(at(it + 1, 3, 10), 48 * 60) }
        val r = build(trips)
        assertTrue(r.persona.persona != Persona.NIGHT_OWL)
    }

    @Test
    fun `zero-length reminders make no early days`() {
        val reminders = List(20) { timed(at(4, it + 1, 7), 0) }
        val r = build(reminders + timed(at(4, 2, 10), 60))
        assertTrue(r.persona.persona != Persona.EARLY_BIRD)
    }

    @Test
    fun `a start in the small hours is a late night, not an early morning`() {
        val r = build(List(10) { timed(at(3, it + 2, 4, 30), 60) })
        assertEquals(Persona.NIGHT_OWL, r.persona.persona)
        assertEquals(10, r.persona.evidence)
    }

    @Test
    fun `an evening and the small hours after it make one late day`() {
        val evenings = List(10) { timed(at(3, it + 1, 21), 60) }
        val after = List(10) { timed(at(3, it + 2, 0, 30), 60) }
        val r = build(evenings + after)
        assertEquals(Persona.NIGHT_OWL, r.persona.persona)
        assertEquals(10, r.persona.evidence)
    }

    @Test
    fun `early mornings start at five`() {
        val atFive = build(List(10) { timed(at(3, it + 1, 5), 60) })
        assertEquals(Persona.EARLY_BIRD, atFive.persona.persona)
        assertEquals(10, atFive.persona.evidence)
        val justBefore = build(List(10) { timed(at(3, it + 1, 4, 59), 60) })
        assertEquals(Persona.NIGHT_OWL, justBefore.persona.persona)
    }

    @Test
    fun `the small hours of 1 January belong to the year before`() {
        // Nine late evenings, plus 1 January from 00:30 to 20:00, dated to 31 December 2025.
        val evenings = List(9) { timed(at(3, it + 1, 18), 120) }
        val r = build(evenings + timed(at(1, 1, 0, 30), 19 * 60 + 30))
        assertEquals(Persona.NIGHT_OWL, r.persona.persona)
        assertEquals(9, r.persona.evidence)
    }

    @Test
    fun `small hours planned for tomorrow add no late day today`() {
        val evenings = List(9) { timed(at(3, it + 1, 18), 120) }
        val r = build(evenings + timed(at(12, 2, 1), 60), today = LocalDate.of(2026, 12, 1))
        assertEquals(Persona.NIGHT_OWL, r.persona.persona)
        assertEquals(9, r.persona.evidence)
    }

    @Test
    fun `a trip lasting days that ends in the evening is not a late day`() {
        val trips = List(10) { timed(at(it + 1, 3, 10), 58 * 60) }
        val r = build(trips)
        assertTrue(r.persona.persona != Persona.NIGHT_OWL)
    }

    @Test
    fun `compared months leave out the month today is in`() {
        // Jan-Oct 10 events, Nov 30, Dec 40 planned: on 10 Dec the sprint is November's.
        val occ = (1..10).flatMap { m -> List(10) { timed(at(m, it + 1, 9), 30) } } +
            List(30) { timed(at(11, (it % 28) + 1, 9 + it / 28), 30) } +
            List(40) { timed(at(12, (it % 28) + 1, 9 + it / 28), 30) }
        val r = build(occ, today = LocalDate.of(2026, 12, 10))
        assertEquals(Persona.SPRINTER, r.persona.persona)
        assertEquals(11, r.persona.month)
        assertEquals(12, r.busiestMonth)
    }

    @Test
    fun `in January every month of the year is compared`() {
        val occ = (1..12).flatMap { m -> List(if (m == 12) 40 else 10) { timed(at(m, (it % 28) + 1, 9 + it / 28), 30) } }
        val r = build(occ, today = LocalDate.of(2027, 1, 10))
        assertEquals(Persona.SPRINTER, r.persona.persona)
        assertEquals(12, r.persona.month)
    }

    @Test
    fun `months before the since date are not compared`() {
        // A busy May before the since date can't make a sprint.
        val occ = List(60) { timed(at(5, (it % 28) + 1, 9 + it / 28), 30) } +
            (7..11).flatMap { m -> List(10) { timed(at(m, it + 1, 9), 30) } }
        val r = build(occ, today = LocalDate.of(2026, 12, 1), since = LocalDate.of(2026, 6, 4))
        assertTrue(r.persona.persona != Persona.SPRINTER)
    }

    @Test
    fun `the recap built in December includes planned days and one built in January does not`() {
        val occ = listOf(timed(at(3, 2, 9), 30))
        assertTrue(build(occ, today = LocalDate.of(2026, 12, 1)).includesPlannedDays)
        assertFalse(build(occ, today = LocalDate.of(2027, 1, 10)).includesPlannedDays)
    }

    @Test
    fun `launch facts count timed events and their days`() {
        val r = build(listOf(timed(at(3, 2, 9), 30), timed(at(3, 2, 11), 30), timed(at(3, 3, 9), 30), allDay(LocalDate.of(2026, 3, 4))))
        assertEquals(3, r.timedEventCount)
        assertEquals(2, r.distinctTimedDays)
    }
}
