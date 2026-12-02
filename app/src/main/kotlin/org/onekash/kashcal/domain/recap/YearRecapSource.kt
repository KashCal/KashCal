package org.onekash.kashcal.domain.recap

import java.time.LocalDate
import java.time.ZoneId

/** Loads the year recap and remembers which year the user has seen. */
interface YearRecapSource {

    /**
     * Returns the recap for [YearRecapGate.recapYearFor] of [today], or null outside the window.
     * A failure to read the year is thrown, so the caller can tell it from "no recap" and keep
     * what it shows.
     */
    suspend fun load(today: LocalDate, zone: ZoneId): YearRecap?

    /** Returns the latest recap year the user has closed, 0 for none. */
    suspend fun lastShownYear(): Int

    /** Records that the user closed the recap of [year]. */
    suspend fun markShown(year: Int)
}
