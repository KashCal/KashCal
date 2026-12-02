package org.onekash.kashcal.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toPersistentSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.calendar_provider.DeviceCalendar
import org.onekash.kashcal.data.db.entity.Account
import org.onekash.kashcal.data.db.entity.Calendar
import org.onekash.kashcal.domain.model.AccountProvider
import org.onekash.kashcal.testutil.ARABIC_DIGITS
import org.onekash.kashcal.testutil.WithLocale
import org.onekash.kashcal.ui.model.CalendarGroup
import org.onekash.kashcal.ui.viewmodels.ViewMode
import org.onekash.kashcal.ui.viewmodels.YearRecapRow
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tests the order of [CalendarDrawer]'s calendar sections: Room accounts under "Calendars", then
 * "Contacts", then "Device calendars", then the Offline account (KashCal's own calendars) under a
 * heading of its own, before Settings; and the notifications-off mark, which every device calendar
 * carries while device reminders are off. The screen is tall so every LazyColumn item is composed.
 *
 * Runs under Robolectric; run in isolation given the repo's multi-class native-crash flake.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], qualifiers = "w360dp-h9999dp-mdpi")
class CalendarDrawerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val local = Account(id = 1, provider = AccountProvider.LOCAL, email = "local")
    private val icloud = Account(id = 2, provider = AccountProvider.ICLOUD, email = "alex@example.test", displayName = "alex@example.test")
    private val birthdays = Account(id = 4, provider = AccountProvider.CONTACTS, email = "birthdays", displayName = "Birthdays")

    private fun calendar(id: Long, accountId: Long, name: String, muted: Boolean = false) =
        Calendar(id = id, accountId = accountId, caldavUrl = "cal://$id", displayName = name, color = id.toInt(), isNotificationMuted = muted)

    private val phone = DeviceCalendar(
        id = 100, displayName = "Phone", color = 100, accountName = "alex@gmail.example", accountType = "org.example",
        visible = true, accessLevel = 700
    )

    private val toggled = mutableListOf<Long>()

    private fun show(
        calendars: List<Calendar>,
        accounts: List<Account>,
        deviceCalendars: List<DeviceCalendar> = listOf(phone),
        mutedDeviceIds: Set<Long> = emptySet(),
        deviceRemindersEnabled: Boolean = true,
    ) {
        val groups = CalendarGroup.fromCalendarsAndAccounts(calendars, accounts, localLabel = "Offline", icsLabel = "Calendar Feeds")
        composeTestRule.setContent {
            MaterialTheme {
                CalendarDrawer(
                    currentViewMode = ViewMode.WEEK,
                    calendarGroups = groups.toImmutableList(),
                    deviceCalendarsEnabled = deviceCalendars.isNotEmpty(),
                    enabledDeviceCalendars = deviceCalendars.toImmutableList(),
                    hiddenDeviceCalendarIds = persistentSetOf(),
                    mutedDeviceCalendarIds = mutedDeviceIds.toPersistentSet(),
                    deviceRemindersEnabled = deviceRemindersEnabled,
                    onViewSelect = {},
                    onToggleCalendar = { toggled += it },
                    onToggleDeviceCalendarVisibility = {},
                    onSettingsClick = {},
                )
            }
        }
    }

    private fun everything() = show(
        calendars = listOf(
            calendar(10, local.id, "My calendar", muted = true),
            calendar(20, icloud.id, "Work"),
            calendar(40, birthdays.id, "Birthdays"),
        ),
        accounts = listOf(local, icloud, birthdays),
    )

    private fun top(text: String) = composeTestRule.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y

    @Test
    fun `the Offline calendars come after the device calendars and before Settings`() {
        everything()

        assertTrue(top("Device calendars") < top("Offline"))
        assertTrue(top("Phone") < top("My calendar"))
        assertTrue(top("My calendar") < top("Settings"))
    }

    @Test
    fun `other accounts keep their sub-header under Calendars and Offline isn't one of them`() {
        everything()

        assertTrue(top("Calendars") < top("alex@example.test"))
        assertTrue(top("alex@example.test") < top("Work"))
        assertTrue(top("Work") < top("Contacts"))
        assertEquals(1, composeTestRule.onAllNodes(hasText("Offline")).fetchSemanticsNodes().size)
    }

    @Test
    fun `with only Offline and contacts calendars there is no Calendars header but the divider stays`() {
        show(
            calendars = listOf(calendar(10, local.id, "My calendar"), calendar(40, birthdays.id, "Birthdays")),
            accounts = listOf(local, birthdays),
            deviceCalendars = emptyList(),
        )

        composeTestRule.onNodeWithText("Calendars").assertDoesNotExist()
        composeTestRule.onNodeWithTag(DRAWER_CALENDARS_DIVIDER_TAG).assertExists()
        assertTrue(composeTestRule.onNodeWithTag(DRAWER_CALENDARS_DIVIDER_TAG).fetchSemanticsNode().positionInRoot.y < top("Contacts"))
        assertTrue(top("Contacts") < top("Offline"))
    }

    @Test
    fun `with device calendars off Offline follows the contacts calendars`() {
        show(
            calendars = listOf(calendar(10, local.id, "My calendar"), calendar(20, icloud.id, "Work"), calendar(40, birthdays.id, "Birthdays")),
            accounts = listOf(local, icloud, birthdays),
            deviceCalendars = emptyList(),
        )

        composeTestRule.onNodeWithText("Device calendars").assertDoesNotExist()
        assertTrue(top("Birthdays") < top("Offline"))
        assertTrue(top("My calendar") < top("Settings"))
    }

    @Test
    fun `the Offline header is a heading`() {
        everything()

        composeTestRule.onNodeWithText("Offline").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }

    @Test
    fun `an Offline row still toggles its calendar and shows the bell-off mark when muted`() {
        everything()

        composeTestRule.onNodeWithText("My calendar").performClick()

        assertEquals(listOf(10L), toggled)
        composeTestRule.onNode(hasTestTag(CALENDAR_ROW_MUTED_ICON_TAG), useUnmergedTree = true).assertExists()
    }

    @Test
    fun `with only Offline calendars the drawer shows just the Offline section`() {
        show(calendars = listOf(calendar(10, local.id, "My calendar")), accounts = listOf(local), deviceCalendars = emptyList())

        composeTestRule.onNodeWithText("Calendars").assertDoesNotExist()
        composeTestRule.onNodeWithText("Contacts").assertDoesNotExist()
        composeTestRule.onNodeWithTag(DRAWER_CALENDARS_DIVIDER_TAG).assertDoesNotExist()
        assertTrue(top("Offline") < top("My calendar"))
        assertTrue(top("My calendar") < top("Settings"))
    }

    private val tablet = phone.copy(id = 101, displayName = "Tablet")

    private fun showMarks(deviceRemindersEnabled: Boolean) = show(
        calendars = listOf(
            calendar(10, local.id, "My calendar", muted = true),
            calendar(20, icloud.id, "Work"),
        ),
        accounts = listOf(local, icloud),
        deviceCalendars = listOf(phone, tablet),
        mutedDeviceIds = setOf(tablet.id),
        deviceRemindersEnabled = deviceRemindersEnabled,
    )

    private fun marked(name: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "notifications off")
        .let { composeTestRule.onAllNodes(hasText(name) and it).fetchSemanticsNodes().size == 1 }

    @Test
    fun `with device reminders off every device calendar shows the notifications-off mark`() {
        showMarks(deviceRemindersEnabled = false)

        assertTrue(marked("Phone"))
        assertTrue(marked("Tablet"))
        assertTrue(marked("My calendar"))
        assertFalse(marked("Work"))
    }

    @Test
    fun `with device reminders on only muted calendars show the mark`() {
        showMarks(deviceRemindersEnabled = true)

        assertFalse(marked("Phone"))
        assertTrue(marked("Tablet"))
        assertTrue(marked("My calendar"))
        assertFalse(marked("Work"))
    }

    private var recapClicks = 0

    private fun showRecapRow(row: YearRecapRow?, localeTag: String? = null) {
        composeTestRule.setContent {
            MaterialTheme {
                WithLocale(localeTag) { CalendarDrawer(
                    currentViewMode = ViewMode.WEEK,
                    calendarGroups = emptyList<CalendarGroup>().toImmutableList(),
                    deviceCalendarsEnabled = false,
                    enabledDeviceCalendars = emptyList<DeviceCalendar>().toImmutableList(),
                    hiddenDeviceCalendarIds = persistentSetOf(),
                    mutedDeviceCalendarIds = persistentSetOf(),
                    deviceRemindersEnabled = true,
                    onViewSelect = {},
                    onToggleCalendar = {},
                    onToggleDeviceCalendarVisibility = {},
                    onSettingsClick = {},
                    yearRecapRow = row,
                    onYearRecapClick = { recapClicks++ },
                ) }
            }
        }
    }

    @Test
    fun `the row writes the year in the locale's digits`() {
        showRecapRow(YearRecapRow(2026, isNew = false), localeTag = ARABIC_DIGITS)
        rowText("Your ٢٠٢٦").assertExists()
    }

    // The row reads as one button to TalkBack, so its texts are only in the unmerged tree.
    private fun rowText(text: String) = composeTestRule.onNodeWithText(text, useUnmergedTree = true)

    private fun rowTop(text: String) = rowText(text).fetchSemanticsNode().positionInRoot.y

    @Test
    fun `the year recap row sits under Insights with its badge`() {
        showRecapRow(YearRecapRow(2026, isNew = true))
        rowText("Your 2026").assertExists()
        rowText("New").assertExists()
        assertTrue(top("Insights") < rowTop("Your 2026"))
        assertTrue(rowTop("Your 2026") < top("Month"))
    }

    @Test
    fun `the row has no badge once seen`() {
        showRecapRow(YearRecapRow(2026, isNew = false))
        rowText("Your 2026").assertExists()
        rowText("New").assertDoesNotExist()
    }

    @Test
    fun `no recap means no row`() {
        showRecapRow(null)
        rowText("Your 2026").assertDoesNotExist()
    }

    @Test
    fun `tapping the row calls back`() {
        showRecapRow(YearRecapRow(2026, isNew = true))
        composeTestRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Your 2026, new")))
            .performClick()
        assertEquals(1, recapClicks)
    }

    @Test
    fun `the row reads as a button with its badge`() {
        showRecapRow(YearRecapRow(2026, isNew = true))
        composeTestRule.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Your 2026, new")) and
                SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Button),
        ).assertExists()
    }
}
