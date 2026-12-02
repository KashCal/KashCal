package org.onekash.kashcal.domain.recap

import kotlinx.coroutines.CompletableDeferred
import java.time.LocalDate
import java.time.ZoneId

/** The shared [YearRecapSource] double: returns what it's given and records what it's told. */
class FakeYearRecapSource(
    var recap: YearRecap? = YearRecapFixtures.full(),
    var lastShown: Int = 0,
) : YearRecapSource {

    /** Recaps by year; [load] picks [recap] when its year isn't here. */
    val byYear = mutableMapOf<Int, YearRecap?>()
    val loadedDays = mutableListOf<LocalDate>()
    val marked = mutableListOf<Int>()

    /** When set, [load] waits for it, so a test can act while a load is in flight. */
    var gate: CompletableDeferred<Unit>? = null

    /** When set, [load] throws it after the gate, as a failed read of occurrences does. */
    var failure: Exception? = null

    override suspend fun load(today: LocalDate, zone: ZoneId): YearRecap? {
        loadedDays += today
        gate?.await()
        failure?.let { throw it }
        val year = YearRecapGate.recapYearFor(today) ?: return null
        return if (byYear.containsKey(year)) byYear[year] else recap
    }

    override suspend fun lastShownYear(): Int = lastShown

    override suspend fun markShown(year: Int) {
        marked += year
        lastShown = year
    }
}
