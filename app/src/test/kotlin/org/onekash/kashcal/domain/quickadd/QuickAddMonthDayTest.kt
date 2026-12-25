package org.onekash.kashcal.domain.quickadd

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale

/** Tests a day of the month named after a monthly phrase ("every month on the 1st"). */
class QuickAddMonthDayTest {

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

    private val jan1 = LocalDate.of(2027, 1, 1)

    private fun check(input: String, date: LocalDate, rrule: String) {
        val result = parse(input)
        assertEquals("title of: $input", "Rent", result.title)
        assertEquals("date of: $input", date, result.startDate)
        assertEquals("rule of: $input", rrule, result.rrule)
    }

    @Test
    fun `every month on the 1st repeats on the 1st`() {
        check("Rent every month on the 1st", jan1, "FREQ=MONTHLY;BYMONTHDAY=1")
        check("Rent every month on 1st", jan1, "FREQ=MONTHLY;BYMONTHDAY=1")
        check("Rent monthly on the 1st", jan1, "FREQ=MONTHLY;BYMONTHDAY=1")
        check("Rent once a month on the 1st", jan1, "FREQ=MONTHLY;BYMONTHDAY=1")
    }

    @Test
    fun `a day still to come this month starts the series this month`() {
        check("Rent every month on the 28th", LocalDate.of(2026, 12, 28), "FREQ=MONTHLY;BYMONTHDAY=28")
    }

    @Test
    fun `the interval is kept`() {
        check("Rent every other month on the 1st", jan1, "FREQ=MONTHLY;INTERVAL=2;BYMONTHDAY=1")
        check("Rent every 3 months on the 1st", jan1, "FREQ=MONTHLY;INTERVAL=3;BYMONTHDAY=1")
    }

    @Test
    fun `a time and an end after the day are still read`() {
        val timed = parse("Rent every month on the 1st at 9am")
        assertEquals("Rent", timed.title)
        assertEquals(jan1, timed.startDate)
        assertEquals(LocalTime.of(9, 0), timed.startTime)
        assertEquals("FREQ=MONTHLY;BYMONTHDAY=1", timed.rrule)
        check("Rent every month on the 1st for 5 times", jan1, "FREQ=MONTHLY;BYMONTHDAY=1;COUNT=5")
    }

    private fun checkPlain(input: String, title: String, date: LocalDate = reference.toLocalDate()) {
        val result = parse(input)
        assertEquals("title of: $input", title, result.title)
        assertEquals("date of: $input", date, result.startDate)
        assertEquals("rule of: $input", "FREQ=MONTHLY", result.rrule)
    }

    @Test
    fun `an ordinal that names a place stays in the title`() {
        checkPlain("Book club every month on the 2nd floor", "Book club on the 2nd floor")
        checkPlain("Fire drill monthly on the 4th floor", "Fire drill on the 4th floor")
        checkPlain("Walk every month on 5th Ave", "Walk on 5th Ave")
        checkPlain("Monthly on 5th Ave walk", "5th Ave walk")
        checkPlain("Dinner monthly on 3rd street", "Dinner on 3rd street")
    }

    @Test
    fun `two days of the month keep the plain monthly rule`() {
        checkPlain("Payday monthly on the 1st and 15th", "Payday on the 1st and 15th")
        checkPlain("Payday monthly on the 1st and the 15th", "Payday on the 1st and the 15th")
        checkPlain("Payday monthly on the 1st or 2nd", "Payday on the 1st or 2nd")
        checkPlain("Payday monthly on the 1st to 3rd", "Payday on the 1st to 3rd")
        checkPlain("Every month on the 1st and the 15th payday", "1st and the 15th payday")
        val timed = parse("Payday monthly on the 1st at 9am and the 15th at 9am")
        assertEquals("FREQ=MONTHLY", timed.rrule)
        assertEquals(reference.toLocalDate(), timed.startDate)
    }

    @Test
    fun `an ordinal of something else keeps the plain monthly rule`() {
        checkPlain("Rent every month on the 1st monday", "Rent on the 1st", LocalDate.of(2026, 12, 28))
        checkPlain("Brunch every month on the 1st weekend", "Brunch on the 1st", LocalDate.of(2026, 12, 26))
        checkPlain("Payroll every month on the 1st business day", "Payroll on the 1st business day")
        checkPlain("Rent every month on the 1st of march", "Rent", LocalDate.of(2027, 3, 1))
        checkPlain("Rent every month on the 32nd", "Rent on the 32nd")
        checkPlain("Rent every month", "Rent")
    }

    @Test
    fun `what can follow the day leaves it the day of the month`() {
        val tails = listOf(
            "9am", "9 am", "at 9am", "9-10am", "from 9 to 10am", "noon", "in the morning", "half past 9",
            "quarter past 9", "quarter to 9", "for 2 hours", "until june", "5 times", "all day",
        )
        for (tail in tails) {
            val result = parse("Rent every month on the 1st $tail")
            assertEquals(tail, "Rent", result.title)
            assertEquals(tail, jan1, result.startDate)
            assertEquals(tail, "FREQ=MONTHLY;BYMONTHDAY=1", result.rrule!!.split(";").take(2).joinToString(";"))
        }
        // A length without a start time stays in the title.
        assertEquals("FREQ=MONTHLY;BYMONTHDAY=1", parse("Rent every month on the 1st 90min").rrule)
    }

    @Test
    fun `a day after a weekly phrase is not a day of the month`() {
        assertEquals("FREQ=WEEKLY", parse("Rent every week on the 1st").rrule)
    }
}
