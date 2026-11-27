package org.onekash.kashcal.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.LayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection as Direction
import kotlinx.collections.immutable.persistentMapOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.domain.planner.PlannerTestEvents
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The optional grid lines of [FullHeightMonthGrid], read from its pixels. At xhdpi a 0.5dp line
 * is exactly one pixel, so a line pixel is the line's own colour.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(manifest = Config.NONE, sdk = [34], qualifiers = "w360dp-h720dp-xhdpi")
class FullHeightMonthGridLinesTest {

    @get:Rule
    val rule = createComposeRule()

    private val outlineVariant = lightColorScheme().outlineVariant

    private val thursday = LocalDate.of(2026, 10, 22)

    /** Shows October 2026 filling the screen. */
    private fun show(gridLines: Boolean, zoom: Float = 1f, rtl: Boolean = false) {
        rule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.LayoutDirection(if (rtl) Direction.Rtl else Direction.Ltr)
            ) {
                MaterialTheme {
                    Column(Modifier.fillMaxSize()) {
                        FullHeightMonthGrid(
                            year = 2026,
                            month = Calendar.OCTOBER,
                            selectedDate = 0L,
                            monthEventsMap = persistentMapOf(),
                            onDayTap = { _, _ -> },
                            firstDayOfWeekPref = Calendar.SUNDAY,
                            showWeekNumbers = false,
                            showEventEmojis = false,
                            nowMs = 0L,
                            todayDayCode = 0,
                            zoom = zoom,
                            showGridLines = gridLines,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun cell(date: LocalDate): Rect =
        rule.onNodeWithTag("month_cell_${PlannerTestEvents.dayCode(date)}").fetchSemanticsNode().boundsInRoot

    private fun capture() = rule.onRoot().captureToImage().toPixelMap()

    private fun near(a: Color, b: Color) =
        abs(a.red - b.red) < 0.02f && abs(a.green - b.green) < 0.02f && abs(a.blue - b.blue) < 0.02f

    @Test
    fun `no grid lines are drawn by default`() {
        show(gridLines = false)
        val map = capture()
        val y = cell(thursday).center.y.toInt()
        val background = map[cell(thursday).center.x.toInt(), y]
        val edge = cell(thursday).left.roundToInt()
        assertTrue((edge - 2..edge + 1).all { map[it, y] == background })
    }

    @Test
    fun `a day's line is its first pixel column, on the edge the cells are laid out at`() {
        show(gridLines = true)
        val map = capture()
        val y = cell(thursday).center.y.toInt()
        val background = map[cell(thursday).center.x.toInt(), y]
        val edge = cell(thursday).left.roundToInt()
        assertTrue("line at Thursday's first column: ${map[edge, y]}", near(map[edge, y], outlineVariant))
        assertEquals("Wednesday keeps its last column", background, map[edge - 1, y])
        assertEquals("the line is one pixel wide", background, map[edge + 1, y])
    }

    @Test
    fun `a week's top line stays inside its own row`() {
        show(gridLines = true)
        val secondWeek = cell(LocalDate.of(2026, 10, 7))
        val x = secondWeek.center.x.toInt()
        val top = secondWeek.top.roundToInt()
        val map = capture()
        val background = map[x, secondWeek.center.y.toInt()]
        assertTrue("line on the row's first pixel row: ${map[x, top]}", near(map[x, top], outlineVariant))
        assertEquals("the week above keeps its last pixel row", background, map[x, top - 1])
    }

    @Test
    fun `the last week closes the grid with a bottom line`() {
        show(gridLines = true)
        val lastWeek = cell(LocalDate.of(2026, 10, 29))
        val x = lastWeek.center.x.toInt()
        val bottom = lastWeek.bottom.roundToInt() - 1
        val map = capture()
        assertTrue("line on the last pixel row: ${map[x, bottom]}", near(map[x, bottom], outlineVariant))
        assertEquals(map[x, lastWeek.center.y.toInt()], map[x, bottom - 1])
    }

    @Test
    fun `zoom scales the events but not the lines`() {
        show(gridLines = true, zoom = 1.5f)
        val map = capture()
        val y = cell(thursday).center.y.toInt()
        val edge = cell(thursday).left.roundToInt()
        assertTrue(near(map[edge, y], outlineVariant))
        assertEquals("still one pixel wide", map[cell(thursday).center.x.toInt(), y], map[edge + 1, y])
    }

    @Test
    fun `in right-to-left a day's line is on its right edge`() {
        show(gridLines = true, rtl = true)
        val map = capture()
        val y = cell(thursday).center.y.toInt()
        val background = map[cell(thursday).center.x.toInt(), y]
        val edge = cell(thursday).right.roundToInt() - 1
        assertTrue("line at Thursday's last column: ${map[edge, y]}", near(map[edge, y], outlineVariant))
        assertEquals(background, map[edge - 1, y])
    }
}
