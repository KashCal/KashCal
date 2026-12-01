package org.onekash.kashcal.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.db.entity.Calendar
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.data.db.entity.Occurrence
import org.onekash.kashcal.domain.model.DisplayEvent
import org.onekash.kashcal.ui.components.weekview.MutableTestClock
import org.onekash.kashcal.ui.util.DayPagerUtils
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Tests that the day sheet's cards show a meeting's Join chip at the ten-minute mark, live. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], qualifiers = "w360dp-h720dp-mdpi")
class DayEventsSheetJoinChipTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val zone = ZoneId.systemDefault()
    private val day = LocalDate.now(zone).plusDays(1)

    private fun meeting(title: String, startHour: Int, startMinute: Int, minutes: Int): DisplayEvent.Room {
        val start = day.atTime(startHour, startMinute).atZone(zone).toInstant().toEpochMilli()
        val end = start + minutes * 60_000L
        val code = DayPagerUtils.localDateToDayCode(day)
        return DisplayEvent.Room(
            event = Event(
                id = startHour * 100L + startMinute, uid = title, calendarId = 1, title = title,
                location = "https://zoom.us/j/123456789", startTs = start, endTs = end, dtstamp = 0,
            ),
            occurrence = Occurrence(
                eventId = startHour * 100L + startMinute, calendarId = 1, startTs = start, endTs = end,
                startDay = code, endDay = code,
            ),
            calendar = Calendar(accountId = 1, caldavUrl = "local://d", displayName = "Local", color = 0, isVisible = true),
        )
    }

    private fun chips() = composeTestRule.onAllNodes(hasTestTag(MEETING_JOIN_CHIP_TAG), useUnmergedTree = true)
        .fetchSemanticsNodes().size

    @Test
    fun `a chip appears at ten minutes before the start while the sheet stays open`() {
        val clock = MutableTestClock.at(day, LocalTime.of(12, 19, 30))
        composeTestRule.setContent {
            MaterialTheme {
                DayEventsSheet(
                    day = sheetDay(day, zone, listOf(meeting("Video interview", 12, 30, 30))),
                    showEventEmojis = false,
                    timePattern = "h:mm a",
                    onEventClick = { _, _ -> },
                    onDeviceEventClick = {},
                    onCreateEvent = {},
                    onDismiss = {},
                    onStepDay = {},
                    clock = clock,
                )
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(0, chips())

        clock.instant = MutableTestClock.at(day, LocalTime.of(12, 20)).instant()
        composeTestRule.mainClock.advanceTimeBy(31_000)
        composeTestRule.waitForIdle()

        assertEquals(1, chips())
    }

    @Test
    fun `back to back meetings both show a chip`() {
        val clock = MutableTestClock.at(day, LocalTime.of(12, 26))
        composeTestRule.setContent {
            MaterialTheme {
                DayEventsSheet(
                    day = sheetDay(
                        day, zone,
                        listOf(meeting("Design sync", 11, 0, 90), meeting("Video interview", 12, 30, 30)),
                    ),
                    showEventEmojis = false,
                    timePattern = "h:mm a",
                    onEventClick = { _, _ -> },
                    onDeviceEventClick = {},
                    onCreateEvent = {},
                    onDismiss = {},
                    onStepDay = {},
                    clock = clock,
                )
            }
        }
        composeTestRule.waitForIdle()

        assertEquals(2, chips())
    }
}
