package org.onekash.kashcal.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.domain.meeting.resolveMeetingDisplay
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], qualifiers = "w360dp-h720dp-mdpi")
class MeetingLocationLinesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun show(location: String?) {
        val display = resolveMeetingDisplay(location = location, url = null, description = null)
        composeTestRule.setContent {
            MaterialTheme {
                MeetingLocationLines(display, MaterialTheme.typography.bodySmall, Color.Black)
            }
        }
    }

    @Test
    fun `meeting link shows the platform name and no url`() {
        show("https://teams.microsoft.com/l/meetup-join/19%3ameeting_x%40thread.v2/0")

        composeTestRule.onNodeWithText("Microsoft Teams").assertIsDisplayed()
        composeTestRule.onAllNodes(hasText("https://", substring = true)).assertCountEquals(0)
    }

    @Test
    fun `room and meeting show as two lines`() {
        show("Conference Room 4B, https://zoom.us/j/123456789")

        composeTestRule.onNodeWithText("Conference Room 4B").assertIsDisplayed()
        composeTestRule.onNodeWithText("Zoom").assertIsDisplayed()
    }

    @Test
    fun `plain location shows as written`() {
        show("123 Main St")

        composeTestRule.onAllNodesWithText("123 Main St").assertCountEquals(1)
    }
}
