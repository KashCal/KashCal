package org.onekash.kashcal.data.contacts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.onekash.kashcal.data.db.entity.Event
import java.util.Calendar
import java.util.TimeZone

/**
 * Tests [ContactEventUtils]:
 * - parseContactDate: RFC 6350 no-year, ISO, slash and US forms, invalid dates, leap years,
 *   and a year outside 1900-2100 kept as month and day without a year; [DATE_FORMS] lists
 *   every form contact sources are known to write
 * - formatOrdinal: suffixes including teens, 21st-23rd and 111th-113th
 * - calculateYearsSince, and the titles built on it, in time zones either side of UTC
 * - formatBirthdayTitle and formatAnniversaryTitle: with and without a year, and the plain
 *   title for a count of 0 or 150 and above
 * - encodeEventYear and decodeEventYear: round trip, null, a year inside other text
 * - YEARLY_RRULE, getEventTimestamp (UTC midnight), getNextEventTimestamp, getStartTimestamp
 * - minutesToIsoDuration and the [ContactEventSyncResult] fields
 */
class ContactEventUtilsTest {

    // ---------------------------------------------------------------
    // parseContactDate
    // ---------------------------------------------------------------

    @Test
    fun `parseContactDate reads every known date form`() {
        val wrong = DATE_FORMS.mapNotNull { (input, expected) ->
            val actual = ContactEventUtils.parseContactDate(input)
            if (actual == expected) null else "'$input' -> $actual, expected $expected"
        }
        assertEquals("Forms that parse wrong:\n" + wrong.joinToString("\n"), emptyList<String>(), wrong)
    }

    @Test
    fun `parseContactDate returns null for malformed input`() {
        listOf(
            "1985-13-01T00:00Z", "1985-04-12T25:00Z", "1985-04-12T12:60Z", "T", "Z", "1985-04-12T",
            "1".repeat(40), "🎂🎂", "--", "--T12:00Z", "1985-04-12TZ", "1985-04-12T12:00+99:99x",
            "-1985-04-12", "9999999999-01-01",
        ).forEach { assertNull("'$it' should not parse", ContactEventUtils.parseContactDate(it)) }
    }

    @Test
    fun `parseContactDate keeps an impossible yearless date with an afternoon UTC time as written`() {
        // A yearless day is only checked against 1-31, so there is no real date to move forward.
        assertEquals(ContactEventDate(2, 30, null), ContactEventUtils.parseContactDate("--02-30T13:00Z"))
    }

    @Test
    fun `parseContactDate - null input returns null`() {
        assertNull(ContactEventUtils.parseContactDate(null))
    }

    @Test
    fun `parseContactDate - blank input returns null`() {
        assertNull(ContactEventUtils.parseContactDate("   "))
    }

    // ---------------------------------------------------------------
    // formatOrdinal
    // ---------------------------------------------------------------

    @Test
    fun `formatOrdinal - standard suffixes`() {
        assertEquals("1st", ContactEventUtils.formatOrdinal(1))
        assertEquals("2nd", ContactEventUtils.formatOrdinal(2))
        assertEquals("3rd", ContactEventUtils.formatOrdinal(3))
        assertEquals("4th", ContactEventUtils.formatOrdinal(4))
        assertEquals("10th", ContactEventUtils.formatOrdinal(10))
    }

    @Test
    fun `formatOrdinal - teen numbers are all th`() {
        assertEquals("11th", ContactEventUtils.formatOrdinal(11))
        assertEquals("12th", ContactEventUtils.formatOrdinal(12))
        assertEquals("13th", ContactEventUtils.formatOrdinal(13))
    }

    @Test
    fun `formatOrdinal - 21st 22nd 23rd`() {
        assertEquals("21st", ContactEventUtils.formatOrdinal(21))
        assertEquals("22nd", ContactEventUtils.formatOrdinal(22))
        assertEquals("23rd", ContactEventUtils.formatOrdinal(23))
    }

    @Test
    fun `formatOrdinal - 111th 112th 113th are teens`() {
        assertEquals("111th", ContactEventUtils.formatOrdinal(111))
        assertEquals("112th", ContactEventUtils.formatOrdinal(112))
        assertEquals("113th", ContactEventUtils.formatOrdinal(113))
    }

