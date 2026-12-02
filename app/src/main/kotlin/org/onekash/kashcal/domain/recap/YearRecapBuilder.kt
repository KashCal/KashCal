package org.onekash.kashcal.domain.recap

import org.onekash.kashcal.domain.insights.RecapCalendar
import org.onekash.kashcal.domain.insights.RecapOccurrence
import org.onekash.kashcal.domain.insights.generators.dayCodeToLocalDate
import org.onekash.kashcal.domain.insights.generators.localDateToDayCode
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Builds a [YearRecap] from one year's occurrences (YearRecapBuilderTest).
 *
 * The range runs from [build]'s sinceDate (or 1 January) to 31 December in the phone's zone.
 * All-day rows are placed by their stored UTC day codes, timed rows by time in the zone, so an
 * all-day event never slides into the day before west of UTC. Events planned later in December
 * count toward hours and events; free days stop at today, because days ahead with nothing planned
 * are not yet days to yourself.
 */
object YearRecapBuilder {

    private const val MIN_REPEATS_FOR_PAGE = 10
    private const val MIN_MONTHS_FOR_PAGE = 3
    private const val TOP_REPEATS = 3
    private const val MS_PER_MINUTE = 60_000L
    private const val MS_PER_DAY = 86_400_000L
    private const val MIN_FREE_RUN_DAYS = 2

    /** Returns true if [occ] starts from [Persona.SMALL_HOURS_END] up to [Persona.EARLY_END]. */
    internal fun isEarlyStart(occ: RecapOccurrence, zone: ZoneId): Boolean {
        val t = Instant.ofEpochMilli(occ.startTs).atZone(zone).toLocalTime()
        return !t.isBefore(Persona.SMALL_HOURS_END) && t.isBefore(Persona.EARLY_END)
    }

    /**
     * Returns the evening [occ] makes late, or null: a start before [Persona.SMALL_HOURS_END]
     * belongs to the evening before, an end past [Persona.LATE_END] or past midnight to the
     * start's own evening. An event lasting a day or more is a trip, never a late evening.
     */
    internal fun lateEvening(occ: RecapOccurrence, zone: ZoneId): LocalDate? {
        if (occ.endTs - occ.startTs >= MS_PER_DAY) return null
        val start = Instant.ofEpochMilli(occ.startTs).atZone(zone)
        val end = Instant.ofEpochMilli(occ.endTs).atZone(zone)
        val startDate = start.toLocalDate()
        return when {
            start.toLocalTime().isBefore(Persona.SMALL_HOURS_END) -> startDate.minusDays(1)
            end.toLocalDate().isAfter(startDate) -> startDate
            end.toLocalTime().isAfter(Persona.LATE_END) -> startDate
            else -> null
        }
    }

    /** An occurrence inside the range, with the date it counts on and its clamped time. */
    private class Counted(val occ: RecapOccurrence, val date: LocalDate, val start: Long, val end: Long)

