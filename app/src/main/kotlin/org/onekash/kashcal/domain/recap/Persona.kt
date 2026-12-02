package org.onekash.kashcal.domain.recap

import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The counts a year's persona is picked from. Day counts cover the recap's counted days only
 * ([YearRecapBuilder] decides which), and [comparedMonthCounts] holds only the full months the
 * builder compares, with their numbers in [comparedMonths].
 *
 * @param earlyDays days with an early start ([YearRecapBuilder.isEarlyStart]).
 * @param lateDays late evenings ([YearRecapBuilder.lateEvening]).
 * @param busyDays days with at least one timed minute.
 * @param weekendMinutes timed minutes on Saturdays and Sundays.
 * @param timedMinutes all timed minutes.
 * @param repeatingOccurrences occurrences that come from a repeating series.
 * @param occurrences all occurrences.
 * @param heavyDays days with [Persona.HEAVY_DAY_EVENTS] or more timed events.
 * @param freeDays counted days with no timed minute.
 * @param countedDays days the free-day share is taken over.
 * @param comparedMonthCounts event counts of the months Sprinter and Steady compare.
 * @param comparedMonths the month numbers (1 to 12) of [comparedMonthCounts], in the same order.
 */
data class YearFacts(
    val earlyDays: Int,
    val lateDays: Int,
    val busyDays: Int,
    val weekendMinutes: Long,
    val timedMinutes: Long,
    val repeatingOccurrences: Int,
    val occurrences: Int,
    val heavyDays: Int,
    val freeDays: Int,
    val countedDays: Int,
    val comparedMonthCounts: List<Int>,
    val comparedMonths: List<Int> = emptyList(),
)

/**
 * The persona picked for a year and the number its line shows.
 *
 * [evidence] per persona: early days, late days, weekend percent, repeating percent, heavy days,
 * free percent, the busiest month over the average in tenths (20 is twice), and for Steady the
 * largest month deviation in percent (0 when Steady is the fallback).
 *
 * @param month for Sprinter, the compared month the ratio was measured on (1 to 12).
 */
data class PersonaResult(val persona: Persona, val evidence: Int, val month: Int? = null)

/** The label a year gets, in the order that breaks ties (PersonaTest). */
enum class Persona {
    EARLY_BIRD,
    NIGHT_OWL,
    WEEKEND_WARRIOR,
    CREATURE_OF_HABIT,
    JUGGLER,
    FREE_SPIRIT,
    SPRINTER,
    STEADY;

    companion object {
        /** Where early starts end ([YearRecapBuilder.isEarlyStart]). */
        val EARLY_END: LocalTime = LocalTime.of(8, 0)

        /** The evening hour a late day runs past ([YearRecapBuilder.lateEvening]). */
        val LATE_END: LocalTime = LocalTime.of(19, 0)

        /** Where the small hours end and early starts begin ([YearRecapBuilder.lateEvening]). */
        val SMALL_HOURS_END: LocalTime = LocalTime.of(5, 0)

        /** Days with this many timed events or more are a Juggler's heavy days. */
        const val HEAVY_DAY_EVENTS = 5

        private const val EARLY_LATE_SHARE = 0.10
        private const val WEEKEND_SHARE = 0.35
        private const val REPEATING_SHARE = 0.60
        private const val HEAVY_DAY_SHARE = 0.15
        private const val FREE_DAY_SHARE = 0.40
        private const val SPRINT_RATIO = 1.6
        private const val STEADY_DEVIATION = 0.25

        /** Caps Steady's margin, so a perfectly flat year doesn't beat every other persona. */
        private const val STEADY_MARGIN_CAP = 3.0

        private const val MIN_COMPARED_MONTHS = 3

        /** Margins closer than this count as equal, so floating-point noise can't break a tie. */
        private const val TIE_EPSILON = 1e-9

        private data class Candidate(val result: PersonaResult, val margin: Double)

        /**
         * Picks the persona [facts] passes by the widest margin (its share over the threshold;
         * for Steady the threshold over its deviation, capped). Equal margins go to the enum
         * order, and a year that passes none gets Steady.
         */
        fun pick(facts: YearFacts): PersonaResult {
            var best: Candidate? = null
            for (candidate in candidates(facts)) {
                if (best == null || candidate.margin > best.margin + TIE_EPSILON) best = candidate
            }
            return best?.result ?: PersonaResult(STEADY, 0)
        }

        /** Returns each passing persona with its margin, in enum order. */
        private fun candidates(f: YearFacts): List<Candidate> = buildList {
            fun add(persona: Persona, margin: Double, evidence: Int, month: Int? = null) =
                add(Candidate(PersonaResult(persona, evidence, month), margin))

            if (f.busyDays > 0) {
                val early = f.earlyDays.toDouble() / f.busyDays
                if (f.earlyDays > f.lateDays && early >= EARLY_LATE_SHARE) {
                    add(EARLY_BIRD, early / EARLY_LATE_SHARE, f.earlyDays)
                }
                val late = f.lateDays.toDouble() / f.busyDays
                if (f.lateDays > f.earlyDays && late >= EARLY_LATE_SHARE) {
                    add(NIGHT_OWL, late / EARLY_LATE_SHARE, f.lateDays)
                }
            }
            if (f.timedMinutes > 0) {
                val weekend = f.weekendMinutes.toDouble() / f.timedMinutes
                if (weekend >= WEEKEND_SHARE) add(WEEKEND_WARRIOR, weekend / WEEKEND_SHARE, percent(weekend))
            }
            if (f.occurrences > 0) {
                val repeating = f.repeatingOccurrences.toDouble() / f.occurrences
                if (repeating >= REPEATING_SHARE) {
                    add(CREATURE_OF_HABIT, repeating / REPEATING_SHARE, percent(repeating))
                }
            }
            if (f.busyDays > 0) {
                val heavy = f.heavyDays.toDouble() / f.busyDays
                if (heavy >= HEAVY_DAY_SHARE) add(JUGGLER, heavy / HEAVY_DAY_SHARE, f.heavyDays)
            }
            // A year with no timed events at all is empty, not light.
            if (f.countedDays > 0 && f.busyDays > 0) {
                val free = f.freeDays.toDouble() / f.countedDays
                if (free >= FREE_DAY_SHARE) add(FREE_SPIRIT, free / FREE_DAY_SHARE, percent(free))
            }
            val months = f.comparedMonthCounts
            val average = months.average()
            // Counting only months with events keeps a two-event year from reading as a sprint.
            if (months.count { it > 0 } >= MIN_COMPARED_MONTHS && average > 0) {
                val busiest = months.indexOf(months.max())
                val ratio = months[busiest] / average
                if (ratio >= SPRINT_RATIO) {
                    add(SPRINTER, ratio / SPRINT_RATIO, (ratio * 10).roundToInt(), f.comparedMonths.getOrNull(busiest))
                }
                val deviation = months.maxOf { abs(it - average) } / average
                if (deviation <= STEADY_DEVIATION) {
                    // Double division: a deviation of 0 gives infinity, which the cap takes.
                    add(STEADY, min(STEADY_DEVIATION / deviation, STEADY_MARGIN_CAP), percent(deviation))
                }
            }
        }

        private fun percent(share: Double): Int = (share * 100).roundToInt()
    }
}
