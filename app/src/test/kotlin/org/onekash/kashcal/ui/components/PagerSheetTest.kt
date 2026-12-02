package org.onekash.kashcal.ui.components

import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * Tests the [PagerSheet] contract both What's New and the year recap rely on, over plain sample
 * pages. Runs under Robolectric; run the class alone given the repo's multi-class native-crash
 * flake.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h9999dp-mdpi")
class PagerSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private var dismissed = 0
    private val pagerTag = "sample_pager"
    private val sizerTag = "sample_sizer"

    private fun render(pageCount: Int = 3, layoutDirection: LayoutDirection = LayoutDirection.Ltr) {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                MaterialTheme {
                    PagerSheet(
                        pageCount = pageCount,
                        onDismiss = { dismissed++ },
                        sizerTag = sizerTag,
                        pagerTag = pagerTag,
                        primaryAction = { controls, _, next ->
                            Button(onClick = { if (controls.isLast) dismissed++ else next() }) {
                                Text(if (controls.isLast) "Done" else "Next")
                            }
                        },
                    ) { index, measureOnly, _ ->
                        // Full width, as real pages are, so the pager spans the sheet and the
                        // Skip position tests measure against the sheet's edges.
                        Text(if (measureOnly) "Sizer $index" else "Page $index", Modifier.fillMaxWidth())
                        // The last page is the tallest, so the pager must keep its height.
                        if (index == pageCount - 1) Spacer(Modifier.height(300.dp))
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    private fun systemBack() {
        composeTestRule.runOnIdle {
            (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()
    }

    private fun tap(text: String) {
        composeTestRule.onNodeWithText(text).performClick()
        composeTestRule.waitForIdle()
    }

    @Test
    fun `Skip dismisses once`() {
        render()
        tap("Skip")
        assertEquals(1, dismissed)
    }

    @Test
    @Config(sdk = [34], qualifiers = "en-rUS-w360dp-h640dp-mdpi")
    fun `the sheet opens at full height on a phone`() {
        // Short pages on a phone-sized window: a sheet only as tall as its pages would leave
        // scrim above it, and a sideways swipe that starts there closes the sheet.
        render()
        val skipTop = composeTestRule.topFraction(composeTestRule.onNodeWithText("Skip"))
        assertTrue("Skip at $skipTop, expected at the top", skipTop < 0.2f)
    }

    @Test
    fun `system back on a later page goes back, on the first page it dismisses`() {
        render()
        tap("Next")
        composeTestRule.onNodeWithText("Page 1").assertExists()
        systemBack()
        assertEquals(0, dismissed)
        composeTestRule.onNodeWithText("Page 0").assertExists()
        systemBack()
        assertEquals(1, dismissed)
    }

    @Test
    fun `Back goes to the previous page`() {
        render()
        tap("Next")
        tap("Back")
        composeTestRule.onNodeWithText("Page 0").assertExists()
        assertEquals(0, dismissed)
    }

    @Test
    fun `sizing copies are hidden from TalkBack`() {
        render()
        composeTestRule.onNodeWithText("Sizer 0").assertDoesNotExist()
        composeTestRule.onAllNodesWithTag(sizerTag, useUnmergedTree = true).assertCountEquals(3)
    }

    @Test
    fun `the pager keeps the tallest page's height`() {
        render()
        val height = composeTestRule.onNodeWithTag(pagerTag).getBoundsInRoot().let { it.bottom - it.top }
        assertTrue("pager $height", height >= 300.dp)
    }

    @Test
    fun `Skip sits at the end edge`() {
        render()
        val pager = composeTestRule.onNodeWithTag(pagerTag).getBoundsInRoot()
        val skip = composeTestRule.onNodeWithText("Skip").getBoundsInRoot()
        assertTrue("pager width ${pager.width}", pager.width >= 300.dp)
        assertTrue("skip ${skip.right} pager ${pager.right}", pager.right - skip.right < 24.dp)
    }

    @Test
    fun `Skip sits at the end edge in right-to-left layouts`() {
        render(layoutDirection = LayoutDirection.Rtl)
        val pager = composeTestRule.onNodeWithTag(pagerTag).getBoundsInRoot()
        val skip = composeTestRule.onNodeWithText("Skip").getBoundsInRoot()
        assertTrue("pager width ${pager.width}", pager.width >= 300.dp)
        assertTrue("skip ${skip.left} pager ${pager.left}", skip.left - pager.left < 24.dp)
    }

    @Test
    fun `a single page has no dots and no Skip`() {
        render(pageCount = 1)
        composeTestRule.onNode(
            SemanticsMatcher("page dots") { node ->
                node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
                    .any { it.startsWith("Page 1 of") }
            },
        ).assertDoesNotExist()
        composeTestRule.onNodeWithText("Skip").assertDoesNotExist()
        composeTestRule.onNodeWithText("Done").assertExists()
    }

    private fun swipe(left: Boolean) {
        composeTestRule.onNodeWithTag(pagerTag).performTouchInput { if (left) swipeLeft() else swipeRight() }
        composeTestRule.waitForIdle()
    }

    @Test
    fun `a swipe steps one page each way`() {
        render()
        swipe(left = true)
        composeTestRule.onNodeWithText("Page 1").assertExists()
        swipe(left = false)
        composeTestRule.onNodeWithText("Page 0").assertExists()
        assertEquals(0, dismissed)
    }

    @Test
    fun `a swipe is mirrored in right-to-left layouts`() {
        render(layoutDirection = LayoutDirection.Rtl)
        swipe(left = false)
        composeTestRule.onNodeWithText("Page 1").assertExists()
    }

    @Test
    fun `a swipe past either end stays on the page and keeps the sheet`() {
        render(pageCount = 2)
        swipe(left = false)
        composeTestRule.onNodeWithText("Page 0").assertExists()
        swipe(left = true)
        swipe(left = true)
        composeTestRule.onNodeWithText("Page 1").assertExists()
        assertEquals(0, dismissed)
    }

    @Test
    fun `the page does not drag under the finger`() {
        // Swipes step through stepSwipe, as in the day sheet; the pager itself takes no drag, so
        // nothing that scrolls sideways offers a scroll action (the sheet's own column scrolls
        // up and down).
        render()
        composeTestRule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy) and
                SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange),
            useUnmergedTree = true,
        ).assertCountEquals(0)
    }
}
