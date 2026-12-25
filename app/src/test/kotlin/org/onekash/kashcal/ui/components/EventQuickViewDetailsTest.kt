package org.onekash.kashcal.ui.components

import android.app.Application
import android.content.Intent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.contacts.ContactEventType
import org.onekash.kashcal.data.contacts.ContactEventUtils
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.ui.components.attendees.AttendeeStatus
import org.onekash.kashcal.ui.components.attendees.AttendeeUiModel
import org.onekash.kashcal.ui.components.weekview.MutableTestClock
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Tests the details [EventQuickViewSheet] shows on the rendered sheet: no alert line, notes and
 * the event link (their section shows only for notes or a link, not for guests alone), and the
 * repeat line (a series' "since" date, "Recurring" for a changed occurrence). Run the class
 * alone: Robolectric runs of more than one class hit a native crash.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], qualifiers = "w360dp-h720dp-mdpi")
class EventQuickViewDetailsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val bell = "🔔"

    private fun render(
        reminders: List<String>?,
        description: String? = null,
        url: String? = null,
        isAllDay: Boolean = false,
        rrule: String? = null,
        originalEventId: Long? = null,
        startTs: Long = 1_000,
        attendees: List<AttendeeUiModel> = emptyList(),
        location: String? = null,
        status: String = "CONFIRMED",
        clock: Clock = Clock.systemDefaultZone(),
        extraProperties: Map<String, String>? = null,
        caldavUrl: String? = null,
        occurrenceTs: Long? = null,
    ) {
        composeTestRule.setContent {
            MaterialTheme {
                EventQuickViewSheet(
                    event = Event(
                        uid = "u1",
                        calendarId = 1,
                        title = "Standup",
                        startTs = startTs,
                        endTs = startTs + 3_600_000,
                        timezone = "UTC",
                        isAllDay = isAllDay,
                        description = description,
                        url = url,
                        reminders = reminders,
                        rrule = rrule,
                        originalEventId = originalEventId,
                        location = location,
                        status = status,
                        extraProperties = extraProperties,
                        dtstamp = 1_000,
                        caldavUrl = caldavUrl,
                    ),
                    occurrenceTs = occurrenceTs,
                    calendarColor = 0xFF4CAF50.toInt(),
                    calendarName = "Local",
                    onDismiss = {},
                    onEdit = {},
                    onDeleteSingle = {},
                    timeFormat = "12h",
                    attendees = attendees,
                    clock = clock,
                )
            }
        }
        composeTestRule.waitForIdle()
    }

    private val guests = listOf(
        AttendeeUiModel("Boss", "boss@example.test", AttendeeStatus.Accepted, isYou = false, isOrganizer = true, sortOrder = 0),
        AttendeeUiModel("Ana", "ana@example.test", AttendeeStatus.NeedsAction, isYou = false, isOrganizer = false, sortOrder = 1),
    )

    private fun detailsSections(): Int =
        composeTestRule.onAllNodes(hasTestTag(QUICK_VIEW_DETAILS_SECTION_TAG)).fetchSemanticsNodes().size

    @Test
    fun `an event with guests but no notes or link shows no details section under the guests`() {
        render(reminders = null, attendees = guests)
        // The collapsed guest block summarizes the guests and names the organizer.
        assertTrue("the guest block shows", count("Boss") > 0)
        assertEquals(0, detailsSections())
    }

    @Test
    fun `notes open the details section under the guests`() {
        render(reminders = null, description = "Room 4", attendees = guests)
        assertEquals(1, detailsSections())
    }

    @Test
    fun `a valid link alone opens the details section`() {
        render(reminders = null, url = "https://example.test/agenda")
        assertEquals(1, detailsSections())
    }

    private fun count(text: String): Int =
        composeTestRule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().size

    private fun utc(date: String) = Instant.parse("${date}T00:00:00Z").toEpochMilli()

    private val leapDayNote = "The date is February 29. It shows on February 28 because 2027 isn't a leap year."

    /** Renders Ann's event as the contact sync stores it, for a [date] given as yyyy-MM-dd. */
    private fun renderContactEvent(
        date: String,
        shownOn: String?,
        type: ContactEventType = ContactEventType.BIRTHDAY,
    ) {
        val (year, month, day) = date.split("-").map { it.toInt() }
        render(
            reminders = null,
            description = ContactEventUtils.encodeEventYear(year),
            isAllDay = true,
            rrule = ContactEventUtils.yearlyRuleFor(month, day),
            startTs = utc(date),
            caldavUrl = type.getCaldavUrl("ann", month, day),
            occurrenceTs = shownOn?.let(::utc),
        )
    }

    @Test
    fun `a February 29 birthday opened on February 28 says why`() {
        renderContactEvent("1992-02-29", "2027-02-28")
        assertEquals(1, count(leapDayNote))
    }

    @Test
    fun `a February 29 anniversary opened on February 28 says why`() {
        renderContactEvent("1992-02-29", "2027-02-28", ContactEventType.ANNIVERSARY)
        assertEquals(1, count(leapDayNote))
    }

    @Test
    fun `a February 29 birthday opened in a leap year has no note`() {
        renderContactEvent("1992-02-29", "2028-02-29")
        assertEquals(0, count("leap year"))
    }

    @Test
    fun `a February 29 birthday opened without an occurrence has no note`() {
        renderContactEvent("1992-02-29", shownOn = null)
        assertEquals(0, count("leap year"))
    }

    @Test
    fun `a birthday's stored year is not shown as notes`() {
        renderContactEvent("1990-04-12", "2027-04-12")
        assertEquals(0, count("birthYear"))
        assertEquals(0, detailsSections())
        assertEquals(0, count("leap year"))
    }

    @Test
    fun `an event with only an alert shows no alert line`() {
        render(reminders = listOf("-PT15M"))
        assertEquals(0, count(bell))
        assertEquals(0, count("15 min before"))
    }

    @Test
    fun `an event with notes and an alert shows the notes and no alert line`() {
        render(reminders = listOf("-PT15M", "-PT15M"), description = "Room 4")
        assertEquals(1, count("Room 4"))
        assertEquals(0, count(bell))
    }

    @Test
    fun `an all-day event's default alert is not shown`() {
        render(reminders = listOf("-PT15H"), isAllDay = true)
        assertEquals(0, count(bell))
        assertEquals(0, count("before"))
    }

    @Test
    fun `an event with a link and an alert shows the link and no alert line`() {
        render(reminders = listOf("-PT15M"), url = "https://example.com/meet")
        // A link that isn't a meeting shows its host, not the URL.
        assertEquals(1, count("example.com"))
        assertEquals(0, count(bell))
    }

    @Test
    fun `an event with only a link shows it`() {
        render(reminders = null, url = "https://example.com/meet")
        assertEquals(1, count("example.com"))
        assertEquals(0, count("https://"))
    }

    @Test
    fun `an event with only notes shows them`() {
        render(reminders = null, description = "Room 4")
        assertEquals(1, count("Room 4"))
    }

    @Test
    fun `blank notes show no Notes label`() {
        render(reminders = null, description = "   ")
        assertEquals(0, count("Notes"))
    }

    @Test
    fun `a weekly series shows its rule and the date it started`() {
        val start = 1_678_100_400_000L // Mar 6, 2023
        render(reminders = null, rrule = "FREQ=WEEKLY;BYDAY=MO", startTs = start)
        assertEquals(1, count("since " + formatSeriesStartDateStr(start, isAllDay = false)))
    }

    @Test
    fun `a changed occurrence of a series shows Recurring`() {
        render(reminders = null, originalEventId = 7L)
        assertEquals(1, count("Recurring"))
    }

    // ==================== Meeting join row ====================

    private val teams = "https://teams.microsoft.com/l/meetup-join/19%3ameeting_x%40thread.v2/0"

    private val meetingStart = Instant.parse("2035-06-01T10:00:00Z")

    private fun clockAt(instant: Instant) = MutableTestClock(instant, ZoneOffset.UTC)

    private fun tagCount(tag: String) = composeTestRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    @Test
    fun `a teams location shows the join row, not the url`() {
        render(reminders = null, location = teams)

        assertEquals(1, tagCount(MEETING_JOIN_ROW_TAG))
        assertTrue(count("Microsoft Teams") > 0)
        assertEquals(0, count("https://"))
    }

    @Test
    fun `join turns filled at ten minutes before the start without reopening`() {
        val clock = clockAt(meetingStart.minusSeconds(10 * 60 + 30))
        render(reminders = null, location = teams, startTs = meetingStart.toEpochMilli(), clock = clock)
        assertEquals(1, tagCount(MEETING_JOIN_TONAL_TAG))

        clock.instant = meetingStart.minusSeconds(10 * 60)
        composeTestRule.mainClock.advanceTimeBy(31_000)
        composeTestRule.waitForIdle()

        assertEquals(1, tagCount(MEETING_JOIN_FILLED_TAG))
    }

    @Test
    fun `a declined meeting keeps a tonal join inside the window`() {
        val you = AttendeeUiModel("Me", "me@example.test", AttendeeStatus.Declined, isYou = true, isOrganizer = false, sortOrder = 0)
        render(
            reminders = null, location = teams, startTs = meetingStart.toEpochMilli(),
            attendees = listOf(you), clock = clockAt(meetingStart),
        )
        assertEquals(1, tagCount(MEETING_JOIN_TONAL_TAG))
    }

    @Test
    fun `a cancelled meeting keeps a tonal join inside the window`() {
        render(
            reminders = null, location = teams, startTs = meetingStart.toEpochMilli(),
            status = "CANCELLED", clock = clockAt(meetingStart),
        )
        assertEquals(1, tagCount(MEETING_JOIN_TONAL_TAG))
    }

    @Test
    fun `a room beside the meeting shows as its own place row`() {
        render(reminders = null, location = "Conference Room 4B, $teams")

        assertEquals(1, count("Conference Room 4B"))
        assertEquals(1, tagCount(MEETING_JOIN_ROW_TAG))
    }

    @Test
    fun `join opens the meeting even when another web link comes first`() {
        render(reminders = null, location = "Dial-in https://example.com/numbers then https://zoom.us/j/123456789")

        // The sheet's window doesn't take injected touches under Robolectric; run the click action.
        // It also provides its own LocalUriHandler, so the started VIEW intent is what's checked.
        composeTestRule.onNodeWithContentDescription("Join Zoom").performSemanticsAction(SemanticsActions.OnClick)

        val started = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals("https://zoom.us/j/123456789", started.dataString)
    }

    @Test
    fun `a meeting url property is the join row, not a second link`() {
        render(reminders = null, url = "https://meet.google.com/abc-defg-hij")

        assertEquals(1, tagCount(MEETING_JOIN_ROW_TAG))
        assertEquals(0, count("https://meet.google.com"))
        assertEquals(0, detailsSections())
    }

    @Test
    fun `a non meeting url property shows its host`() {
        render(reminders = null, url = "https://www.example.test/agenda?id=1")

        assertEquals(1, count("example.test"))
        assertEquals(0, count("https://"))
    }

    @Test
    fun `an outlook invite whose link is only in its vendor property shows the join row`() {
        render(
            reminders = null,
            location = "Microsoft Teams Meeting",
            extraProperties = mapOf("X-MICROSOFT-SKYPETEAMSMEETINGURL" to teams),
        )

        assertEquals(1, tagCount(MEETING_JOIN_ROW_TAG))
        assertEquals(0, count("Microsoft Teams Meeting"))
    }

    @Test
    fun `a lookalike url property shows its own host, never a platform name`() {
        render(reminders = null, url = "https://teams.microsoft.com.evil.example/l/meetup-join/x")

        assertEquals(0, count("Microsoft Teams"))
        assertEquals(1, count("teams.microsoft.com.evil.example"))
        assertEquals(0, tagCount(MEETING_JOIN_ROW_TAG))
    }

    @Test
    fun `a phone number location dials`() {
        render(reminders = null, location = "Dial-in (555) 123-4567")

        composeTestRule.onNodeWithText("Dial-in (555) 123-4567").performSemanticsAction(SemanticsActions.OnClick)

        val started = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        assertEquals("tel:5551234567", started.dataString)
    }

    @Test
    fun `a safe links url property that is the join link is not listed again`() {
        val wrapped = "https://eur01.safelinks.protection.outlook.com/?url=" +
            java.net.URLEncoder.encode(teams, "UTF-8") + "&data=0&reserved=0"
        render(reminders = null, url = wrapped)

        assertEquals(1, tagCount(MEETING_JOIN_ROW_TAG))
        assertEquals(0, count("safelinks"))
    }
}
