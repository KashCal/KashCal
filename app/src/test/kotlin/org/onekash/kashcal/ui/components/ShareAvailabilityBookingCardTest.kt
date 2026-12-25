package org.onekash.kashcal.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.ui.viewmodels.ShareAvailabilityUiState
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Compose tests for the booking card under the Share button of [ShareAvailabilitySheetContent]:
 * when it shows, what its close button and its waitlist link do, and what happens when no app
 * opens the link. Run the class alone: Robolectric runs of more than one class hit a native crash.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
class ShareAvailabilityBookingCardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private var state by mutableStateOf(
        ShareAvailabilityUiState(
            previewText = "Mon May 25: 10:00 – 12:00", isShareEnabled = true, isLoading = false, showBookingCard = true,
        ),
    )
    private var linkOpens = true
    private var opened = 0
    private var dismissed = 0
    private var shared = 0
    private val allDay = mutableListOf<Boolean>()

    private fun show(fontScale: Float = 1f) {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MaterialTheme {
                    ShareAvailabilitySheetContent(
                        uiState = state,
                        is24Hour = true,
                        onDaysPreview = {},
                        onDaysCommit = {},
                        onHoursPreview = { _, _ -> },
                        onHoursCommit = {},
                        onAllDayToggle = { allDay += it },
                        onShare = { shared++ },
                        onOpenBooking = { opened++; linkOpens },
                        onDismissBookingCard = {
                            dismissed++
                            state = state.copy(showBookingCard = false)
                        },
                        onDismiss = {},
                    )
                }
            }
        }
    }

    @Test
    fun `the card sits under the Share button`() {
        show()

        val share = composeTestRule.onNodeWithText("Share").getBoundsInRoot()
        val title = composeTestRule.onNodeWithText(TITLE).getBoundsInRoot()
        assertTrue("below Share", title.top >= share.bottom)
        composeTestRule.onNodeWithText("KashCal Booking is coming in 2027.").assertExists()
        composeTestRule.onNode(
            hasText("Join the waitlist") and hasContentDescription("Opens in browser") and hasClickAction(),
        ).assertExists()
    }

    @Test
    fun `with the card shown Share and the all-day switch still work`() {
        show()
        composeTestRule.onNodeWithText("Share").performScrollTo().performClick()
        composeTestRule.onNodeWithText("All-day events as busy").performScrollTo().performClick()

        assertEquals(1, shared)
        assertEquals(listOf(true), allDay)
    }

    @Test
    fun `without the card the sheet still shares`() {
        state = state.copy(showBookingCard = false)
        show()

        composeTestRule.onNodeWithText(TITLE).assertDoesNotExist()
        composeTestRule.onNodeWithText("Share").performScrollTo().performClick()
        assertEquals(1, shared)
    }

    @Test
    fun `Close removes the card without opening the waitlist`() {
        show()
        composeTestRule.onNodeWithContentDescription("Close").performScrollTo().performClick()

        assertEquals(1, dismissed)
        assertEquals(0, opened)
        composeTestRule.onNodeWithText(TITLE).assertDoesNotExist()
    }

    @Test
    fun `opening the waitlist removes the card`() {
        show()
        composeTestRule.onNodeWithText("Join the waitlist").performScrollTo().performClick()

        assertEquals(1, opened)
        assertEquals(1, dismissed)
        composeTestRule.onNodeWithText(TITLE).assertDoesNotExist()
    }

    @Test
    fun `when no app opens the waitlist the card stays and says so`() {
        linkOpens = false
        show()
        composeTestRule.onNodeWithText("Join the waitlist").performScrollTo().performClick()

        assertEquals(0, dismissed)
        composeTestRule.onNodeWithText(TITLE).assertExists()
        composeTestRule.onNode(
            hasText("No app can open this link.") and
                SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite),
        ).assertExists()
    }

    @Test
    fun `at large text the title stays clear of a full-size close button`() {
        show(fontScale = 2f)

        val close = composeTestRule.onNodeWithContentDescription("Close").performScrollTo()
        close.assertIsDisplayed().assertHasClickAction()
            .assertTouchWidthIsEqualTo(48.dp).assertTouchHeightIsEqualTo(48.dp)
        val title = composeTestRule.onNodeWithText(TITLE).getBoundsInRoot()
        assertTrue("title runs under Close", title.right <= close.getBoundsInRoot().left)
    }

    private companion object {
        const val TITLE = "Let people book time with you"
    }
}