    /**
     * Returns the recap of [year] as seen on [today].
     *
     * @param calendars name, color and account names per calendar id; an unknown id counts with
     *   no name.
     * @param sinceDate the first day the phone keeps, when that is after 1 January.
     */
    fun build(
        occurrences: List<RecapOccurrence>,
        calendars: Map<Long, RecapCalendar>,
        year: Int,
        today: LocalDate,
        zone: ZoneId,
        sinceDate: LocalDate?,
    ): YearRecap {
        val firstDay = sinceDate ?: LocalDate.of(year, 1, 1)
        val lastDay = LocalDate.of(year, 12, 31)
        val rangeStart = firstDay.atStartOfDay(zone).toInstant().toEpochMilli()
        val rangeEnd = lastDay.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val firstCode = localDateToDayCode(firstDay)
        val lastCode = localDateToDayCode(lastDay)
        fun dateOf(ts: Long) = Instant.ofEpochMilli(ts).atZone(zone).toLocalDate()

        val counted = occurrences.mapNotNull { o ->
            if (o.isAllDay) {
                if (o.endDay < firstCode || o.startDay > lastCode) null
                else Counted(o, dayCodeToLocalDate(max(o.startDay, firstCode)), 0, 0)
            } else {
                val inRange = if (o.endTs > o.startTs) {
                    o.endTs > rangeStart && o.startTs < rangeEnd
                } else {
                    o.startTs in rangeStart until rangeEnd
                }
                if (!inRange) {
                    null
                } else {
                    val start = max(o.startTs, rangeStart)
                    Counted(o, dateOf(start), start, min(o.endTs, rangeEnd))
                }
            }
        }
        val timed = counted.filter { !it.occ.isAllDay }

        // Milliseconds per local day, split at each midnight in the zone.
        val dayMs = HashMap<LocalDate, Long>()
        val calendarMs = LinkedHashMap<Long, Long>()
        for (c in timed) {
            if (c.end <= c.start) continue
            calendarMs[c.occ.calendarId] = (calendarMs[c.occ.calendarId] ?: 0L) + (c.end - c.start)
            var cursor = c.start
            while (cursor < c.end) {
                val day = dateOf(cursor)
                val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val segmentEnd = min(c.end, dayEnd)
                dayMs[day] = (dayMs[day] ?: 0L) + (segmentEnd - cursor)
                cursor = segmentEnd
            }
        }

        val cutoff = minOf(today, lastDay)
        val countedDayRange = if (cutoff.isBefore(firstDay)) emptyList() else
            (firstDay.toEpochDay()..cutoff.toEpochDay()).map(LocalDate::ofEpochDay)
        fun isCountedDay(d: LocalDate) = !d.isBefore(firstDay) && !d.isAfter(cutoff)
        val busyCounted = countedDayRange.count { (dayMs[it] ?: 0L) > 0 }
        val freeDays = countedDayRange.size - busyCounted

        val monthlyCounts = MutableList(12) { 0 }
        for (c in counted) monthlyCounts[c.date.monthValue - 1]++

        val shares = calendarShares(calendarMs, calendars)
        // Early, late and heavy days count only events with length starting on counted days, so a
        // zero-length reminder can't make an early day that busyDays (days with a timed minute)
        // doesn't hold. A late evening must be a counted day too: the small hours of 1 January
        // belong to the year before.
        val lengthy = timed.filter {
            it.occ.endTs > it.occ.startTs && it.occ.startTs >= rangeStart && isCountedDay(it.date)
        }
        // Full months only: none before sinceDate, and not the month today is in.
        val comparedMonths = (1..12).filter { m ->
            val monthStart = LocalDate.of(year, m, 1)
            !monthStart.isBefore(firstDay) && monthStart.plusMonths(1).isBefore(today.plusDays(1))
        }
        val persona = Persona.pick(
            YearFacts(
                earlyDays = lengthy.filter { isEarlyStart(it.occ, zone) }.map { it.date }.toSet().size,
                lateDays = lengthy.mapNotNull { lateEvening(it.occ, zone) }
                    .filter(::isCountedDay).toSet().size,
                busyDays = busyCounted,
                weekendMinutes = dayMs.filterKeys { it.dayOfWeek == DayOfWeek.SATURDAY || it.dayOfWeek == DayOfWeek.SUNDAY }
                    .values.sum() / MS_PER_MINUTE,
                timedMinutes = dayMs.values.sum() / MS_PER_MINUTE,
                repeatingOccurrences = counted.count { it.occ.isRepeating },
                occurrences = counted.size,
                heavyDays = lengthy.groupingBy { it.date }.eachCount()
                    .count { it.value >= Persona.HEAVY_DAY_EVENTS },
                freeDays = freeDays,
                countedDays = countedDayRange.size,
                comparedMonthCounts = comparedMonths.map { monthlyCounts[it - 1] },
                comparedMonths = comparedMonths,
            ),
        )

        val topRepeats = topRepeats(counted)
        val busiestMonth = if (counted.isEmpty()) null else monthlyCounts.indexOf(monthlyCounts.max()) + 1
        val busiestDay = counted.groupingBy { it.date }.eachCount().entries
            .sortedBy { it.key }.maxByOrNull { it.value }?.let { BusiestDay(it.key, it.value) }

        val pages = buildList {
            add(RecapPage.COVER)
            add(RecapPage.HOURS)
            if (shares.size >= 2) add(RecapPage.TOP_CALENDAR)
            if (monthlyCounts.count { it > 0 } >= MIN_MONTHS_FOR_PAGE) add(RecapPage.BUSIEST_MONTH)
            add(RecapPage.PERSONA)
            if ((topRepeats.firstOrNull()?.count ?: 0) >= MIN_REPEATS_FOR_PAGE) add(RecapPage.REPEATS)
            if (timed.isNotEmpty() && persona.persona != Persona.FREE_SPIRIT) add(RecapPage.FREE_DAYS)
            add(RecapPage.LAST)
        }

        return YearRecap(
            year = year,
            sinceDate = sinceDate,
            timedMinutes = mergedMs(timed) / MS_PER_MINUTE,
            eventCount = counted.size,
            timedEventCount = timed.size,
            distinctTimedDays = timed.map { it.date }.toSet().size,
            calendarShares = shares,
            monthlyCounts = monthlyCounts,
            busiestMonth = busiestMonth,
            busiestDay = busiestDay,
            persona = persona,
            topRepeats = topRepeats,
            freeDays = freeDays,
            longestFreeRun = longestFreeRun(countedDayRange) { (dayMs[it] ?: 0L) == 0L },
            pages = pages,
            hoursEventCountOnly = timed.isEmpty(),
            includesPlannedDays = today.year == year && today.isBefore(lastDay),
        )
    }

