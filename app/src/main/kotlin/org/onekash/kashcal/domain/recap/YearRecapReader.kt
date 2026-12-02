package org.onekash.kashcal.domain.recap

import kotlinx.coroutines.flow.first
import org.onekash.kashcal.data.preferences.KashCalDataStore
import org.onekash.kashcal.domain.insights.InsightsRepository
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Builds the year recap from the occurrences [InsightsRepository] returns (YearRecapReaderTest).
 */
@Singleton
class YearRecapReader @Inject constructor(
    private val insightsRepository: InsightsRepository,
    private val dataStore: KashCalDataStore,
) : YearRecapSource {

    override suspend fun load(today: LocalDate, zone: ZoneId): YearRecap? {
        val year = YearRecapGate.recapYearFor(today) ?: return null
        val since = sinceDateFor(year, today, dataStore.syncPastDays.first())
        val firstDay = since ?: LocalDate.of(year, 1, 1)
        val data = insightsRepository.getRecapOccurrences(
            startTs = firstDay.atStartOfDay(zone).toInstant().toEpochMilli(),
            endTs = LocalDate.of(year + 1, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli(),
            zone = zone,
        )
        return YearRecapBuilder.build(data.occurrences, data.calendars, year, today, zone, since)
    }

    override suspend fun lastShownYear(): Int = dataStore.getLastRecapYearShown()

    override suspend fun markShown(year: Int) {
        dataStore.setLastRecapYearShown(year)
    }

    companion object {
        /** Lookbacks this long or longer count as the whole year, in January too. */
        private const val FULL_YEAR_LOOKBACK_DAYS = 365

        /**
         * Returns the first day the phone keeps for [year], or null for the whole year. Only a
         * lookback under [FULL_YEAR_LOOKBACK_DAYS] starts the recap later: in January even the
         * default 365 days misses part of last January, and calling that a short year would
         * tell nearly everyone their history is cut.
         */
        fun sinceDateFor(year: Int, today: LocalDate, lookbackDays: Int): LocalDate? {
            if (lookbackDays >= FULL_YEAR_LOOKBACK_DAYS) return null
            val first = today.minusDays(lookbackDays.toLong())
            return if (first.isAfter(LocalDate.of(year, 1, 1))) first else null
        }
    }
}
