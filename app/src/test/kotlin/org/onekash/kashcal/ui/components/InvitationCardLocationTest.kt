package org.onekash.kashcal.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.domain.reader.PendingInvitation
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], qualifiers = "w360dp-h720dp-mdpi")
class InvitationCardLocationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun show(invitation: PendingInvitation) {
        composeTestRule.setContent {
            MaterialTheme {
                InvitationCard(
                    invitation = invitation,
                    todayDayCode = 20350501,
                    tomorrowDayCode = 20350502,
                    timePattern = "h:mm a",
                    todayLabel = "Today",
                    tomorrowLabel = "Tomorrow",
                    organizerSuffix = "invited you",
                    allDayLabel = "All day",
                    onRsvp = { _, _ -> },
                )
            }
        }
    }

    private fun invitation(location: String?, url: String? = null, description: String? = null) = PendingInvitation(
        eventId = 1L,
        title = "Design review",
        location = location,
        isAllDay = false,
        occurrenceStartTs = 2_064_391_200_000L,
        occurrenceEndTs = 2_064_394_800_000L,
        accountId = 1L,
        calendarColor = 0xFF00AA00.toInt(),
        organizerLabel = "Org",
        url = url,
        description = description,
    )

    @Test
    fun `an invitation whose link is in its url property shows the platform name`() {
        show(
            invitation(
                location = "Microsoft Teams Meeting",
                url = "https://teams.microsoft.com/l/meetup-join/19%3ameeting_x%40thread.v2/0",
            )
        )

        composeTestRule.onAllNodesWithText("Microsoft Teams").assertCountEquals(1)
        composeTestRule.onAllNodes(hasText("https://", substring = true)).assertCountEquals(0)
    }

    @Test
    fun `an invitation without a meeting link shows its location as written`() {
        show(invitation(location = "Room 4B"))

        composeTestRule.onAllNodesWithText("Room 4B").assertCountEquals(1)
    }

    @Test
    fun `an invitation whose link is only in its notes shows the platform name`() {
        show(
            invitation(
                location = "Microsoft Teams Meeting",
                description = "Join the meeting now <https://teams.microsoft.com/l/meetup-join/19%3ameeting_x%40thread.v2/0>",
            )
        )

        composeTestRule.onAllNodesWithText("Microsoft Teams").assertCountEquals(1)
        composeTestRule.onAllNodes(hasText("https://", substring = true)).assertCountEquals(0)
    }
}
