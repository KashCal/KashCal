package org.onekash.kashcal.data.contacts

import android.content.res.Resources
import android.icu.text.MessageFormat
import org.onekash.kashcal.R
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.util.DateTimeUtils
import java.time.LocalDate
import java.time.MonthDay
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * A birthday or anniversary date parsed from a contact.
 *
 * @param month 1-12
 * @param day 1-31
 * @param year the event year, or null when the contact has none or it is outside the range
 *   [ContactEventUtils.parseContactDate] keeps
 */
data class ContactEventDate(
    val month: Int,
    val day: Int,
    val year: Int?
)

/** Result of [BaseContactEventRepository.syncEvents]. */
sealed class ContactEventSyncResult {
    data class Success(val added: Int, val updated: Int, val deleted: Int) : ContactEventSyncResult()
    data class Error(val message: String) : ContactEventSyncResult()
}

/**
 * Parses contact dates, computes contact event start times, formats their titles and stores
 * the event year in the description.
 */
object ContactEventUtils {

    // Prefix of the event year in the description. It stays "birthYear:" because stored
    // birthday events carry it; anniversaries share it.
    private const val EVENT_YEAR_PREFIX = "birthYear:"

    private val EVENT_YEAR_RANGE = 1900..2100

    /** A leap year, to move a date without a year from Feb 28 to Feb 29. */
    private const val LEAP_REFERENCE_YEAR = 2000

    private val ISO = Regex("""(\d{4})[-/](\d{1,2})[-/](\d{1,2})""")
    private val US = Regex("""(\d{1,2})[-/](\d{1,2})[-/](\d{4})""")
    private val COMPACT = Regex("""(\d{4})(\d{2})(\d{2})""")
    private val YEARLESS_COMPACT = Regex("""--(\d{2})(\d{2})""")

    // hh[:]mm[[:]ss[.fff]] then Z, an offset (+hh[:mm], -hh[:mm]) or nothing.
    private val TIME = Regex("""(\d{2}):?(\d{2})(?::?(\d{2})(?:[.,]\d{1,9})?)?(Z|[+-]\d{2}(?::?\d{2})?)?""")

    /**
     * Parses a Contacts Provider date string, or returns null if it's unparseable or invalid. It
     * never throws, so one contact's value can't stop a sync.
     *
     * Accepts:
     * - `--MM-DD` and `--MMDD` (no year, RFC 6350 section 4.3.1)
     * - `YYYY-MM-DD`, `YYYY/MM/DD` and `YYYYMMDD`
     * - `MM/DD/YYYY` or `MM-DD-YYYY`; a day-first date is read as month-first, and rejected
     *   when its day is over 12
     * - any of those followed by `T` and a time, with `Z`, an offset or no zone. With `Z`, a UTC
     *   hour of 12 or later means the next day: some sync sources store a birthday as UTC
     *   midnight of a zone east of UTC. An offset or no zone keeps the date as written.
     *
     * A date with a year must be a calendar date in that year; one without a year only needs a
     * day in 1-31. A year outside [EVENT_YEAR_RANGE] is dropped and the month and day kept, since
     * some sources store a date without a year under a placeholder year such as 1604 (#395).
     */
    fun parseContactDate(dateString: String?): ContactEventDate? {
        if (dateString.isNullOrBlank()) return null
        val value = dateString.trim().uppercase(Locale.ROOT)
        val t = value.indexOf('T')
        val date = parseDate(if (t >= 0) value.substring(0, t) else value) ?: return null
        if (t < 0) return date.toEventDate()
        val time = TIME.matchEntire(value.substring(t + 1)) ?: return null
        val hour = time.groupValues[1].toInt()
        val minute = time.groupValues[2].toInt()
        val second = time.groupValues[3].ifEmpty { "0" }.toInt()
        if (hour > 23 || minute > 59 || second > 60) return null
        val isNextDay = time.groupValues[4] == "Z" && hour >= 12
        return (if (isNextDay) date.plusOneDay() else date).toEventDate()
    }

