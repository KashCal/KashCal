package org.onekash.kashcal.ui.components.hub

import android.app.Application
import android.content.Intent
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.ui.theme.KashCalTheme
import org.onekash.kashcal.util.ExternalLinks
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * Compose tests for [AccountHubScreen]: each row invokes its own callback, the back arrow, the
 * hero's edit and save of initials, the three section headers with no nested Widgets sub-header,
 * the app-lock and app-permissions rows, and the two rows that open the browser. Opening and
 * closing the overlay lives in the caller and isn't tested here. The `makeItYours` slot is stubbed
 * so no Hilt graph is needed, and a test checks it renders under its section header. Run the class
 * alone: Robolectric runs of more than one class hit a native crash.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], qualifiers = "w360dp-h9999dp-mdpi")
class AccountHubScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private var originalLocale: Locale? = null

    @Before
    fun pinLocale() {
        originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun restoreLocale() {
        originalLocale?.let { Locale.setDefault(it) }
    }

    private class Callbacks {
        var invites = 0
        var jumpToDate = 0
        var shareAvailability = 0
        var tags = 0
        var settings = 0
        var about = 0
        var back = 0
        var initials: String? = null
        var appLockToggled: Boolean? = null
        var appPermissions = 0
        var recentChanges = 0
        var printWeek = 0
        var moreApps = 0
    }

    private fun render(
        userInitials: String = "KC",
        pendingInvitesCount: Int = 0,
        appLockEnabled: Boolean = false,
        callbacks: Callbacks = Callbacks(),
    ) {
        composeTestRule.setContent {
            KashCalTheme {
                AccountHubScreen(
                    pendingInvitesCount = pendingInvitesCount,
                    userInitials = userInitials,
                    onInitialsChange = { callbacks.initials = it },
                    onInvitesClick = { callbacks.invites++ },
                    onJumpToDateClick = { callbacks.jumpToDate++ },
                    onShareAvailabilityClick = { callbacks.shareAvailability++ },
                    onTagsClick = { callbacks.tags++ },
                    onSettingsClick = { callbacks.settings++ },
                    onAboutClick = { callbacks.about++ },
                    onBack = { callbacks.back++ },
                    appLockEnabled = appLockEnabled,
                    onToggleAppLock = { callbacks.appLockToggled = it },
                    onAppPermissionsClick = { callbacks.appPermissions++ },
                    onRecentChangesClick = { callbacks.recentChanges++ },
                    onPrintWeekClick = { callbacks.printWeek++ },
                    onMoreAppsClick = { callbacks.moreApps++ },
                    // Stub the VM-backed personalization slot so no Hilt graph is needed.
                    makeItYours = { Text("make-it-yours-stub") },
                )
            }
        }
    }

    @Test
    fun `each destination row invokes only its own callback`() {
        val cb = Callbacks()
        render(callbacks = cb)

        composeTestRule.onNodeWithText("Invites").performClick()
        assertEquals(1, cb.invites)

        composeTestRule.onNodeWithText("Go to date").performClick()
        assertEquals(1, cb.jumpToDate)

        composeTestRule.onNodeWithText("Share availability").performClick()
        assertEquals(1, cb.shareAvailability)

        composeTestRule.onNodeWithText("Print your week").performClick()
        assertEquals(1, cb.printWeek)

        composeTestRule.onNodeWithText("Manage tags").performClick()
        assertEquals(1, cb.tags)

        composeTestRule.onNodeWithText("Accounts & Settings").performClick()
        assertEquals(1, cb.settings)

        composeTestRule.onNodeWithText("About").performClick()
        assertEquals(1, cb.about)

        composeTestRule.onNodeWithText("Recent changes").performClick()
        assertEquals(1, cb.recentChanges)

        // No row's tap fired a sibling's callback.
        assertEquals(1, cb.invites)
        assertEquals(1, cb.shareAvailability)
        assertEquals(1, cb.printWeek)
        assertEquals(0, cb.back)
    }

    @Test
    fun `print your week sits between share availability and manage tags`() {
        render()

        val share = composeTestRule.onNodeWithText("Share availability").getUnclippedBoundsInRoot()
        val print = composeTestRule.onNodeWithText("Print your week").getUnclippedBoundsInRoot()
        val tags = composeTestRule.onNodeWithText("Manage tags").getUnclippedBoundsInRoot()
        assertTrue("below Share availability", print.top > share.top)
        assertTrue("above Manage tags", print.top < tags.top)
    }

    @Test
    fun `booking waitlist sits between share availability and print your week`() {
        render()

        val share = composeTestRule.onNodeWithText("Share availability").getUnclippedBoundsInRoot()
        val booking = composeTestRule.onNodeWithText("Booking waitlist").getUnclippedBoundsInRoot()
        val print = composeTestRule.onNodeWithText("Print your week").getUnclippedBoundsInRoot()
        assertTrue("below Share availability", booking.top > share.top)
        assertTrue("above Print your week", booking.top < print.top)
    }

    @Test
    fun `each link row is one button that opens its own page in the browser`() {
        render()

        listOf(
            "Booking waitlist" to ExternalLinks.BOOKING,
            "How your data stays yours" to ExternalLinks.PRIVACY,
        ).forEach { (label, url) ->
            composeTestRule.onNode(
                hasClickAction() and
                    hasContentDescription("$label, Opens in browser") and
                    SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button),
            ).performClick()

            val opened = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, opened.action)
            assertEquals(url, opened.dataString)
        }
        assertEquals("https://kashcal.onekash.org/booking/", ExternalLinks.BOOKING)
    }

    @Test
    fun `more from OneKash Labs sits below the privacy rows and above About`() {
        val cb = Callbacks()
        render(callbacks = cb)

        val row = composeTestRule.onNodeWithText("More from OneKash Labs")
        val privacy = composeTestRule.onNodeWithText("How your data stays yours").getUnclippedBoundsInRoot()
        val about = composeTestRule.onNodeWithText("About").getUnclippedBoundsInRoot()
        assertTrue("below the privacy rows", row.getUnclippedBoundsInRoot().top > privacy.top)
        assertTrue("above About", row.getUnclippedBoundsInRoot().top < about.top)

        row.performScrollTo().performClick()
        assertEquals(1, cb.moreApps)
        assertEquals(0, cb.about)
        // It opens a sheet in the app, so it doesn't say it opens the browser.
        composeTestRule.onNodeWithContentDescription("More from OneKash Labs, Opens in browser").assertDoesNotExist()
    }

    @Test
    fun `recent changes sits directly below invites with no count badge`() {
        render(pendingInvitesCount = 3)

        val invites = composeTestRule.onNodeWithText("Invites").getUnclippedBoundsInRoot()
        val recent = composeTestRule.onNodeWithText("Recent changes").getUnclippedBoundsInRoot()
        val goToDate = composeTestRule.onNodeWithText("Go to date").getUnclippedBoundsInRoot()
        assertTrue("below Invites", recent.top > invites.top)
        assertTrue("above Go to date", recent.top < goToDate.top)
        // Invites shows its count; Recent changes adds no second badge.
        composeTestRule.onAllNodesWithText("3").assertCountEquals(1)
    }

    @Test
    fun `back arrow invokes the back callback`() {
        val cb = Callbacks()
        render(callbacks = cb)
        composeTestRule.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, cb.back)
    }

    @Test
    fun `hero edit then save persists normalized initials`() {
        val cb = Callbacks()
        render(userInitials = "KC", callbacks = cb)

        // Tap the avatar to enter edit mode.
        composeTestRule.onNodeWithContentDescription("Edit your initials").performClick()
        composeTestRule.waitForIdle()

        // Replace the draft and save; the input is normalized to two uppercase letters.
        composeTestRule.onNodeWithText("KC").performTextClearance()
        composeTestRule.onNodeWithText("Initials").performTextInput("ann")
        composeTestRule.onNodeWithText("Save").performClick()

        assertEquals("AN", cb.initials)
    }

    @Test
    fun `personalization slot renders under its section header`() {
        render()
        composeTestRule.onNodeWithText("Make it yours").assertIsDisplayed()
        composeTestRule.onNodeWithText("make-it-yours-stub").assertIsDisplayed()
    }

    @Test
    fun `all three section headers render`() {
        render()
        composeTestRule.onNodeWithText("Make it yours").assertIsDisplayed()
        composeTestRule.onNodeWithText("Own your calendar").assertIsDisplayed()
        composeTestRule.onNodeWithText("Privacy & Security").assertIsDisplayed()
    }

    @Test
    fun `the nested Widgets sub-header is gone`() {
        render()
        composeTestRule.onAllNodesWithText("Widgets").assertCountEquals(0)
    }

    @Test
    fun `app-lock row reflects state and toggling invokes the callback`() {
        val cb = Callbacks()
        render(appLockEnabled = false, callbacks = cb)
        composeTestRule.onNodeWithText("App lock").performClick()
        assertEquals(true, cb.appLockToggled)
    }

    @Test
    fun `app-permissions row renders and invokes its callback`() {
        val cb = Callbacks()
        render(callbacks = cb)
        composeTestRule.onNodeWithText("App permissions").performClick()
        assertEquals(1, cb.appPermissions)
    }

    @Test
    fun `data-ownership link renders in Privacy and security`() {
        render()
        composeTestRule.onNodeWithText("How your data stays yours").assertIsDisplayed()
    }
}
