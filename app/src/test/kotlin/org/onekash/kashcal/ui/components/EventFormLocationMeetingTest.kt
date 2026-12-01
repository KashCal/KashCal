package org.onekash.kashcal.ui.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.db.entity.Calendar
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.data.preferences.DefaultCalendar
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Tests the line under the Location field that says how a meeting link will show. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], qualifiers = "w360dp-h9999dp-mdpi")
class EventFormLocationMeetingTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val calendars = listOf(
        Calendar(
            id = 1L,
            accountId = 1L,
            caldavUrl = "https://caldav.example.test/cal1",
            displayName = "Personal",
            color = 0xFF2196F3.toInt(),
        ),
    )

    private val sampleEvent = Event(
        id = 1L,
        uid = "location-meeting@test",
        calendarId = 1L,
        title = "Sample",
        startTs = 0L,
        endTs = 0L,
        dtstamp = 0L,
    )

    private fun renderFormAndType(location: String) {
        composeTestRule.setContent {
            MaterialTheme {
                EventFormContent(
                    modifier = Modifier.fillMaxSize(),
                    onSavingChange = {},
                    calendars = calendars,
                    calendarGroups = emptyList(),
                    defaultCalendar = DefaultCalendar.Room(1L),
                    onDismiss = {},
                    onSave = { Result.success(sampleEvent) },
                )
            }
        }
        composeTestRule.onNodeWithText("Address or link").performTextInput(location)
        composeTestRule.waitForIdle()
    }

    @Test
    fun `a meeting link in the location says how it will show`() {
        renderFormAndType("https://teams.microsoft.com/l/meetup-join/19%3ameeting_x%40thread.v2/0")

        composeTestRule.onAllNodesWithText("Shows as Microsoft Teams, with a Join button").assertCountEquals(1)
    }

    @Test
    fun `a plain location has no such line`() {
        renderFormAndType("123 Main St")

        composeTestRule.onAllNodesWithText("Shows as", substring = true).assertCountEquals(0)
    }
}
