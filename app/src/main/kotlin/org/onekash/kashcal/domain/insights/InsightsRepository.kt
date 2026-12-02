package org.onekash.kashcal.domain.insights

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.onekash.kashcal.data.calendar_provider.CalendarProviderRepository
import org.onekash.kashcal.data.db.dao.CalendarsDao
import org.onekash.kashcal.data.db.dao.OccurrencesDao
import org.onekash.kashcal.data.preferences.KashCalDataStore
import org.onekash.kashcal.di.IoDispatcher
import org.onekash.kashcal.domain.insights.generators.localDateToDayCode
import org.onekash.kashcal.domain.mapper.availabilityIntToTransp
import org.onekash.kashcal.domain.model.AccountProvider
import org.onekash.kashcal.ui.model.localizedDisplayName
import org.onekash.kashcal.util.DateTimeUtils
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class InsightsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val occurrencesDao: OccurrencesDao,
    private val calendarsDao: CalendarsDao,
    private val calendarProviderRepository: CalendarProviderRepository,
    private val dataStore: KashCalDataStore,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {

    suspend fun getStatsWithOccurrences(
        period: AnalysisPeriod,
        now: Long
    ): Pair<PeriodStats, List<InsightOccurrence>> = withContext(ioDispatcher) {
        val firstDayPref = dataStore.getFirstDayOfWeek()
        val firstDay = DateTimeUtils.resolveFirstDayOfWeek(firstDayPref)
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()

        val (periodStart, periodEnd) = calculatePeriodBounds(period, today, firstDay, zone)
        val startTs = periodStart.atStartOfDay(zone).toInstant().toEpochMilli()
        val endTs = periodEnd.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        val (allOccurrences, calendarMap, roomCalendarIds) =
            loadOccurrencesForRange(startTs, endTs, periodStart, periodEnd, zone)

        val stats = computeStats(allOccurrences, calendarMap, periodStart, periodEnd, startTs, endTs, zone)
        stats to allOccurrences
    }

    /**
     * Returns merged Room and device-calendar occurrences for an arbitrary time range, without
     * the [AnalysisPeriod] week and month bounds (share-availability's next N days).
     *
     * Already filtered: [OccurrencesDao.getOccurrencesWithEventsForInsights] drops cancelled,
     * pending-delete and hidden-calendar rows, and the device side keeps only visible device
     * calendars and drops declined events unless they are set to show, so callers don't
     * refilter.
     *
     * The end is exclusive. The Room query's upper bound is inclusive, so it gets endTs - 1;
     * the device side takes day codes, derived in [zone] (the caller's zone, not the system
     * default).
     */
    suspend fun getOccurrencesForRange(
        startTs: Long,
        endTs: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<InsightOccurrence> = withContext(ioDispatcher) {
        if (endTs <= startTs) return@withContext emptyList()
        val startDate = Instant.ofEpochMilli(startTs).atZone(zone).toLocalDate()
        val endDate = Instant.ofEpochMilli(endTs - 1).atZone(zone).toLocalDate()
        val (allOccurrences, _, _) =
            loadOccurrencesForRange(startTs, endTs - 1, startDate, endDate, zone)
        allOccurrences
    }

    /**
     * Returns the year recap's occurrences in a time range (end exclusive), with title,
     * whether each comes from a repeating series, and each calendar's name, color and account
     * names (InsightsRepositoryRecapTest).
     *
     * Counts the same calendars as [getOccurrencesForRange] except ICS subscriptions and contact
     * birthdays, which would make a public holiday or a birthday the year's busiest day. Day
     * codes follow [DateTimeUtils.occurrenceStartDay]. The device query reaches one day past
     * each end, so an all-day row on 1 January or 31 December arrives in every zone; callers
     * filter by day code.
     */
    suspend fun getRecapOccurrences(startTs: Long, endTs: Long, zone: ZoneId): RecapOccurrences =
        withContext(ioDispatcher) {
            if (endTs <= startTs) return@withContext RecapOccurrences(emptyList(), emptyMap())
            val rows = occurrencesDao.getOccurrencesWithEventsForInsights(startTs, endTs - 1)
            val accounts = calendarsDao.getAccountsFor(rows.map { it.calendarId }.distinct())
                .associateBy { it.calendarId }
            val counted = rows.filter { row ->
                val provider = accounts[row.calendarId]?.provider
                provider != AccountProvider.ICS && provider != AccountProvider.CONTACTS
            }
            val roomOccurrences = counted.map { row ->
                val allDay = row.event.isAllDay
                RecapOccurrence(
                    startTs = row.startTs,
                    endTs = row.endTs,
                    startDay = DateTimeUtils.occurrenceStartDay(row.startTs, row.startDay, allDay, zone),
                    endDay = DateTimeUtils.occurrenceEndDay(row.startTs, row.endTs, row.endDay, allDay, zone),
                    isAllDay = allDay,
                    calendarId = row.calendarId,
                    title = row.event.title,
                    isRepeating = row.event.rrule != null || row.exceptionEventId != null ||
                        row.event.originalEventId != null,
                )
            }
            val calendars = buildCalendarMap(counted.map { it.calendarId }.distinct())
                .mapValues { (id, meta) ->
                    val account = accounts[id]
                    RecapCalendar(meta.first, meta.second, setOfNotNull(account?.email, account?.displayName))
                }.toMutableMap()

            val startDate = Instant.ofEpochMilli(startTs).atZone(zone).toLocalDate().minusDays(1)
            val endDate = Instant.ofEpochMilli(endTs - 1).atZone(zone).toLocalDate().plusDays(1)
            val device = queryDeviceRecap(localDateToDayCode(startDate), localDateToDayCode(endDate), zone)
            calendars.putAll(device.calendars)
            RecapOccurrences(roomOccurrences + device.occurrences, calendars)
        }

    private suspend fun queryDeviceRecap(startDayCode: Int, endDayCode: Int, zone: ZoneId): RecapOccurrences =
        try {
            val visibleIds = visibleDeviceCalendarIds()
            if (visibleIds.isEmpty()) {
                RecapOccurrences(emptyList(), emptyMap())
            } else {
                val instances = calendarProviderRepository.getInstancesForDayRange(
                    startDayCode, endDayCode, visibleIds, !dataStore.getShowDeclinedEvents()
                )
                val accountNames = calendarProviderRepository.getDeviceCalendars()
                    .associate { it.id to it.accountName }
                val calendars = mutableMapOf<Long, RecapCalendar>()
                val occurrences = instances.map { inst ->
                    // Negated like queryDeviceOccurrences, so ids can't collide with Room's.
                    val id = -inst.calendarId
                    calendars.getOrPut(id) {
                        RecapCalendar(
                            inst.calendarDisplayName,
                            inst.calendarColor,
                            setOfNotNull(accountNames[inst.calendarId]),
                        )
                    }
                    RecapOccurrence(
                        startTs = inst.startTs,
                        endTs = inst.endTs,
                        startDay = DateTimeUtils.occurrenceStartDay(inst.startTs, inst.startDay, inst.isAllDay, zone),
                        endDay = DateTimeUtils.occurrenceEndDay(inst.startTs, inst.endTs, inst.endDay, inst.isAllDay, zone),
                        isAllDay = inst.isAllDay,
                        calendarId = id,
                        title = inst.title,
                        isRepeating = inst.hasRrule || inst.originalId != null,
                    )
                }
                RecapOccurrences(occurrences, calendars)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Calendar permission revoked, year recap uses Room only", e)
            RecapOccurrences(emptyList(), emptyMap())
        }

    /** Device calendars the user enabled and didn't hide; none when the feature is off. */
    private suspend fun visibleDeviceCalendarIds(): Set<Long> {
        if (!dataStore.getDeviceCalendarsEnabled()) return emptySet()
        return dataStore.getEnabledDeviceCalendarIds() - dataStore.getHiddenDeviceCalendarIds()
    }

    private suspend fun loadOccurrencesForRange(
        startTs: Long,
        endTs: Long,
        rangeStart: LocalDate,
        rangeEnd: LocalDate,
        zone: ZoneId,
    ): Triple<List<InsightOccurrence>, Map<Long, Pair<String, Int>>, List<Long>> {
        val roomOccurrences = occurrencesDao.getOccurrencesWithEventsForInsights(startTs, endTs)
        // A timed row's stored day codes are in the device zone it was generated in; see
        // [DateTimeUtils.occurrenceStartDay].
        val roomOccs: List<InsightOccurrence> = roomOccurrences.map {
            val allDay = it.event.isAllDay
            SimpleOccurrence(
                it.startTs, it.endTs, allDay,
                DateTimeUtils.occurrenceStartDay(it.startTs, it.startDay, allDay, zone),
                DateTimeUtils.occurrenceEndDay(it.startTs, it.endTs, it.endDay, allDay, zone),
                it.calendarId,
                it.event.transp
            )
        }
        val startDayCode = localDateToDayCode(rangeStart)
        val endDayCode = localDateToDayCode(rangeEnd)
        val (deviceOccs, deviceCalendarMeta) = queryDeviceOccurrences(startDayCode, endDayCode)
        val allOccurrences = roomOccs + deviceOccs
        val roomCalIds = roomOccurrences.map { it.calendarId }.distinct()
        val calendarMap = buildCalendarMap(roomCalIds).toMutableMap()
        calendarMap.putAll(deviceCalendarMeta)
        return Triple(allOccurrences, calendarMap, roomCalIds)
    }

    suspend fun getDelta(
        currentPeriod: AnalysisPeriod,
        currentStats: PeriodStats,
        now: Long
    ): String? = withContext(ioDispatcher) {
        val previousPeriod = when (currentPeriod) {
            AnalysisPeriod.THIS_WEEK -> AnalysisPeriod.LAST_WEEK
            AnalysisPeriod.LAST_WEEK -> null
            AnalysisPeriod.THIS_MONTH -> null
        } ?: return@withContext null

        val (previousStats, _) = getStatsWithOccurrences(previousPeriod, now)
        if (previousStats.totalMinutes == 0L && currentStats.totalMinutes == 0L) return@withContext null

        val diffMinutes = currentStats.totalMinutes - previousStats.totalMinutes
        if (diffMinutes == 0L) return@withContext null

        val formatted = formatMinutesShort(kotlin.math.abs(diffMinutes))
        if (diffMinutes > 0) "+$formatted" else "-$formatted"
    }

    suspend fun classifyPeriod(period: AnalysisPeriod, now: Long): TemporalClass {
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val firstDayPref = dataStore.getFirstDayOfWeek()
        val firstDay = DateTimeUtils.resolveFirstDayOfWeek(firstDayPref)
        val (periodStart, periodEnd) = calculatePeriodBounds(period, today, firstDay, zone)

        return when {
            today.isBefore(periodStart) -> TemporalClass.FUTURE
            today.isAfter(periodEnd) -> TemporalClass.PAST
            else -> TemporalClass.IN_PROGRESS
        }
    }

    internal fun calculatePeriodBounds(
        period: AnalysisPeriod,
        today: LocalDate,
        firstDay: Int,
        zone: ZoneId
    ): Pair<LocalDate, LocalDate> {
        return when (period) {
            AnalysisPeriod.THIS_WEEK -> {
                val weekStart = getWeekStart(today, firstDay)
                weekStart to weekStart.plusDays(6)
            }
            AnalysisPeriod.LAST_WEEK -> {
                val thisWeekStart = getWeekStart(today, firstDay)
                val lastWeekStart = thisWeekStart.minusWeeks(1)
                lastWeekStart to lastWeekStart.plusDays(6)
            }
            AnalysisPeriod.THIS_MONTH -> {
                val monthStart = today.withDayOfMonth(1)
                val monthEnd = today.withDayOfMonth(today.lengthOfMonth())
                monthStart to monthEnd
            }
        }
    }

    private fun getWeekStart(date: LocalDate, firstDayCalConst: Int): LocalDate {
        val firstDow = when (firstDayCalConst) {
            Calendar.SUNDAY -> DayOfWeek.SUNDAY
            Calendar.MONDAY -> DayOfWeek.MONDAY
            Calendar.SATURDAY -> DayOfWeek.SATURDAY
            else -> DayOfWeek.MONDAY
        }
        var d = date
        while (d.dayOfWeek != firstDow) {
            d = d.minusDays(1)
        }
        return d
    }

    private suspend fun queryDeviceOccurrences(
        startDayCode: Int,
        endDayCode: Int
    ): Pair<List<SimpleOccurrence>, Map<Long, Pair<String, Int>>> {
        return try {
            val visibleIds = visibleDeviceCalendarIds()
            if (visibleIds.isEmpty()) return emptyList<SimpleOccurrence>() to emptyMap()

            val hideDeclined = !dataStore.getShowDeclinedEvents()
            val instances = calendarProviderRepository.getInstancesForDayRange(
                startDayCode, endDayCode, visibleIds, hideDeclined
            )

            val calMeta = mutableMapOf<Long, Pair<String, Int>>()
            val occs = instances.map { inst ->
                // Negated so device calendar IDs can't collide with Room's positive IDs.
                val deviceCalId = -inst.calendarId
                calMeta.putIfAbsent(deviceCalId, Pair(inst.calendarDisplayName, inst.calendarColor))
                SimpleOccurrence(
                    startTs = inst.startTs,
                    endTs = inst.endTs,
                    isAllDay = inst.isAllDay,
                    startDay = inst.startDay,
                    endDay = inst.endDay,
                    calendarId = deviceCalId,
                    transparency = availabilityIntToTransp(inst.availability)
                )
            }
            occs to calMeta
        } catch (e: SecurityException) {
            Log.w(TAG, "Calendar permission revoked, falling back to Room-only", e)
            emptyList<SimpleOccurrence>() to emptyMap()
        }
    }

    private suspend fun buildCalendarMap(calendarIds: List<Long>): Map<Long, Pair<String, Int>> {
        if (calendarIds.isEmpty()) return emptyMap()
        val calendars = calendarsDao.getByIds(calendarIds)
        return calendars.associate { cal ->
            cal.id to Pair(cal.localizedDisplayName(context.resources), cal.localColorOverride ?: cal.color)
        }
    }

    private fun computeStats(
        occurrences: List<InsightOccurrence>,
        calendarMap: Map<Long, Pair<String, Int>>,
        periodStart: LocalDate,
        periodEnd: LocalDate,
        periodStartTs: Long,
        periodEndTs: Long,
        zone: ZoneId
    ): PeriodStats {
        if (occurrences.isEmpty()) {
            return PeriodStats(
                totalMinutes = 0,
                allDayCount = 0,
                calendarBreakdown = emptyList(),
                dailyBreakdown = buildEmptyDailyBreakdown(periodStart, periodEnd),
                periodStart = periodStartTs,
                periodEnd = periodEndTs
            )
        }

        var totalMinutes = 0L
        var allDayCount = 0
        val calendarMinutes = mutableMapOf<Long, Long>()
        val dayMinutes = mutableMapOf<Int, Long>()
        val dayCalendarMinutes = mutableMapOf<Int, MutableMap<Long, Long>>()

        for (occ in occurrences) {
            if (occ.isAllDay) {
                allDayCount++
                continue
            }

            if (occ.startTs == occ.endTs) continue

            val clampedStart = maxOf(occ.startTs, periodStartTs)
            val clampedEnd = minOf(occ.endTs, periodEndTs)
            if (clampedStart >= clampedEnd) continue

            val occMinutes = apportionToDays(clampedStart, clampedEnd, zone)
            var occTotal = 0L

            for ((dayCode, mins) in occMinutes) {
                dayMinutes[dayCode] = (dayMinutes[dayCode] ?: 0L) + mins
                val perCalendar = dayCalendarMinutes.getOrPut(dayCode) { mutableMapOf() }
                perCalendar[occ.calendarId] = (perCalendar[occ.calendarId] ?: 0L) + mins
                occTotal += mins
            }

            totalMinutes += occTotal
            calendarMinutes[occ.calendarId] = (calendarMinutes[occ.calendarId] ?: 0L) + occTotal
        }

        val calendarBreakdown = calendarMinutes.map { (calId, mins) ->
            val (name, color) = calendarMap[calId] ?: Pair("Unknown", 0xFF888888.toInt())
            CalendarHours(calendarId = calId, calendarName = name, color = color, minutes = mins)
        }.sortedByDescending { it.minutes }

        val dailyBreakdown = buildDailyBreakdown(
            periodStart, periodEnd, dayMinutes, dayCalendarMinutes, calendarBreakdown
        )

        return PeriodStats(
            totalMinutes = totalMinutes,
            allDayCount = allDayCount,
            calendarBreakdown = calendarBreakdown,
            dailyBreakdown = dailyBreakdown,
            periodStart = periodStartTs,
            periodEnd = periodEndTs
        )
    }

    internal fun apportionToDays(startTs: Long, endTs: Long, zone: ZoneId): Map<Int, Long> {
        val result = mutableMapOf<Int, Long>()
        val startInstant = Instant.ofEpochMilli(startTs)
        val endInstant = Instant.ofEpochMilli(endTs)

        val startZoned = startInstant.atZone(zone)
        val endZoned = endInstant.atZone(zone)

        var currentDayStart = startZoned.toLocalDate()
        val lastDay = endZoned.toLocalDate()

        while (!currentDayStart.isAfter(lastDay)) {
            val dayStartMs = currentDayStart.atStartOfDay(zone).toInstant().toEpochMilli()
            val dayEndMs = currentDayStart.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

            val effectiveStart = maxOf(startTs, dayStartMs)
            val effectiveEnd = minOf(endTs, dayEndMs)

            if (effectiveEnd > effectiveStart) {
                val minutes = (effectiveEnd - effectiveStart) / 60_000L
                val dayCode = currentDayStart.year * 10000 + currentDayStart.monthValue * 100 + currentDayStart.dayOfMonth
                result[dayCode] = minutes
            }

            currentDayStart = currentDayStart.plusDays(1)
        }

        return result
    }

    private fun buildDailyBreakdown(
        periodStart: LocalDate,
        periodEnd: LocalDate,
        dayMinutes: Map<Int, Long>,
        dayCalendarMinutes: Map<Int, Map<Long, Long>> = emptyMap(),
        calendarBreakdown: List<CalendarHours> = emptyList()
    ): List<DayHours> {
        val result = mutableListOf<DayHours>()
        var date = periodStart
        while (!date.isAfter(periodEnd)) {
            val dayCode = date.year * 10000 + date.monthValue * 100 + date.dayOfMonth
            val perCalendar = dayCalendarMinutes[dayCode].orEmpty()
            val calendars = calendarBreakdown.mapNotNull { cal ->
                perCalendar[cal.calendarId]?.takeIf { it > 0 }?.let { cal.copy(minutes = it) }
            }
            result.add(
                DayHours(
                    dayCode = dayCode,
                    minutes = dayMinutes[dayCode] ?: 0L,
                    isInMonth = true,
                    calendars = calendars
                )
            )
            date = date.plusDays(1)
        }
        return result
    }

    private fun buildEmptyDailyBreakdown(
        periodStart: LocalDate,
        periodEnd: LocalDate
    ): List<DayHours> = buildDailyBreakdown(periodStart, periodEnd, emptyMap())

    companion object {
        private const val TAG = "InsightsRepository"

        fun formatMinutesShort(totalMinutes: Long): String {
            val hours = totalMinutes / 60
            val mins = totalMinutes % 60
            return when {
                hours == 0L -> "${mins}m"
                mins == 0L -> "${hours}h"
                else -> "${hours}h ${mins}m"
            }
        }
    }
}
