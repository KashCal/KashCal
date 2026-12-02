package org.onekash.kashcal.domain.recap

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class YearRecapGateTest {

    @Test
    fun `December days give that year`() {
        for (day in listOf(1, 15, 31)) {
            assertEquals(2026, YearRecapGate.recapYearFor(LocalDate.of(2026, 12, day)))
        }
    }

    @Test
    fun `January days give the year before`() {
        for (day in listOf(1, 15, 31)) {
            assertEquals(2026, YearRecapGate.recapYearFor(LocalDate.of(2027, 1, day)))
        }
    }

    @Test
    fun `days from February to November give no recap year`() {
        assertNull(YearRecapGate.recapYearFor(LocalDate.of(2026, 11, 30)))
        assertNull(YearRecapGate.recapYearFor(LocalDate.of(2027, 2, 1)))
        for (month in 2..11) {
            assertNull("month $month", YearRecapGate.recapYearFor(LocalDate.of(2026, month, 10)))
        }
    }

    @Test
    fun `launch threshold needs 50 timed events over 60 days`() {
        assertTrue(YearRecapGate.meetsLaunchThreshold(timedEvents = 50, distinctTimedDays = 60))
        assertTrue(YearRecapGate.meetsLaunchThreshold(timedEvents = 500, distinctTimedDays = 200))
        assertFalse(YearRecapGate.meetsLaunchThreshold(timedEvents = 49, distinctTimedDays = 60))
        assertFalse(YearRecapGate.meetsLaunchThreshold(timedEvents = 50, distinctTimedDays = 59))
    }

    @Test
    fun `launch sheet shows only when every condition holds`() {
        fun show(
            recapYear: Int? = 2026,
            lastShownYear: Int = 2025,
            plainLauncherOpen: Boolean = true,
            meetsThreshold: Boolean = true,
        ) = YearRecapGate.shouldShowAtLaunch(recapYear, lastShownYear, plainLauncherOpen, meetsThreshold)

        assertTrue(show())
        assertTrue(show(lastShownYear = 0))
        assertFalse(show(recapYear = null))
        assertFalse(show(lastShownYear = 2026))
        assertFalse(show(plainLauncherOpen = false))
        assertFalse(show(meetsThreshold = false))
    }

    @Test
    fun `drawer row needs a recap year and at least one event`() {
        assertTrue(YearRecapGate.drawerRowVisible(recapYear = 2026, eventCount = 1))
        assertFalse(YearRecapGate.drawerRowVisible(recapYear = 2026, eventCount = 0))
        assertFalse(YearRecapGate.drawerRowVisible(recapYear = null, eventCount = 300))
    }

    @Test
    fun `drawer row is new until the year is stored`() {
        assertTrue(YearRecapGate.isNew(recapYear = 2026, lastShownYear = 2025))
        assertTrue(YearRecapGate.isNew(recapYear = 2026, lastShownYear = 0))
        assertFalse(YearRecapGate.isNew(recapYear = 2026, lastShownYear = 2026))
    }

    @Test
    fun `only a launcher MAIN intent is a plain launcher open`() {
        val launcher = setOf(Intent.CATEGORY_LAUNCHER)
        assertTrue(YearRecapGate.isPlainLauncherOpen(Intent.ACTION_MAIN, launcher))
        // Widgets start the activity with no action; shortcuts use VIEW.
        assertFalse(YearRecapGate.isPlainLauncherOpen(null, emptySet()))
        assertFalse(YearRecapGate.isPlainLauncherOpen(Intent.ACTION_VIEW, emptySet()))
        assertFalse(YearRecapGate.isPlainLauncherOpen("org.onekash.kashcal.OPEN_REMINDER", emptySet()))
        assertFalse(YearRecapGate.isPlainLauncherOpen(Intent.ACTION_MAIN, emptySet()))
        assertFalse(YearRecapGate.isPlainLauncherOpen(Intent.ACTION_MAIN, null))
    }

    @Test
    fun `sheet is drawn only when open and nothing else holds the screen`() {
        fun visible(
            open: Boolean = true,
            onboarding: Boolean = false,
            whatsNew: Boolean = false,
            locked: Boolean = false,
        ) = YearRecapGate.sheetVisible(open, onboarding, whatsNew, locked)

        assertTrue(visible())
        assertFalse(visible(open = false))
        assertFalse(visible(onboarding = true))
        assertFalse(visible(whatsNew = true))
        assertFalse(visible(locked = true))
    }
}