    /** A date before the placeholder-year rule, with [year] as written. */
    private data class RawDate(val month: Int, val day: Int, val year: Int?) {
        fun toEventDate() = ContactEventDate(month, day, year?.takeIf { it in EVENT_YEAR_RANGE })

        /**
         * Returns the next day. A date without a year moves within a leap year; one that isn't a
         * date even there (`--02-30`) stays as written.
         */
        fun plusOneDay(): RawDate {
            val y = year ?: LEAP_REFERENCE_YEAR
            if (!isCalendarDate(y, month, day)) return this
            val next = LocalDate.of(y, month, day).plusDays(1)
            return RawDate(next.monthValue, next.dayOfMonth, if (year != null) next.year else null)
        }
    }

    private fun parseDate(s: String): RawDate? {
        if (s.startsWith("--")) {
            val (month, day) = YEARLESS_COMPACT.matchEntire(s)?.destructured?.toList()
                ?: s.substring(2).split("-").takeIf { it.size == 2 }
                ?: return null
            val m = month.toIntOrNull() ?: return null
            val d = day.toIntOrNull() ?: return null
            return if (isValidMonthDay(m, d)) RawDate(m, d, null) else null
        }
        val (year, month, day) = (ISO.matchEntire(s) ?: COMPACT.matchEntire(s))?.destructured?.toList()
            ?: US.matchEntire(s)?.destructured?.let { (month, day, year) -> listOf(year, month, day) }
            ?: return null
        val date = RawDate(month.toInt(), day.toInt(), year.toInt())
        return if (isCalendarDate(year.toInt(), date.month, date.day)) date else null
    }

    /**
     * Returns the occurrence's year minus [eventYear]. The year is read in UTC because contact
     * events are all-day, stored at UTC midnight: west of UTC, January 1 is still the old year in
     * the device zone.
     */
    fun calculateYearsSince(eventYear: Int, occurrenceTs: Long): Int {
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        calendar.timeInMillis = occurrenceTs
        val occurrenceYear = calendar.get(Calendar.YEAR)
        return occurrenceYear - eventYear
    }

    /** Returns [n] with its English ordinal suffix, such as 1st, 12th or 23rd. */
    fun formatOrdinal(n: Int): String {
        return when {
            n % 100 in 11..13 -> "${n}th"
            n % 10 == 1 -> "${n}st"
            n % 10 == 2 -> "${n}nd"
            n % 10 == 3 -> "${n}rd"
            else -> "${n}th"
        }
    }

    /**
     * Returns [n] as an ordinal in the language of [resources], from the ICU pattern
     * `contact_ordinal`; a plain number where the titles hold the ordinal marker themselves.
     *
     * The plural rules must be those of the text's language. On a phone set to a language the app
     * lacks the text is English, so the rules are too; otherwise 21 could read "21th".
     */
    fun formatOrdinal(n: Int, resources: Resources): String {
        val pattern = resources.getString(R.string.contact_ordinal)
        val isEnglishText = pattern == resources.getString(R.string.contact_ordinal_english)
        val locale = if (isEnglishText) Locale.ENGLISH else resources.configuration.locales[0]
        return MessageFormat(pattern, locale).format(arrayOf<Any>(n))
    }

    /**
     * Returns a title like "John Smith's 30th Birthday", or "John Smith's Birthday" when
     * [birthYear] is null or the age isn't 1-149. The overload without [Resources] uses
     * hardcoded English.
     */
    fun formatBirthdayTitle(displayName: String, birthYear: Int?, occurrenceTs: Long): String {
        return if (birthYear != null) {
            val age = calculateYearsSince(birthYear, occurrenceTs)
            if (age > 0 && age < 150) {
                "$displayName's ${formatOrdinal(age)} Birthday"
            } else {
                "$displayName's Birthday"
            }
        } else {
            "$displayName's Birthday"
        }
    }

