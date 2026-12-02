package org.onekash.kashcal.domain.recap

import java.time.LocalDate

/** A page of the year recap story, in story order. */
enum class RecapPage { COVER, HOURS, TOP_CALENDAR, BUSIEST_MONTH, PERSONA, REPEATS, FREE_DAYS, LAST }

/**
 * One calendar's part of the year's timed minutes.
 *
 * @param percent share of the per-calendar minutes, so the shares add to about 100.
 * @param showsName false when the name looks like an account (an email, or the account's own
 *   name), so neither the story nor the share image prints it.
 */
data class CalendarShare(
    val calendarId: Long,
    val name: String,
    val color: Int,
    val minutes: Long,
    val percent: Int,
    val showsName: Boolean,
)

/** A title and how many times it was on the calendar. */
data class RepeatCount(val title: String, val count: Int)

/** The date with the most events and their number. */
data class BusiestDay(val date: LocalDate, val count: Int)

/** The longest run of free days, both ends included. */
data class FreeRun(val start: LocalDate, val end: LocalDate) {
    val days: Int get() = (end.toEpochDay() - start.toEpochDay() + 1).toInt()
}

/**
 * Everything the year recap shows for one year, built by [YearRecapBuilder].
 *
 * @param sinceDate the first day counted when the phone keeps less than the year, else null.
 * @param timedMinutes timed minutes with overlaps counted once.
 * @param monthlyCounts events per month, January first.
 * @param busiestMonth 1 to 12, or null with no events.
 * @param longestFreeRun the longest run of two or more free days in a row, or null.
 * @param hoursEventCountOnly no timed events, so the hours page shows the event count only.
 * @param includesPlannedDays built during the recap year itself, so the counts include events
 *   already planned for the rest of December.
 */
data class YearRecap(
    val year: Int,
    val sinceDate: LocalDate?,
    val timedMinutes: Long,
    val eventCount: Int,
    val timedEventCount: Int,
    val distinctTimedDays: Int,
    val calendarShares: List<CalendarShare>,
    val monthlyCounts: List<Int>,
    val busiestMonth: Int?,
    val busiestDay: BusiestDay?,
    val persona: PersonaResult,
    val topRepeats: List<RepeatCount>,
    val freeDays: Int,
    val longestFreeRun: FreeRun?,
    val pages: List<RecapPage>,
    val hoursEventCountOnly: Boolean,
    val includesPlannedDays: Boolean = false,
)
