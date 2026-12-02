package org.onekash.kashcal.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.onekash.kashcal.ui.model.MonthGrid
import java.time.LocalDate
import java.util.Calendar

class MonthWidgetSizingTest {
    @Test
    fun `resizing adds weeks progressively and expanding restores the whole month`() {
        val grid = MonthGrid.compute(2026, 4, Calendar.SUNDAY)
        val today = LocalDate.of(2026, 5, 31)
        for ((height, count) in listOf(80 to 1, 150 to 1, 180 to 1, 210 to 2, 240 to 3, 270 to 4, 300 to 5, 304 to 6)) {
            val weeks = visibleWeeks(grid, automaticMonthWidgetWeeks(height.toFloat()), today)
            assertEquals(count, weeks.size)
            assertTrue(weeks.flatten().any { it.position == MonthGrid.DayPosition.MonthDate && it.dayOfMonth == 31 })
        }
        assertEquals(6, automaticMonthWidgetWeeks(1000f))
        assertEquals(1, automaticMonthWidgetWeeks(0f))
    }

    @Test
    fun `a small reduction from default height removes a week for every month length`() {
        for (rows in 4..6) {
            assertEquals(rows, automaticMonthWidgetWeeks(304f, monthWeekCount = rows))
            assertEquals(rows - 1, automaticMonthWidgetWeeks(300f, monthWeekCount = rows))
            assertTrue(automaticMonthWidgetWeeks(270f, monthWeekCount = rows) < rows)
        }
    }

    @Test
    fun `small launcher allocations reach one week for every month length`() {
        for (rows in 4..6) {
            for (height in listOf(80f, 100f, 140f, 160f, 180f)) {
                assertEquals(1, automaticMonthWidgetWeeks(height, monthWeekCount = rows))
            }
        }
    }

    @Test
    fun `font scaling reduces week count while preserving title space`() {
        for (scale in listOf(1f, 1.3f, 1.5f, 2f)) {
            for (height in 150..600) {
                val count = automaticMonthWidgetWeeks(height.toFloat(), scale)
                assertTrue(count <= automaticMonthWidgetWeeks(height.toFloat()))
                if (count > 1) {
                    val cellHeight = monthWidgetGridHeightDp(height.toFloat(), scale) / count
                    assertTrue(maxEventRows(cellHeight, scale, count) >= 1)
                }
            }
        }
    }

    @Test
    fun `large short months never grow extra padding weeks`() {
        val grid = MonthGrid.compute(2026, 1, Calendar.SUNDAY)
        assertEquals(4, visibleWeeks(grid, automaticMonthWidgetWeeks(600f)).size)
    }
}