    fun formatBirthdayTitle(displayName: String, birthYear: Int?, occurrenceTs: Long, resources: Resources): String {
        return if (birthYear != null) {
            val age = calculateYearsSince(birthYear, occurrenceTs)
            if (age > 0 && age < 150) {
                resources.getString(R.string.contact_birthday_with_age, displayName, formatOrdinal(age, resources))
            } else {
                resources.getString(R.string.contact_birthday, displayName)
            }
        } else {
            resources.getString(R.string.contact_birthday, displayName)
        }
    }

    /**
     * Returns a title like "Alice's 10th Anniversary", or "Alice's Anniversary" when
     * [anniversaryYear] is null or the count isn't 1-149. The overload without [Resources]
     * uses hardcoded English.
     */
    fun formatAnniversaryTitle(displayName: String, anniversaryYear: Int?, occurrenceTs: Long): String {
        return if (anniversaryYear != null) {
            val years = calculateYearsSince(anniversaryYear, occurrenceTs)
            if (years > 0 && years < 150) {
                "$displayName's ${formatOrdinal(years)} Anniversary"
            } else {
                "$displayName's Anniversary"
            }
        } else {
            "$displayName's Anniversary"
        }
    }

    fun formatAnniversaryTitle(displayName: String, anniversaryYear: Int?, occurrenceTs: Long, resources: Resources): String {
        return if (anniversaryYear != null) {
            val years = calculateYearsSince(anniversaryYear, occurrenceTs)
            if (years > 0 && years < 150) {
                resources.getString(R.string.contact_anniversary_with_age, displayName, formatOrdinal(years, resources))
            } else {
                resources.getString(R.string.contact_anniversary, displayName)
            }
        } else {
            resources.getString(R.string.contact_anniversary, displayName)
        }
    }

    /** Returns the description holding [eventYear], or null when the year is unknown. */
    fun encodeEventYear(eventYear: Int?): String? {
        return eventYear?.let { "$EVENT_YEAR_PREFIX$it" }
    }

    /** Returns the year [encodeEventYear] stored in [description], or null if none. */
    fun decodeEventYear(description: String?): Int? {
        if (description == null) return null
        val prefix = EVENT_YEAR_PREFIX
        val index = description.indexOf(prefix)
        if (index == -1) return null

        val start = index + prefix.length
        val end = description.indexOfAny(charArrayOf('\n', ' ', '\t'), start).takeIf { it != -1 } ?: description.length
        return description.substring(start, end).toIntOrNull()
    }

    /** RRULE of a birthday or anniversary on any date but February 29 ([yearlyRuleFor]). */
    const val YEARLY_RRULE = "FREQ=YEARLY;INTERVAL=1"

    /**
     * The last day of February, every year. A plain yearly rule skips the years without a
     * February 29, since a date that doesn't exist is ignored (RFC 5545 section 3.3.10).
     */
    private const val LEAP_DAY_RRULE = "FREQ=YEARLY;INTERVAL=1;BYMONTH=2;BYMONTHDAY=-1"

    /** Returns the RRULE of a contact event on [month] (1-12) and [day]. */
    fun yearlyRuleFor(month: Int, day: Int): String =
        if (month == 2 && day == 29) LEAP_DAY_RRULE else YEARLY_RRULE

    /**
     * Returns whether [event] is a contact event of February 29 whose occurrence at [occurrenceTs]
     * is on February 28, as in every year that isn't a leap year.
     */
    fun isLeapDayShownEarly(event: Event, occurrenceTs: Long): Boolean {
        if (!event.isContactEvent) return false
        val date = MonthDay.from(DateTimeUtils.eventTsToLocalDate(event.startTs, isAllDay = true))
        val shown = MonthDay.from(DateTimeUtils.eventTsToLocalDate(occurrenceTs, isAllDay = true))
        return date == MonthDay.of(2, 29) && shown == MonthDay.of(2, 28)
    }

