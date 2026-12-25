package org.onekash.kashcal.domain.quickadd

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale

/** Tests when a number pair such as "5.5" or "1/2" is a date and when it is title text. */
class QuickAddNumberPairTest {

    // Wednesday December 23, 2026, 17:00
    private val reference = LocalDateTime.of(2026, 12, 23, 17, 0)

    private lateinit var originalLocale: Locale

    @Before
    fun pinLocaleToUS() {
        originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun restoreLocale() = Locale.setDefault(originalLocale)

    private fun parse(input: String) = QuickAddParser.parse(input, reference)

    private fun check(input: String, title: String, date: LocalDate) {
        val result = parse(input)
        assertEquals("date of: $input", date, result.startDate)
        assertEquals("title of: $input", title, result.title)
    }

    private val tomorrow = LocalDate.of(2026, 12, 24)

    @Test
    fun `a decimal stays in the title when a day word names the date`() {
        check("Run 5.5 km tomorrow", "Run 5.5 km", tomorrow)
        check("Release 2.5 planning tomorrow", "Release 2.5 planning", tomorrow)
        check("Tomorrow 5.5 km run", "5.5 km run", tomorrow)
        check("Run 5.5 km today", "Run 5.5 km", LocalDate.of(2026, 12, 23))
        check("Ran 5.5 km yesterday", "Ran 5.5 km", LocalDate.of(2026, 12, 22))
        check("Run 5.5 km tonight", "Run 5.5 km", LocalDate.of(2026, 12, 23))
    }

    @Test
    fun `a time after the day word is still read`() {
        val result = parse("Run 5.5 km tomorrow 7am")
        assertEquals("Run 5.5 km", result.title)
        assertEquals(tomorrow, result.startDate)
        assertEquals(LocalTime.of(7, 0), result.startTime)
    }

    @Test
    fun `a number date that agrees with the day named is the date`() {
        check("Dentist 1/15 friday", "Dentist", LocalDate.of(2027, 1, 15))
        check("Dentist friday at the clinic 1/15", "Dentist", LocalDate.of(2027, 1, 15))
        check("Party tomorrow 12/24", "Party", tomorrow)
        check("Trip this weekend 12/27", "Trip", LocalDate.of(2026, 12, 27))
    }

    @Test
    fun `a number date next to a weekday wins even when the weekday is wrong`() {
        check("Dentist tue 1/15", "Dentist", LocalDate.of(2027, 1, 15))
        check("Gym every mon and wed 1/6", "Gym", LocalDate.of(2027, 1, 6))
    }

    @Test
    fun `a number date in text that mentions a weekend is the date`() {
        check("Weekend trip 1/15", "trip", LocalDate.of(2027, 1, 15))
        check("Ski weekend 2/13", "Ski", LocalDate.of(2027, 2, 13))
        check("Weekend planning 1/13", "planning", LocalDate.of(2027, 1, 13))
        check("Party next weekend 1/9", "Party", LocalDate.of(2027, 1, 9))
        check("Cabin this weekend 12/25", "Cabin", LocalDate.of(2026, 12, 25))
        assertEquals(LocalDate.of(2027, 1, 14), parse("Weekend trip 1/14 - 1/17").startDate)
    }

    @Test
    fun `a start date typed after a repeating phrase is the start`() {
        fun startOf(input: String) = parse(input).startDate
        assertEquals(LocalDate.of(2027, 2, 15), startOf("Rent 15th of every month starting 2/15"))
        assertEquals(LocalDate.of(2027, 2, 1), startOf("Rent every 1st from 2/1"))
        assertEquals(LocalDate.of(2027, 1, 31), startOf("Pay card last day of the month starting 1/31"))
        assertEquals(LocalDate.of(2027, 1, 6), startOf("Gym every mon and wed starting 1/6"))
        assertEquals(LocalDate.of(2027, 1, 6), startOf("Every mon and wed starting 1/6 gym"))
    }

    @Test
    fun `a number date wins over a weekday or a month date in the title`() {
        check("Taco Tuesday party 1/15", "Taco party", LocalDate.of(2027, 1, 15))
        check("Dentist tue at 3pm 1/15", "Dentist", LocalDate.of(2027, 1, 15))
        assertEquals(LocalDate.of(2027, 1, 15), parse("Taco Tuesday party on 1/15 with Sam").startDate)
        assertEquals(LocalDate.of(2026, 12, 30), parse("Trip 12/30 to Jan 2").startDate)
    }

    @Test
    fun `a slash date wins over a day word in the title`() {
        check("USA Today interview 1/15", "USA interview", LocalDate.of(2027, 1, 15))
        assertEquals(LocalDate.of(2027, 2, 3), parse("Tonight Show tickets 2/3 7pm").startDate)
        assertEquals(LocalDate.of(2027, 1, 15), parse("Dentist moved from tomorrow to 1/15").startDate)
    }

    @Test
    fun `a full date wins over a day word`() {
        check("Review 1/15/2027 plan tomorrow", "Review plan", LocalDate.of(2027, 1, 15))
    }

    @Test
    fun `a number pair alone is the date`() {
        check("Dentist 1/15", "Dentist", LocalDate.of(2027, 1, 15))
    }
}
