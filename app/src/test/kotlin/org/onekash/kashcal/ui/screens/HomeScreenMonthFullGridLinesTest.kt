package org.onekash.kashcal.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.ui.viewmodels.HomeUiState
import org.onekash.kashcal.ui.viewmodels.ViewMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The Month (Full) view in [HomeScreen] draws grid lines from [HomeUiState.showMonthFullGridLines].
 * At xhdpi a 0.5dp line is one pixel, so a line pixel is the line's own colour.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(manifest = Config.NONE, sdk = [34], qualifiers = "en-w360dp-h640dp-xhdpi")
class HomeScreenMonthFullGridLinesTest {

    @get:Rule
    val rule = createComposeRule()

    private val outlineVariant = lightColorScheme().outlineVariant

    private fun show(gridLines: Boolean) {
        rule.setContent {
            MaterialTheme {
                HomeScreen(
                    uiState = HomeUiState(viewMode = ViewMode.MONTH_FULL, showMonthFullGridLines = gridLines),
                    onDateSelected = {},
                    onGoToToday = {},
                    onSetViewingMonth = { _, _ -> },
                    onClearNavigateToToday = {},
                    onClearNavigateToMonth = {},
                )
            }
        }
        rule.waitForIdle()
    }

    /** Returns the pixel on a mid-week cell's start edge and one inside it, at mid-height. */
    private fun edgeAndInside(): Pair<Color, Color> {
        val rootWidth = rule.onRoot().fetchSemanticsNode().size.width
        val cell = rule.onAllNodes(
            SemanticsMatcher("month cell") {
                it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("month_cell_") == true
            }
        ).fetchSemanticsNodes()
            .map { it.boundsInRoot }
            .filter { it.left >= rootWidth / 3f && it.right <= rootWidth }
            .first()
        val map = rule.onRoot().captureToImage().toPixelMap()
        val y = cell.center.y.toInt()
        return map[cell.left.roundToInt(), y] to map[cell.center.x.toInt(), y]
    }

    private fun near(a: Color, b: Color) =
        abs(a.red - b.red) < 0.02f && abs(a.green - b.green) < 0.02f && abs(a.blue - b.blue) < 0.02f

    @Test
    fun `the setting on draws a line on a day's edge`() {
        show(gridLines = true)
        val (edge, _) = edgeAndInside()
        assertTrue("edge pixel $edge", near(edge, outlineVariant))
    }

    @Test
    fun `the setting off leaves the day's edge plain`() {
        show(gridLines = false)
        val (edge, inside) = edgeAndInside()
        assertEquals(inside, edge)
    }
}
