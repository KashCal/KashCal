package org.onekash.kashcal.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.db.entity.Calendar
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.data.db.entity.Occurrence
import org.onekash.kashcal.domain.meeting.MeetingDisplay
import org.onekash.kashcal.domain.meeting.MeetingLink
import org.onekash.kashcal.domain.model.DisplayEvent
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], qualifiers = "w360dp-h720dp-mdpi")
class MeetingJoinChipTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val link = MeetingLink("https://zoom.us/j/123456789", "Zoom", "zoom.us")

    private val event = DisplayEvent.Room(
        event = Event(uid = "u1", calendarId = 1, title = "Standup", startTs = 1_000, endTs = 4_600_000, dtstamp = 1_000),
        occurrence = Occurrence(eventId = 1, calendarId = 1, startTs = 1_000, endTs = 4_600_000, startDay = 20260101, endDay = 20260101),
        calendar = Calendar(accountId = 1, caldavUrl = "local://d", displayName = "Local", color = 0, isVisible = true),
    )

    @Test
    fun `the chip is a 48dp button that opens the meeting`() {
        val opened = mutableListOf<String>()
        composeTestRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalUriHandler provides object : UriHandler {
                    override fun openUri(uri: String) {
                        opened += uri
                    }
                }) {
                    MeetingJoinChip(displayEvent = event, meeting = MeetingDisplay(link, place = null), now = { 2_000 })
                }
            }
        }

        val node = composeTestRule.onNodeWithContentDescription("Join Zoom")
        val semantics = node.fetchSemanticsNode()
        assertEquals(Role.Button, semantics.config[SemanticsProperties.Role])
        assertTrue("touch ${semantics.touchBoundsInRoot}", semantics.touchBoundsInRoot.height >= 48f)

        node.performClick()
        assertEquals(listOf(link.url), opened)
    }
}
