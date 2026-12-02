package org.onekash.kashcal.ui.components.recap

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.domain.recap.RecapPage
import org.onekash.kashcal.domain.recap.RepeatCount
import org.onekash.kashcal.domain.recap.YearRecap
import org.onekash.kashcal.domain.recap.YearRecapFixtures
import org.onekash.kashcal.domain.share.ShareCardRenderer
import org.onekash.kashcal.testutil.ARABIC_DIGITS
import org.onekash.kashcal.testutil.WithLocale
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.LocalDate

/** Runs under Robolectric; run the class alone given the repo's multi-class native-crash flake. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h9999dp-mdpi")
class YearRecapSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private var dismissed = 0
    private var supported = 0
    private var syncSettings = 0

    private fun render(
        recap: YearRecap = YearRecapFixtures.full(),
        fontScale: Float = 1f,
        renderer: ShareCardRenderer = ShareCardRenderer(),
    ) {
        composeTestRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                MaterialTheme {
                    YearRecapSheet(
                        recap = recap,
                        timePattern = "h:mm a",
                        renderer = renderer,
                        onDismiss = { dismissed++ },
                        onSupport = { supported++ },
                        onOpenSyncSettings = { syncSettings++ },
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    /** Matches [label] on the shown page, not on the invisible copies that size the pager. */
    private fun shown(label: String, substring: Boolean = false) =
        hasText(label, substring = substring) and !hasAnyAncestor(hasTestTag(YEAR_RECAP_SIZER_TAG))

    private fun assertShown(label: String, substring: Boolean = false) =
        composeTestRule.onNode(shown(label, substring), useUnmergedTree = true).assertExists()

    private fun assertNotShown(label: String, substring: Boolean = false) =
        composeTestRule.onNode(shown(label, substring), useUnmergedTree = true).assertDoesNotExist()

    private fun tap(label: String) {
        composeTestRule.onNode(shown(label), useUnmergedTree = true).performScrollTo().performClick()
        composeTestRule.waitForIdle()
    }

    private fun next(times: Int = 1) = repeat(times) { tap(if (it == 0 && pageIsCover()) "Start" else "Next") }

    private fun pageIsCover(): Boolean =
        composeTestRule.onAllNodes(shown("Start"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun systemBack() {
        composeTestRule.runOnIdle {
            (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()
    }

    private fun hasDescription(text: String) = SemanticsMatcher("description contains $text") { node ->
        node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }.any { text in it }
    }

    @Test
    fun `dots count only the pages the recap has`() {
        render(YearRecapFixtures.full().copy(pages = listOf(RecapPage.COVER, RecapPage.HOURS, RecapPage.PERSONA, RecapPage.LAST)))
        composeTestRule.onNode(hasDescription("Page 1 of 4")).assertExists()
    }

    @Test
    fun `cover shows the year and no stats`() {
        render()
        assertShown("Your 2026")
        assertShown("A look back at your year")
        assertNotShown("1,236")
        assertShown("Skip")
    }

    @Test
    fun `skip and back on the cover dismiss`() {
        render()
        tap("Skip")
        assertEquals(1, dismissed)
        systemBack()
        assertEquals(2, dismissed)
    }

    @Test
    fun `back on a later page goes to the previous page`() {
        render()
        next()
        assertShown("That's more than 51 days")
        systemBack()
        assertEquals(0, dismissed)
        assertShown("A look back at your year")
    }

    @Test
    fun `hours page counts hours and mentions the rest of December`() {
        render(YearRecapFixtures.full().copy(includesPlannedDays = true))
        next()
        assertShown("1,236")
        assertShown("hours on your calendar")
        assertShown("864 events")
        assertShown("That's more than 51 days")
        assertShown("Including the rest of December.")
    }

    @Test
    fun `hours page after the year has no December line`() {
        render(YearRecapFixtures.full().copy(includesPlannedDays = false))
        next()
        assertNotShown("Including the rest of December.")
    }

    @Test
    fun `exact days of hours say more than one day less`() {
        render(YearRecapFixtures.full().copy(timedMinutes = 48L * 60))
        next()
        assertShown("That's more than 1 day")
    }

    @Test
    fun `exactly one day of hours has no days line`() {
        render(YearRecapFixtures.full().copy(timedMinutes = 24L * 60))
        next()
        assertNotShown("That's more than", substring = true)
    }

    @Test
    fun `under a day of hours has no days line`() {
        render(YearRecapFixtures.full().copy(timedMinutes = 20 * 60))
        next()
        assertNotShown("That's more than", substring = true)
    }

    @Test
    fun `a short history says since when and offers sync settings`() {
        render(YearRecapFixtures.full().copy(sinceDate = LocalDate.of(2026, 6, 4), includesPlannedDays = true))
        next()
        assertShown("hours since June 4")
        assertShown("Including the rest of December.")
        assertShown("Your sync history starts on June 4.")
        tap("Sync settings")
        assertEquals(1, syncSettings)
    }

    @Test
    fun `top calendar and busiest month pages show their facts`() {
        render()
        next(2)
        assertShown("41%")
        assertShown("Most of your time went to Work")
        assertShown("Family was next, at 27%.")
        composeTestRule.onNode(hasDescription("Work 41%")).assertExists()
        next()
        assertShown("March was your busiest month")
        assertShown("Your busiest day: Tuesday, March 17, 9 events.")
        composeTestRule.onNode(hasDescription("March 112")).assertExists()
    }

    @Test
    fun `persona page shows the persona and its line`() {
        render()
        next(4)
        assertShown("Early bird")
        assertShown("64 days started before 8:00 AM")
    }

    @Test
    fun `repeats show the title and count only`() {
        val gym = YearRecapFixtures.full().copy(topRepeats = listOf(RepeatCount("Gym", 94), RepeatCount("Piano", 41)))
        render(gym)
        next(5)
        assertShown("Gym, 94 times")
        assertShown("Then Piano, 41 times.")
        assertNotShown("🏋", substring = true)
        composeTestRule.onNode(hasDescription("Gym 94")).assertExists()
    }

    @Test
    fun `free days page shows the count and the longest stretch`() {
        render()
        next(6)
        assertShown("97 days to yourself")
        assertShown("The longest stretch: Aug 3 to Aug 11.")
    }

    @Test
    fun `free days page leaves out the stretch when there is none`() {
        renderPage(RecapPage.FREE_DAYS, YearRecapFixtures.full().copy(longestFreeRun = null))
        assertShown("97 days to yourself")
        assertNotShown("The longest stretch", substring = true)
    }

    @Test
    fun `last page has the card, share, the support row and done`() {
        render()
        next(7)
        assertShown("Here's to 2027")
        assertShown("Share")
        assertShown("Made on your phone, not a server")
        assertShown("No ads, no tracking. Help keep KashCal that way.")
        // The hidden Skip keeps its space but is cleared from the merged tree, as in What's New.
        composeTestRule.onNodeWithText("Skip").assertDoesNotExist()
        tap("Made on your phone, not a server")
        assertEquals(1, supported)
        assertEquals(0, dismissed)
        tap("Done")
        assertEquals(1, dismissed)
    }

    @Test
    fun `one busiest-day event uses the singular`() {
        render(YearRecapFixtures.full().copy(busiestDay = org.onekash.kashcal.domain.recap.BusiestDay(LocalDate.of(2026, 3, 17), 1)))
        next(3)
        assertShown("Your busiest day: Tuesday, March 17, 1 event.")
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h400dp-mdpi")
    fun `share, the support row and done stay reachable on a short screen at large text`() {
        render(fontScale = 2f)
        next(7)
        composeTestRule.onNode(shown("Share"), useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        tap("Made on your phone, not a server")
        assertEquals(1, supported)
        tap("Done")
        assertEquals(1, dismissed)
    }

    @Test
    fun `Share opens the chooser and keeps the sheet open`() {
        val renderer: ShareCardRenderer = mockk()
        coEvery { renderer.writePng(any(), any(), any()) } returns
            Result.success(Uri.parse("content://org.onekash.kashcal.fileprovider/share/year-2026.png"))
        render(renderer = renderer)
        next(7)
        tap("Share")
        val started = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, started?.action)
        assertEquals(0, dismissed)
    }

    @Test
    fun `an unnamed top calendar keeps its name off the page`() {
        val recap = YearRecapFixtures.full()
        val hidden = recap.calendarShares.mapIndexed { i, s -> if (i == 0) s.copy(name = "user@example.test", showsName = false) else s }
        render(recap.copy(calendarShares = hidden))
        next(2)
        assertShown("Most of your time went to one calendar")
        assertNotShown("user@example.test", substring = true)
    }

    /** Draws one page and the header label outside the sheet's window, so [WithLocale] reaches. */
    private fun renderPage(page: RecapPage, recap: YearRecap = YearRecapFixtures.full(), localeTag: String? = null) {
        composeTestRule.setContent {
            MaterialTheme {
                WithLocale(localeTag) {
                    Column {
                        RecapHeaderLabel(page, recap)
                        RecapPageContent(page, recap, "h:mm a", RecapPageActions({}, {}, {})) {}
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun `the cover writes the year in the locale's digits`() {
        renderPage(RecapPage.COVER, localeTag = ARABIC_DIGITS)
        composeTestRule.onNodeWithText("Your ٢٠٢٦").assertExists()
    }

    @Test
    fun `the header label and last page write years in the locale's digits`() {
        renderPage(RecapPage.LAST, localeTag = ARABIC_DIGITS)
        composeTestRule.onNodeWithText("YOUR ٢٠٢٦").assertExists()
        composeTestRule.onNodeWithText("Here's to ٢٠٢٧").assertExists()
    }

    @Test
    fun `TalkBack lists write counts with the locale's grouping`() {
        val recap = YearRecapFixtures.full()
        val counts = recap.monthlyCounts.toMutableList().also { it[2] = 1234 }
        renderPage(RecapPage.BUSIEST_MONTH, recap.copy(monthlyCounts = counts))
        composeTestRule.onNode(hasDescription("March 1,234")).assertExists()
    }

    @Test
    fun `the repeat list reads counts with the locale's grouping`() {
        val recap = YearRecapFixtures.full()
        val repeats = listOf(RepeatCount("Team standup", 1234)) + recap.topRepeats.drop(1)
        renderPage(RecapPage.REPEATS, recap.copy(topRepeats = repeats))
        composeTestRule.onNode(hasDescription("Team standup 1,234")).assertExists()
    }
}
