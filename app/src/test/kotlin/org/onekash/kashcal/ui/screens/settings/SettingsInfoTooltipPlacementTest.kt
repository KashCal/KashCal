package org.onekash.kashcal.ui.screens.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * An open ⓘ tooltip stays on screen. A toggle row's ⓘ sits right of centre, where a tooltip
 * centred on it would run past the edge. Real text measurement is needed for the tooltip to
 * reach its real width.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(manifest = Config.NONE, sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class SettingsInfoTooltipPlacementTest {

    @get:Rule
    val rule = createComposeRule()

    private fun openTooltipInToggleRow(direction: LayoutDirection) {
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                MaterialTheme {
                    SettingsToggleRow(
                        label = "Detailed widget rows",
                        checked = true,
                        onCheckedChange = {},
                        info = SettingsRowInfo(
                            label = "Detailed widget rows",
                            text = "When on, widget rows show two lines with the end time. " +
                                "When off, one compact line.",
                        ),
                    )
                }
            }
        }
        rule.onNodeWithContentDescription("Detailed widget rows", substring = true).performClick()
        rule.waitForIdle()
    }

    private fun assertTooltipOnScreen() {
        val screenWidth = RuntimeEnvironment.getApplication().resources.displayMetrics.widthPixels
        val tooltip = rule.onNode(isPopup()).fetchSemanticsNode()
        val left = tooltip.positionOnScreen.x
        val right = left + tooltip.size.width
        assertTrue("tooltip spans $left..$right on a $screenWidth px screen", left >= 0f && right <= screenWidth)
    }

    @Test
    fun `a toggle row's tooltip stays on screen`() {
        openTooltipInToggleRow(LayoutDirection.Ltr)
        assertTooltipOnScreen()
    }

    @Test
    fun `a toggle row's tooltip stays on screen in right-to-left`() {
        openTooltipInToggleRow(LayoutDirection.Rtl)
        assertTooltipOnScreen()
    }
}