    /** Returns the time the occurrences cover, with overlapping parts counted once. */
    private fun mergedMs(timed: List<Counted>): Long {
        var total = 0L
        var runStart = Long.MIN_VALUE
        var runEnd = Long.MIN_VALUE
        for (c in timed.filter { it.end > it.start }.sortedBy { it.start }) {
            if (c.start > runEnd) {
                if (runEnd > runStart) total += runEnd - runStart
                runStart = c.start
                runEnd = c.end
            } else {
                runEnd = max(runEnd, c.end)
            }
        }
        if (runEnd > runStart) total += runEnd - runStart
        return total
    }

    private fun calendarShares(calendarMs: Map<Long, Long>, calendars: Map<Long, RecapCalendar>): List<CalendarShare> {
        val total = calendarMs.values.sum()
        if (total == 0L) return emptyList()
        return calendarMs.entries.sortedByDescending { it.value }.map { (id, ms) ->
            val calendar = calendars[id]
            val name = calendar?.name.orEmpty()
            CalendarShare(
                calendarId = id,
                name = name,
                color = calendar?.color ?: 0,
                minutes = ms / MS_PER_MINUTE,
                percent = (ms * 100.0 / total).roundToInt(),
                showsName = showsName(name, calendar?.accountNames.orEmpty()),
            )
        }
    }

    /** A name that is blank, an email or one of the account's names is not shown. */
    private fun showsName(name: String, accountNames: Set<String>): Boolean {
        val trimmed = name.trim()
        return trimmed.isNotEmpty() && '@' !in trimmed &&
            accountNames.none { it.trim().equals(trimmed, ignoreCase = true) }
    }

    /** Groups by title with case and surrounding spaces ignored, showing the most used spelling. */
    private fun topRepeats(counted: List<Counted>): List<RepeatCount> =
        counted.map { it.occ.title.trim() }
            .filter { it.isNotEmpty() }
            .groupBy { it.lowercase() }
            .values
            .map { spellings ->
                val shown = spellings.groupingBy { it }.eachCount().maxBy { it.value }.key
                RepeatCount(shown, spellings.size)
            }
            .sortedWith(compareByDescending<RepeatCount> { it.count }.thenBy { it.title })
            .take(TOP_REPEATS)

    /**
     * Returns the longest run of free [days], or null when no two free days are next to each
     * other: one free day between busy ones is not a stretch, and the free days page leaves the
     * line out rather than show a range that starts and ends on the same date.
     */
    private fun longestFreeRun(days: List<LocalDate>, isFree: (LocalDate) -> Boolean): FreeRun? {
        var best: FreeRun? = null
        var runStart: LocalDate? = null
        for (d in days) {
            if (isFree(d)) {
                val start = runStart ?: d
                runStart = start
                val run = FreeRun(start, d)
                if (best == null || run.days > best.days) best = run
            } else {
                runStart = null
            }
        }
        return best?.takeIf { it.days >= MIN_FREE_RUN_DAYS }
    }
}