    // ---------------------------------------------------------------
    // calculateYearsSince
    // ---------------------------------------------------------------

    /** Runs [check] with each of these as the phone's time zone. */
    private fun inEachZone(check: (String) -> Unit) {
        val saved = TimeZone.getDefault()
        try {
            listOf("America/New_York", "America/Los_Angeles", "UTC", "Asia/Tokyo").forEach {
                TimeZone.setDefault(TimeZone.getTimeZone(it))
                check(it)
            }
        } finally {
            TimeZone.setDefault(saved)
        }
    }

    @Test
    fun `a January 1 date counts the year it falls in, in every time zone`() = inEachZone { zone ->
        val newYear = ContactEventUtils.getEventTimestamp(1, 1, 2027)
        assertEquals(zone, 37, ContactEventUtils.calculateYearsSince(1990, newYear))
        assertEquals(zone, "Ann's 37th Birthday", ContactEventUtils.formatBirthdayTitle("Ann", 1990, newYear))
        assertEquals(zone, "Ann's 37th Anniversary", ContactEventUtils.formatAnniversaryTitle("Ann", 1990, newYear))
    }

    @Test
    fun `a December 31 date counts the year it falls in, in every time zone`() = inEachZone { zone ->
        val yearEnd = ContactEventUtils.getEventTimestamp(12, 31, 2027)
        assertEquals(zone, 37, ContactEventUtils.calculateYearsSince(1990, yearEnd))
    }

    @Test
    fun `calculateYearsSince - simple subtraction`() {
        val cal = Calendar.getInstance(TimeZone.getDefault())
        cal.clear()
        cal.set(2025, Calendar.JULY, 4)
        val age = ContactEventUtils.calculateYearsSince(1990, cal.timeInMillis)
        assertEquals(35, age)
    }

    // ---------------------------------------------------------------
    // formatBirthdayTitle
    // ---------------------------------------------------------------

    @Test
    fun `formatBirthdayTitle - with birth year shows ordinal age`() {
        val cal = Calendar.getInstance(TimeZone.getDefault())
        cal.clear()
        cal.set(2020, Calendar.MARCH, 15)
        val title = ContactEventUtils.formatBirthdayTitle("Alice", 1990, cal.timeInMillis)
        assertEquals("Alice's 30th Birthday", title)
    }

    @Test
    fun `formatBirthdayTitle - without birth year shows plain title`() {
        val cal = Calendar.getInstance(TimeZone.getDefault())
        cal.clear()
        cal.set(2025, Calendar.JUNE, 1)
        val title = ContactEventUtils.formatBirthdayTitle("Bob", null, cal.timeInMillis)
        assertEquals("Bob's Birthday", title)
    }

    @Test
    fun `formatBirthdayTitle - age 0 falls back to plain title`() {
        val cal = Calendar.getInstance(TimeZone.getDefault())
        cal.clear()
        cal.set(2000, Calendar.JANUARY, 1)
        val title = ContactEventUtils.formatBirthdayTitle("Baby", 2000, cal.timeInMillis)
        assertEquals("Baby's Birthday", title)
    }

    @Test
    fun `formatBirthdayTitle - age 150 or above falls back to plain title`() {
        val cal = Calendar.getInstance(TimeZone.getDefault())
        cal.clear()
        cal.set(2025, Calendar.JANUARY, 1)
        val title = ContactEventUtils.formatBirthdayTitle("Ancient", 1850, cal.timeInMillis)
        assertEquals("Ancient's Birthday", title)
    }

    @Test
    fun `formatBirthdayTitle - age 149 is valid`() {
        val cal = Calendar.getInstance(TimeZone.getDefault())
        cal.clear()
        cal.set(2049, Calendar.JANUARY, 1)
        val title = ContactEventUtils.formatBirthdayTitle("Old", 1900, cal.timeInMillis)
        assertEquals("Old's 149th Birthday", title)
    }

    // ---------------------------------------------------------------
    // formatAnniversaryTitle
    // ---------------------------------------------------------------

