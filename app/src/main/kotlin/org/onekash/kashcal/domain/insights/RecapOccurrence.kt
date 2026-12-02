package org.onekash.kashcal.domain.insights

/**
 * One occurrence counted by the year recap. [startDay] and [endDay] are YYYYMMDD codes: the UTC
 * date for an all-day row and the date in the phone's zone for a timed one, as
 * [org.onekash.kashcal.util.DateTimeUtils.occurrenceStartDay] gives them. [endDay] is the last
 * day the occurrence occupies.
 *
 * @param isRepeating the occurrence comes from a repeating series, an edited occurrence of one
 *   included.
 */
data class RecapOccurrence(
    val startTs: Long,
    val endTs: Long,
    val startDay: Int,
    val endDay: Int,
    val isAllDay: Boolean,
    val calendarId: Long,
    val title: String,
    val isRepeating: Boolean,
)

/**
 * A calendar the recap counts, with the names of its account. [accountNames] lets the recap avoid
 * printing a calendar that is named after its account, such as a primary calendar named with the
 * account's email.
 */
data class RecapCalendar(
    val name: String,
    val color: Int,
    val accountNames: Set<String>,
)

/** The year recap's occurrences and the calendars they belong to, keyed by calendar id. */
data class RecapOccurrences(
    val occurrences: List<RecapOccurrence>,
    val calendars: Map<Long, RecapCalendar>,
)
