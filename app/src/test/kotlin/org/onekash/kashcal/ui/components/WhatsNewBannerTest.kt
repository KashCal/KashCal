package org.onekash.kashcal.ui.components

import android.app.Application
import android.content.Intent
import androidx.activity.ComponentDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.R
import org.onekash.kashcal.domain.whatsnew.ALL_RELEASE_NOTES
import org.onekash.kashcal.domain.whatsnew.ReleaseNote
import org.onekash.kashcal.util.ExternalLinks
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * Tests [WhatsNewBanner] through the sheet a user sees: paging with Next, Back, swipe and system
 * back, which control each page shows ([PagerControls]), that every exit calls onDismiss,
 * the page dots' spoken position, the "Find it in" path, and the link button.
 *
 * Large text is set on the device, since the sheet's own window ignores a LocalDensity provided
 * around it. System back is sent to that window, a ComponentDialog, the way the platform delivers
 * it. Runs under Robolectric; run the class alone given the repo's multi-class native-crash flake.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h9999dp-mdpi")
class WhatsNewBannerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    /** Three pages worded with the menu's own strings, so they outlive any one release's notes. */
    private val pathNotes = listOf(
        ReleaseNote(
            versionCode = 1,
            titleRes = FIRST_TITLE,
            findInRes = listOf(R.string.hub_section_make_it_yours, R.string.settings_app_icon),
        ),
        ReleaseNote(
            versionCode = 1,
            titleRes = SECOND_TITLE,
            findInRes = listOf(R.string.hub_section_own_your_calendar, R.string.recent_changes_title),
        ),
        ReleaseNote(
            versionCode = 1,
            titleRes = R.string.settings_change_notifications,
            findInRes = listOf(
                R.string.hub_accounts_and_settings,
                R.string.settings_section_sync,
                R.string.settings_change_notifications,
            ),
        ),
    )
    private val linkNote = ReleaseNote(
        versionCode = 1,
        titleRes = R.string.booking_title,
        bodyRes = R.string.about_tagline,
        captionRes = R.string.hub_initials_hint,
        actionLabelRes = R.string.booking_join,
        actionUrlRes = R.string.booking_url,
    )
    private val application: Application = ApplicationProvider.getApplicationContext()
    private var dismissCount = 0
    private var largeText = false

    private fun render(
        releases: List<ReleaseNote> = pathNotes,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ) {
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides layoutDirection,
            ) {
                MaterialTheme {
                    WhatsNewBanner(
                        releases = releases,
                        userInitials = "OK",
                        timePattern = "h:mm a",
                        onDismiss = { dismissCount++ },
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        if (largeText) {
            val sheet = ShadowDialog.getLatestDialog().context.resources.configuration
            assertEquals(2f, sheet.fontScale)
        }
    }

    /** Doubles the text size. Fails if the sheet's window doesn't pick it up. */
    private fun useLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        largeText = true
    }

    private fun text(id: Int): String = application.getString(id)

    /** Matches [label] on the shown page, not on the invisible copies that size the pager. */
    private fun shown(label: String) = hasText(label) and !hasAnyAncestor(hasTestTag(WHATS_NEW_SIZER_TAG))

    private fun next() = composeTestRule.onNodeWithText("Next").performClick().also { composeTestRule.waitForIdle() }

    private fun systemBack() {
        composeTestRule.runOnIdle {
            (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun `first page shows Skip and Next but no Back`() {
        render()
        composeTestRule.onNodeWithText(text(FIRST_TITLE)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Skip").assertIsDisplayed()
        composeTestRule.onNodeWithText("Next").assertIsDisplayed()
        composeTestRule.onNodeWithText("Back").assertDoesNotExist()
    }

    @Test
    fun `Next moves to the second page, which shows Back`() {
        render()
        next()
        composeTestRule.onNodeWithText(text(SECOND_TITLE)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Back").assertIsDisplayed()
        composeTestRule.onNodeWithText("Skip").assertIsDisplayed()
    }

    @Test
    fun `Back returns to the first page`() {
        render()
        next()
        composeTestRule.onNodeWithText("Back").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(text(FIRST_TITLE)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Back").assertDoesNotExist()
    }

    @Test
    fun `last page shows Done and no Skip, and Done dismisses once`() {
        render()
        next()
        next()
        composeTestRule.onNodeWithText("Done").assertIsDisplayed()
        composeTestRule.onNodeWithText("Next").assertDoesNotExist()
        composeTestRule.onNodeWithText("Skip").assertDoesNotExist()
        composeTestRule.onNodeWithText("Done").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, dismissCount)
    }

    @Test
    fun `Skip dismisses once`() {
        render()
        composeTestRule.onNodeWithText("Skip").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, dismissCount)
    }

    @Test
    fun `a single note shows only Done`() {
        render(releases = listOf(linkNote))
        composeTestRule.onNodeWithText("Done").assertIsDisplayed()
        composeTestRule.onNodeWithText("Skip").assertDoesNotExist()
        composeTestRule.onNodeWithText("Back").assertDoesNotExist()
        composeTestRule.onNodeWithText("Next").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Page 1 of 1").assertDoesNotExist()
    }

    @Test
    fun `page dots read the position and follow the page`() {
        render()
        composeTestRule.onNodeWithContentDescription("Page 1 of 3").assertExists()
        next()
        composeTestRule.onNodeWithContentDescription("Page 2 of 3").assertExists()
    }

    @Test
    fun `swiping left moves to the next page`() {
        render()
        composeTestRule.onNodeWithTag(WHATS_NEW_PAGER_TAG).performTouchInput { swipeLeft() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Page 2 of 3").assertExists()
    }

    @Test
    fun `system back on a later page goes to the previous page without dismissing`() {
        render()
        next()
        systemBack()
        composeTestRule.onNodeWithContentDescription("Page 1 of 3").assertExists()
        assertEquals(0, dismissCount)
    }

    @Test
    fun `system back on the first page dismisses`() {
        render()
        systemBack()
        assertEquals(1, dismissCount)
    }

    @Test
    fun `feature page shows the menu path to its option`() {
        render()
        composeTestRule.onNode(shown("Find it in"), useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNode(shown("Make it yours"), useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNode(shown("App Icon"), useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `the path reads as one sentence to TalkBack`() {
        render()
        composeTestRule.onNode(hasText("Find it in") and hasText("App Icon")).assertExists()
    }

    @Test
    fun `the longest path wraps instead of clipping at large text`() {
        useLargeText()
        render()
        next()
        next()
        // The title and the last chip share the setting's name, so a label can match twice.
        assertLabelsInsideSheet(
            listOf(R.string.hub_accounts_and_settings, R.string.settings_section_sync, R.string.settings_change_notifications),
        )
    }

    @Test
    fun `every shipped path stays inside the sheet at large text`() {
        useLargeText()
        render(releases = ALL_RELEASE_NOTES)
        ALL_RELEASE_NOTES.forEachIndexed { page, note ->
            if (page > 0) next()
            assertLabelsInsideSheet(note.findInRes)
        }
    }

    /** Asserts each of [ids] is shown on the current page, with width, inside the sheet. */
    private fun assertLabelsInsideSheet(ids: List<Int>) {
        // mdpi, so one px is one dp.
        val sheetRight = composeTestRule.onNodeWithTag(WHATS_NEW_PAGER_TAG).getBoundsInRoot().right.value
        ids.forEach { id ->
            val nodes = composeTestRule.onAllNodes(shown(text(id)), useUnmergedTree = true).fetchSemanticsNodes()
            assertTrue("no node for ${text(id)}", nodes.isNotEmpty())
            nodes.forEach { node ->
                assertTrue("${text(id)} collapsed", node.boundsInRoot.width > 0f)
                assertTrue("${text(id)} runs past the sheet", node.boundsInRoot.right <= sheetRight + 1f)
            }
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h400dp-mdpi")
    fun `Done stays reachable on a short screen at large text`() {
        useLargeText()
        render(releases = listOf(linkNote))
        composeTestRule.onNodeWithText("Done").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, dismissCount)
    }

    @Test
    fun `a note without a path shows its link button and no path`() {
        render(releases = listOf(linkNote))
        composeTestRule.onNodeWithText(text(R.string.booking_join)).assertIsDisplayed()
        composeTestRule.onNode(shown("Find it in"), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `the link button opens the note's page in the browser`() {
        render(releases = listOf(linkNote))
        composeTestRule.onNodeWithText(text(R.string.booking_join)).performClick()

        val opened = shadowOf(application).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals(ExternalLinks.BOOKING, opened.dataString)
        assertEquals(0, dismissCount)
    }

    @Test
    fun `the link button does nothing when no app opens links`() {
        // Makes startActivity throw when nothing handles the intent, as on a phone with no browser.
        shadowOf(application).checkActivities(true)
        render(releases = listOf(linkNote))
        composeTestRule.onNodeWithText(text(R.string.booking_join)).performClick()
        composeTestRule.waitForIdle()

        assertNull(shadowOf(application).nextStartedActivity)
        composeTestRule.onNodeWithText("Done").assertIsDisplayed()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a long button label is not cut off at large text`() {
        useLargeText()
        render(releases = listOf(linkNote.copy(actionLabelRes = R.string.about_help_detail)))
        val label = text(R.string.about_help_detail)
        val layouts = mutableListOf<TextLayoutResult>()
        composeTestRule.onNode(shown(label), useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        assertFalse("$label is cut off", layouts.single().didOverflowHeight)
    }

    @Test
    fun `pages share one height while paging`() {
        render(releases = listOf(linkNote) + pathNotes)
        val first = composeTestRule.onNodeWithTag(WHATS_NEW_PAGER_TAG).getBoundsInRoot()
        next()
        val second = composeTestRule.onNodeWithTag(WHATS_NEW_PAGER_TAG).getBoundsInRoot()
        assertTrue(first.bottom - first.top > 0.dp)
        assertEquals(first.bottom - first.top, second.bottom - second.top)
    }

    @Test
    fun `Next keeps its place when Back appears`() {
        render()
        val onFirst = composeTestRule.onNodeWithText("Next").getBoundsInRoot()
        next()
        val onSecond = composeTestRule.onNodeWithText("Next").getBoundsInRoot()
        assertEquals(onFirst, onSecond)
    }

    @Test
    fun `sizing copies hold nothing a user can tap`() {
        render(releases = listOf(linkNote) + pathNotes)
        val tappable = composeTestRule.onAllNodes(
            hasAnyAncestor(hasTestTag(WHATS_NEW_SIZER_TAG)) and hasClickAction(),
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        assertTrue("sizing copies expose ${tappable.size} tappable nodes", tappable.isEmpty())
    }

    @Test
    fun `system back during the page animation returns to the page the user left`() {
        render()
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithText("Next").performClick()
        // A few frames in, before the scroll passes halfway.
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeByFrame()
        (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        assertEquals(0, dismissCount)
        composeTestRule.onNodeWithContentDescription("Page 1 of 3").assertExists()
    }

    @Test
    fun `next sits left of back in right-to-left layouts`() {
        render(layoutDirection = LayoutDirection.Rtl)
        next()
        val nextLeft = composeTestRule.onNodeWithText("Next").getBoundsInRoot().left
        val backLeft = composeTestRule.onNodeWithText("Back").getBoundsInRoot().left
        assertTrue(nextLeft < backLeft)
    }

    private companion object {
        val FIRST_TITLE = R.string.hub_widget_theme
        val SECOND_TITLE = R.string.share_availability_rail_label
    }
}