    @Test
    fun `formatAnniversaryTitle with year shows ordinal`() {
        val cal = Calendar.getInstance(TimeZone.getDefault())
        cal.clear()
        cal.set(2026, Calendar.JUNE, 15)
        val title = ContactEventUtils.formatAnniversaryTitle("Alice", 2016, cal.timeInMillis)
        assertEquals("Alice's 10th Anniversary", title)
    }

    @Test
    fun `formatAnniversaryTitle without year shows plain`() {
        val cal = Calendar.getInstance(TimeZone.getDefault())
        cal.clear()
        cal.set(2026, Calendar.JUNE, 15)
        val title = ContactEventUtils.formatAnniversaryTitle("Alice", null, cal.timeInMillis)
        assertEquals("Alice's Anniversary", title)
    }

    @Test
    fun `formatAnniversaryTitle year 0 or 150+ falls back to plain`() {
        val cal = Calendar.getInstance(TimeZone.getDefault())
        cal.clear()
        cal.set(2026, Calendar.JANUARY, 1)

        // A count of 0: the occurrence's own year.
        val title0 = ContactEventUtils.formatAnniversaryTitle("Bob", 2026, cal.timeInMillis)
        assertEquals("Bob's Anniversary", title0)

        // A count of 150 or more.
        val titleOld = ContactEventUtils.formatAnniversaryTitle("Bob", 1850, cal.timeInMillis)
        assertEquals("Bob's Anniversary", titleOld)
    }

    // ---------------------------------------------------------------
    // encodeEventYear / decodeEventYear
    // ---------------------------------------------------------------

    @Test
    fun `encodeEventYear - encodes year with prefix`() {
        assertEquals("birthYear:1990", ContactEventUtils.encodeEventYear(1990))
    }

    @Test
    fun `encodeEventYear - null returns null`() {
        assertNull(ContactEventUtils.encodeEventYear(null))
    }

    @Test
    fun `decodeEventYear - decodes from encoded string`() {
        assertEquals(1990, ContactEventUtils.decodeEventYear("birthYear:1990"))
    }

    @Test
    fun `decodeEventYear - null returns null`() {
        assertNull(ContactEventUtils.decodeEventYear(null))
    }

    @Test
    fun `decodeEventYear - string without prefix returns null`() {
        assertNull(ContactEventUtils.decodeEventYear("some random text"))
    }

    @Test
    fun `encodeEventYear and decodeEventYear round-trip`() {
        val year = 2005
        val encoded = ContactEventUtils.encodeEventYear(year)
        val decoded = ContactEventUtils.decodeEventYear(encoded)
        assertEquals(year, decoded)
    }

    @Test
    fun `decodeEventYear - extracts year from embedded text`() {
        val description = "Contact birthday\nbirthYear:1985\nSome other notes"
        assertEquals(1985, ContactEventUtils.decodeEventYear(description))
    }

    // ---------------------------------------------------------------
    // YEARLY_RRULE
    // ---------------------------------------------------------------

    @Test
    fun `YEARLY_RRULE - returns yearly rule`() {
        assertEquals("FREQ=YEARLY;INTERVAL=1", ContactEventUtils.YEARLY_RRULE)
    }

    // ---------------------------------------------------------------
    // getEventTimestamp
    // ---------------------------------------------------------------

