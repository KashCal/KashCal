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
        for ((height, count) in listOf(40 to 1, 100 to 1, 180 to 1, 200 to 2, 270 to 2, 300 to 3, 400 to 4, 500 to 5, 600 to 6)) {
            val weeks = visibleWeeks(grid, automaticMonthWidgetWeeks(height.toFloat()), today)
            assertEquals(count, weeks.size)
            assertTrue(weeks.flatten().any { it.position == MonthGrid.DayPosition.MonthDate && it.dayOfMonth == 31 })
        }
        assertEquals(6, automaticMonthWidgetWeeks(1000f))
        assertEquals(1, automaticMonthWidgetWeeks(0f))
    }

    @Test
    fun `two week band remains reachable across launcher grid steps`() {
        for (cellHeight in listOf(60, 70, 80, 90, 100, 110, 120)) {
            for (monthRows in 4..6) {
                val counts = (1..6).map { cells ->
                    automaticMonthWidgetWeeks((cells * cellHeight - 16).toFloat(), monthWeekCount = monthRows)
                }
                assertTrue("Missing one week for cell height $cellHeight", 1 in counts)
                assertTrue("Missing two weeks for cell height $cellHeight", 2 in counts)
            }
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
