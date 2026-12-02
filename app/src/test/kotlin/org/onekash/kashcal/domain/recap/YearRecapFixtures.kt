package org.onekash.kashcal.domain.recap

import java.time.LocalDate

/** Sample recaps for the year recap's UI and ViewModel tests: the mockup's made-up year. */
object YearRecapFixtures {

    val allPages = listOf(
        RecapPage.COVER, RecapPage.HOURS, RecapPage.TOP_CALENDAR, RecapPage.BUSIEST_MONTH,
        RecapPage.PERSONA, RecapPage.REPEATS, RecapPage.FREE_DAYS, RecapPage.LAST,
    )

    /** 1,236 hours over 864 events, Work 41%, March busiest, an early bird, 97 free days. */
    fun full(year: Int = 2026) = YearRecap(
        year = year,
        sinceDate = null,
        timedMinutes = 1_236L * 60,
        eventCount = 864,
        timedEventCount = 800,
        distinctTimedDays = 268,
        calendarShares = listOf(
            CalendarShare(1, "Work", 0xFF4169E1.toInt(), 507L * 60, 41, showsName = true),
            CalendarShare(2, "Family", 0xFFFF69B4.toInt(), 334L * 60, 27, showsName = true),
            CalendarShare(3, "Personal", 0xFF20B2AA.toInt(), 235L * 60, 19, showsName = true),
            CalendarShare(4, "School", 0xFFBA55D3.toInt(), 160L * 60, 13, showsName = true),
        ),
        monthlyCounts = listOf(74, 81, 112, 77, 70, 69, 52, 38, 84, 79, 71, 57),
        busiestMonth = 3,
        busiestDay = BusiestDay(LocalDate.of(year, 3, 17), 9),
        persona = PersonaResult(Persona.EARLY_BIRD, 64),
        topRepeats = listOf(RepeatCount("Team standup", 212), RepeatCount("Swim practice", 94), RepeatCount("Piano lesson", 41)),
        freeDays = 97,
        longestFreeRun = FreeRun(LocalDate.of(year, 8, 3), LocalDate.of(year, 8, 11)),
        pages = allPages,
        hoursEventCountOnly = false,
    )
}