    @Test
    fun `getEventTimestamp - returns UTC midnight`() {
        val ts = ContactEventUtils.getEventTimestamp(3, 15, 2025)

        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.timeInMillis = ts
        assertEquals(2025, cal.get(Calendar.YEAR))
        assertEquals(Calendar.MARCH, cal.get(Calendar.MONTH))
        assertEquals(15, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(0, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
        assertEquals(0, cal.get(Calendar.SECOND))
        assertEquals(0, cal.get(Calendar.MILLISECOND))
    }

    // ---------------------------------------------------------------
    // getNextEventTimestamp
    // ---------------------------------------------------------------

    @Test
    fun `getNextEventTimestamp - past month returns next year`() {
        // Assumes Jan 10 has passed this year; the test fails if run Jan 1-10.
        val ts = ContactEventUtils.getNextEventTimestamp(1, 10)

        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.timeInMillis = ts

        val now = Calendar.getInstance()
        val expectedYear = now.get(Calendar.YEAR) + 1

        assertEquals(expectedYear, cal.get(Calendar.YEAR))
        assertEquals(Calendar.JANUARY, cal.get(Calendar.MONTH))
        assertEquals(10, cal.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `getNextEventTimestamp - future month returns current year`() {
        // Assumes Dec 25 is still ahead; the test fails if run Dec 26-31.
        val ts = ContactEventUtils.getNextEventTimestamp(12, 25)

        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.timeInMillis = ts

        val now = Calendar.getInstance()
        val expectedYear = now.get(Calendar.YEAR)

        assertEquals(expectedYear, cal.get(Calendar.YEAR))
        assertEquals(Calendar.DECEMBER, cal.get(Calendar.MONTH))
        assertEquals(25, cal.get(Calendar.DAY_OF_MONTH))
    }

    // ---------------------------------------------------------------
    // getStartTimestamp
    // ---------------------------------------------------------------

    @Test
    fun `getStartTimestamp - known year returns that year UTC midnight`() {
        val ts = ContactEventUtils.getStartTimestamp(7, 4, 1990)

        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.timeInMillis = ts
        assertEquals(1990, cal.get(Calendar.YEAR))
        assertEquals(Calendar.JULY, cal.get(Calendar.MONTH))
        assertEquals(4, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(0, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
    }

    @Test
    fun `getStartTimestamp - null year returns currentYear minus 1`() {
        val ts = ContactEventUtils.getStartTimestamp(6, 15, null)

        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.timeInMillis = ts
        val expectedYear = Calendar.getInstance().get(Calendar.YEAR) - 1
        assertEquals(expectedYear, cal.get(Calendar.YEAR))
        assertEquals(Calendar.JUNE, cal.get(Calendar.MONTH))
        assertEquals(15, cal.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `getStartTimestamp - known leap year Feb 29 returns correct date`() {
        val ts = ContactEventUtils.getStartTimestamp(2, 29, 1992)

        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.timeInMillis = ts
        assertEquals(1992, cal.get(Calendar.YEAR))
        assertEquals(Calendar.FEBRUARY, cal.get(Calendar.MONTH))
        assertEquals(29, cal.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `getStartTimestamp - null year Feb 29 uses nearest past leap year`() {
        val ts = ContactEventUtils.getStartTimestamp(2, 29, null)

        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.timeInMillis = ts
        val year = cal.get(Calendar.YEAR)
        assertTrue("Year $year must be a leap year", year % 4 == 0 && (year % 100 != 0 || year % 400 == 0))
        assertTrue("Year $year must be before current year", year < Calendar.getInstance().get(Calendar.YEAR))
        // Feb 29, not rolled to Mar 1.
        assertEquals(Calendar.FEBRUARY, cal.get(Calendar.MONTH))
        assertEquals(29, cal.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `getStartTimestamp - future month with known year still uses known year`() {
        // A known year is used as is, even for a month still ahead this year.
        val ts = ContactEventUtils.getStartTimestamp(12, 25, 1985)

        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.timeInMillis = ts
        assertEquals(1985, cal.get(Calendar.YEAR))
        assertEquals(Calendar.DECEMBER, cal.get(Calendar.MONTH))
        assertEquals(25, cal.get(Calendar.DAY_OF_MONTH))
    }

    // ---------------------------------------------------------------
    // minutesToIsoDuration
    // ---------------------------------------------------------------

    @Test
    fun `minutesToIsoDuration - zero returns PT0M`() {
        assertEquals("PT0M", ContactEventUtils.minutesToIsoDuration(0))
    }

    @Test
    fun `minutesToIsoDuration - positive minutes are before start (negative trigger)`() {
        assertEquals("-PT30M", ContactEventUtils.minutesToIsoDuration(30))
    }

    @Test
    fun `minutesToIsoDuration - exact hours`() {
        assertEquals("-PT2H", ContactEventUtils.minutesToIsoDuration(120))
    }

    @Test
    fun `minutesToIsoDuration - hours and minutes`() {
        assertEquals("-PT1H30M", ContactEventUtils.minutesToIsoDuration(90))
    }

    @Test
    fun `minutesToIsoDuration - chip values use hour-form (DST-stable, not period)`() {
        assertEquals("-PT15H", ContactEventUtils.minutesToIsoDuration(900))   // 1d chip
        assertEquals("-PT39H", ContactEventUtils.minutesToIsoDuration(2340))  // 2d chip
        assertEquals("-PT159H", ContactEventUtils.minutesToIsoDuration(9540)) // 1w chip
    }

    @Test
    fun `minutesToIsoDuration - legacy day-and-week values stay hour-form`() {
        assertEquals("-PT24H", ContactEventUtils.minutesToIsoDuration(1440))
        assertEquals("-PT26H", ContactEventUtils.minutesToIsoDuration(1560))
        assertEquals("-PT168H", ContactEventUtils.minutesToIsoDuration(10080))
    }

    @Test
    fun `minutesToIsoDuration - a custom days, hours and minutes value stays hour-form`() {
        // What the event form stores for the custom wheel's 5 days 1 hour 10 minutes; the form
        // parses this text back into minutes when the event is opened again.
        assertEquals("-PT121H10M", ContactEventUtils.minutesToIsoDuration(7270))
    }

    @Test
    fun `minutesToIsoDuration - negative minutes are after start (positive trigger)`() {
        // -540 (9 AM the day of, after midnight) must give PT9H, not collapse to PT0M.
        assertEquals("PT9H", ContactEventUtils.minutesToIsoDuration(-540))
        assertEquals("PT12H", ContactEventUtils.minutesToIsoDuration(-720))
        assertEquals("PT30M", ContactEventUtils.minutesToIsoDuration(-30))
    }

    // ---------------------------------------------------------------
    // ContactEventSyncResult
    // ---------------------------------------------------------------

    @Test
    fun `ContactEventSyncResult Success holds counts`() {
        val result = ContactEventSyncResult.Success(added = 3, updated = 1, deleted = 2)
        assertEquals(3, result.added)
        assertEquals(1, result.updated)
        assertEquals(2, result.deleted)
    }

    @Test
    fun `ContactEventSyncResult Error holds message`() {
        val result = ContactEventSyncResult.Error("test error")
        assertEquals("test error", result.message)
    }

    // ---------------------------------------------------------------
    // February 29 and the stored year
    // ---------------------------------------------------------------

    private fun event(startTs: Long, caldavUrl: String?) = Event(
        uid = "e@test", calendarId = 1, title = "Ann", description = "birthYear:1992",
        startTs = startTs, endTs = startTs, isAllDay = true, dtstamp = 0L, caldavUrl = caldavUrl,
    )

    @Test
    fun `only a February 29 contact event on February 28 is shown early, in every time zone`() = inEachZone { zone ->
        val leapDay = ContactEventUtils.getEventTimestamp(2, 29, 1992)
        val birthday = event(leapDay, "contact_birthday:ann:2-29")
        val feb28 = ContactEventUtils.getEventTimestamp(2, 28, 2027)

        assertTrue(zone, ContactEventUtils.isLeapDayShownEarly(birthday, feb28))
        assertFalse(zone, ContactEventUtils.isLeapDayShownEarly(birthday, ContactEventUtils.getEventTimestamp(2, 29, 2028)))
        assertFalse(zone, ContactEventUtils.isLeapDayShownEarly(event(leapDay, null), feb28))
        val bornFeb28 = event(ContactEventUtils.getEventTimestamp(2, 28, 1992), "contact_birthday:ann:2-28")
        assertFalse(zone, ContactEventUtils.isLeapDayShownEarly(bornFeb28, feb28))
    }

    @Test
    fun `visibleNotes hides a contact event's description and keeps any other`() {
        assertNull(ContactEventUtils.visibleNotes(event(0L, "contact_anniversary:ann:2-29")))
        assertEquals("birthYear:1992", ContactEventUtils.visibleNotes(event(0L, null)))
    }

    companion object {
        private fun d(month: Int, day: Int, year: Int? = null) = ContactEventDate(month, day, year)

        /** Input -> expected result; null means the row is skipped as unreadable. */
        val DATE_FORMS: List<Pair<String, ContactEventDate?>> = listOf(
            // ISO dates and yearless dates.
            "--03-15" to d(3, 15),
            "1990-07-04" to d(7, 4, 1990),
            "1985/12/25" to d(12, 25, 1985),
            "07/04/1990" to d(7, 4, 1990),
            "12-25-2000" to d(12, 25, 2000),
            "2000-02-29" to d(2, 29, 2000),
            "--02-29" to d(2, 29),
            "1985-04-12" to d(4, 12, 1985),
            " 1985-04-12" to d(4, 12, 1985),
            "--04-12" to d(4, 12),
            "2010-06-12" to d(6, 12, 2010),
            "--06-12" to d(6, 12),
            "1997-10-02" to d(10, 2, 1997),
            "1985-4-2" to d(4, 2, 1985),
            "11/25/1960" to d(11, 25, 1960),
            "12/04/1985" to d(12, 4, 1985),
            "04-12-1985" to d(4, 12, 1985),
            "1970-01-01" to d(1, 1, 1970),
            // Dated values must be calendar dates.
            "2001-02-29" to null,
            "2023-02-29" to null,
            "1985-02-29" to null,
            "1985-04-31" to null,
            "2000-04-31" to null,
            "2000-13-01" to null,
            "--13-05" to null,
            // Yearless values check only 1-31.
            "--02-30" to d(2, 30),
            // Years outside 1900..2100 are placeholders such as 1604 (#395): month and day kept.
            "1604-12-27" to d(12, 27),
            "1604-03-14" to d(3, 14),
            "1604-02-29" to d(2, 29),
            "0000-06-15" to d(6, 15),
            "1899-06-15" to d(6, 15),
            "2101-06-15" to d(6, 15),
            "4501-04-12" to d(4, 12),
            "12/27/1604" to d(12, 27),
            "1900-01-01" to d(1, 1, 1900),
            "1900-04-12" to d(4, 12, 1900),
            "2100-12-31" to d(12, 31, 2100),
            // A placeholder year still needs a real date: 1899 is not a leap year.
            "1899-02-29" to null,
            "1604-13-01" to null,
            "1604-04-31" to null,
            // Compact basic forms (RFC 6350 section 4.3.1), as some phones and vCard imports write.
            "19780310" to d(3, 10, 1978),
            "19850412" to d(4, 12, 1985),
            "19960415" to d(4, 15, 1996),
            "--0412" to d(4, 12),
            "--0229" to d(2, 29),
            "19900229" to null,
            "--1301" to null,
            // Date-times: with Z, a UTC hour of 12 or later is the next day; an explicit offset
            // or no zone keeps the date as written.
            "1985-04-12T08:00:00.000Z" to d(4, 12, 1985),
            "2013-11-06T00:00:00.000Z" to d(11, 6, 2013),
            "1964-05-07T00:00:00Z" to d(5, 7, 1964),
            "2001-04-14T22:00:00.000Z" to d(4, 15, 2001),
            "2010-06-12T11:59:00.000Z" to d(6, 12, 2010),
            "1990-12-31T23:00:00Z" to d(1, 1, 1991),
            "1987-09-27T08:30:00-06:00" to d(9, 27, 1987),
            "20010415T000000+0200" to d(4, 15, 2001),
            "19531015T231000Z" to d(10, 16, 1953),
            "1985-04-12T14:30" to d(4, 12, 1985),
            "--08-20T14:00:00.000Z" to d(8, 21),
            "--02-28T13:00:00Z" to d(2, 29),
            "1604-12-31T23:00:00Z" to d(1, 1),
            // Not dates.
            "circa 1800" to null,
            "627943569622" to null,
            "13/04/1985" to null,
            "12.04.1985" to null,
            "1985.04.12" to null,
            "85-04-12" to null,
            "04-12" to null,
            "0412" to null,
        )
    }
}