    /**
     * Returns the notes to show for [event], or null for none: a contact event's description only
     * stores its year ([encodeEventYear]).
     */
    fun visibleNotes(event: Event): String? =
        event.description.takeUnless { event.isContactEvent }

    /** Returns UTC midnight of the date, the start of an all-day event. [month] is 1-12. */
    fun getEventTimestamp(month: Int, day: Int, year: Int): Long {
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        calendar.clear()
        calendar.set(Calendar.YEAR, year)
        calendar.set(Calendar.MONTH, month - 1) // Calendar.MONTH is 0-based
        calendar.set(Calendar.DAY_OF_MONTH, day)
        calendar.set(Calendar.HOUR_OF_DAY, 0)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }

    /**
     * Returns the DTSTART (UTC midnight) of a contact event: the date in [eventYear] when known.
     *
     * With no year it uses last year, so the yearly rule still yields this year's
     * occurrence. Feb 29 with no year uses the latest leap year before this one, or
     * java.util.Calendar would silently roll it to March 1.
     */
    fun getStartTimestamp(month: Int, day: Int, eventYear: Int?): Long {
        val year = if (eventYear != null) {
            eventYear
        } else {
            val currentYear = Calendar.getInstance().get(Calendar.YEAR)
            if (month == 2 && day == 29) {
                var candidate = currentYear - 1
                while (!isLeapYear(candidate)) {
                    candidate--
                }
                candidate
            } else {
                currentYear - 1
            }
        }
        return getEventTimestamp(month, day, year)
    }

    /**
     * Returns UTC midnight of the date's next occurrence from today (all-day, RFC 5545).
     *
     * Today is judged in the device zone, so today's date still counts late in the day.
     */
    @Deprecated("Use getStartTimestamp() instead — getNextEventTimestamp sets DTSTART to next year for past-month dates, causing RRULE to skip the current year")
    fun getNextEventTimestamp(month: Int, day: Int): Long {
        val now = Calendar.getInstance()  // Local timezone for date comparison
        val currentYear = now.get(Calendar.YEAR)
        val currentMonth = now.get(Calendar.MONTH) + 1  // Calendar.MONTH is 0-based
        val currentDay = now.get(Calendar.DAY_OF_MONTH)

        val isDateTodayOrLater = when {
            month > currentMonth -> true
            month < currentMonth -> false
            else -> day >= currentDay  // Same month, compare days
        }

        return if (isDateTodayOrLater) {
            getEventTimestamp(month, day, currentYear)
        } else {
            getEventTimestamp(month, day, currentYear + 1)
        }
    }

    /**
     * Converts a reminder in minutes before the start (the CalendarContract convention) to
     * an ISO 8601 trigger duration.
     *
     * Positive minutes (before the start) give a negative trigger, negative minutes (after
     * the start) a positive one: 900 -> "-PT15H", -540 -> "PT9H", 0 -> "PT0M". It emits hours
     * and minutes, never days (`-P1D`), so all-day offsets are DST-stable exact durations.
     */
    fun minutesToIsoDuration(minutes: Int): String {
        if (minutes == 0) return "PT0M"
        val sign = if (minutes > 0) "-" else ""
        val abs = kotlin.math.abs(minutes)
        val hours = abs / 60
        val mins = abs % 60
        val body = when {
            hours == 0 -> "T${mins}M"
            mins == 0 -> "T${hours}H"
            else -> "T${hours}H${mins}M"
        }
        return "${sign}P$body"
    }

    private fun isValidMonthDay(month: Int, day: Int): Boolean {
        return month in 1..12 && day in 1..31
    }

    private fun isCalendarDate(year: Int, month: Int, day: Int): Boolean {
        if (month < 1 || month > 12) return false
        if (day < 1 || day > 31) return false

        val maxDays = when (month) {
            2 -> if (isLeapYear(year)) 29 else 28
            4, 6, 9, 11 -> 30
            else -> 31
        }
        return day <= maxDays
    }

    private fun isLeapYear(year: Int): Boolean {
        return (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)
    }
}
