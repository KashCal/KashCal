package org.onekash.kashcal.domain.recap

import org.junit.Assert.assertEquals
import org.junit.Test

class PersonaTest {

    /** A year in which no persona passes: every facet sits below its threshold. */
    private val plain = YearFacts(
        earlyDays = 5, lateDays = 5, busyDays = 100,
        weekendMinutes = 2_000, timedMinutes = 10_000,
        repeatingOccurrences = 40, occurrences = 100,
        heavyDays = 5, freeDays = 30, countedDays = 300,
        comparedMonthCounts = listOf(10, 20, 25, 15),
    )

    private fun pick(facts: YearFacts) = Persona.pick(facts)

    @Test
    fun `no persona passing falls back to Steady`() {
        assertEquals(Persona.STEADY, pick(plain).persona)
    }

    @Test
    fun `early bird passes at 10 percent of busy days with more early than late days`() {
        val r = pick(plain.copy(earlyDays = 10, lateDays = 3))
        assertEquals(Persona.EARLY_BIRD, r.persona)
        assertEquals(10, r.evidence)
        assertEquals(Persona.STEADY, pick(plain.copy(earlyDays = 9, lateDays = 3)).persona)
        // Equal early and late days: neither wins on that facet.
        assertEquals(Persona.STEADY, pick(plain.copy(earlyDays = 20, lateDays = 20)).persona)
    }

    @Test
    fun `night owl passes at 10 percent of busy days with more late than early days`() {
        val r = pick(plain.copy(earlyDays = 2, lateDays = 41))
        assertEquals(Persona.NIGHT_OWL, r.persona)
        assertEquals(41, r.evidence)
        assertEquals(Persona.STEADY, pick(plain.copy(earlyDays = 2, lateDays = 9)).persona)
    }

    @Test
    fun `weekend warrior passes at 35 percent of timed minutes on weekends`() {
        val r = pick(plain.copy(weekendMinutes = 3_800))
        assertEquals(Persona.WEEKEND_WARRIOR, r.persona)
        assertEquals(38, r.evidence)
        assertEquals(Persona.STEADY, pick(plain.copy(weekendMinutes = 3_400)).persona)
    }

    @Test
    fun `creature of habit passes at 60 percent repeating occurrences`() {
        val r = pick(plain.copy(repeatingOccurrences = 70))
        assertEquals(Persona.CREATURE_OF_HABIT, r.persona)
        assertEquals(70, r.evidence)
        assertEquals(Persona.STEADY, pick(plain.copy(repeatingOccurrences = 59)).persona)
    }

    @Test
    fun `juggler passes when heavy days are 15 percent of busy days`() {
        val r = pick(plain.copy(heavyDays = 16))
        assertEquals(Persona.JUGGLER, r.persona)
        assertEquals(16, r.evidence)
        assertEquals(Persona.STEADY, pick(plain.copy(heavyDays = 14)).persona)
    }

    @Test
    fun `free spirit passes at 40 percent free days`() {
        val r = pick(plain.copy(freeDays = 130))
        assertEquals(Persona.FREE_SPIRIT, r.persona)
        assertEquals(43, r.evidence)
        assertEquals(Persona.STEADY, pick(plain.copy(freeDays = 119)).persona)
    }

    @Test
    fun `sprinter passes when the busiest month is 1_6 times the average`() {
        // Average 20, busiest 40: twice the usual month.
        val r = pick(plain.copy(comparedMonthCounts = listOf(10, 10, 20, 40)))
        assertEquals(Persona.SPRINTER, r.persona)
        assertEquals(20, r.evidence)
        // Average 25, busiest 39: 1.56x, below the threshold.
        assertEquals(Persona.STEADY, pick(plain.copy(comparedMonthCounts = listOf(20, 20, 21, 39))).persona)
    }

    @Test
    fun `steady passes when every month is within 25 percent of the average`() {
        val r = pick(plain.copy(comparedMonthCounts = listOf(20, 22, 18, 20)))
        assertEquals(Persona.STEADY, r.persona)
        assertEquals(10, r.evidence)
    }

    @Test
    fun `fewer than three compared months pass neither sprinter nor steady`() {
        val facts = plain.copy(comparedMonthCounts = listOf(1, 40))
        assertEquals(Persona.STEADY, pick(facts).persona)
        assertEquals(0, pick(facts).evidence)
    }

    @Test
    fun `months without events do not count toward the three`() {
        // Two events in eleven months: January alone would look like a 5.5x sprint.
        val facts = plain.copy(comparedMonthCounts = listOf(1, 1) + List(9) { 0 })
        assertEquals(Persona.STEADY, pick(facts).persona)
        assertEquals(0, pick(facts).evidence)
    }

    @Test
    fun `widest margin wins`() {
        // Early bird margin 2.0 (20 percent), weekend margin about 1.14 (40 percent).
        val r = pick(plain.copy(earlyDays = 20, lateDays = 1, weekendMinutes = 4_000))
        assertEquals(Persona.EARLY_BIRD, r.persona)
        // Weekend margin 2.0 (70 percent) beats early bird at 1.5.
        val w = pick(plain.copy(earlyDays = 15, lateDays = 1, weekendMinutes = 7_000))
        assertEquals(Persona.WEEKEND_WARRIOR, w.persona)
    }

    @Test
    fun `equal margins go to the listed order`() {
        // Early bird 20 percent (margin 2.0) and juggler 30 percent (margin 2.0).
        val r = pick(plain.copy(earlyDays = 20, lateDays = 1, heavyDays = 30))
        assertEquals(Persona.EARLY_BIRD, r.persona)
    }

    @Test
    fun `steady at its cap ties with a margin of three and loses to the earlier persona`() {
        // Months all equal: Steady's margin is capped at 3. Early bird at 30 percent is margin 3.
        val facts = plain.copy(earlyDays = 30, lateDays = 1, comparedMonthCounts = listOf(20, 20, 20, 20))
        assertEquals(Persona.EARLY_BIRD, pick(facts).persona)
        // At the cap, Steady still beats an early bird just under margin 3.
        val strong = plain.copy(earlyDays = 29, lateDays = 1, comparedMonthCounts = listOf(20, 20, 20, 20))
        assertEquals(Persona.STEADY, pick(strong).persona)
    }

    @Test
    fun `all zero facts give steady with no division by zero`() {
        val zero = YearFacts(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, emptyList())
        val r = pick(zero)
        assertEquals(Persona.STEADY, r.persona)
        assertEquals(0, r.evidence)
    }
}
