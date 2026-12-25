package org.onekash.kashcal.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.LinkAnnotation
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.util.ExternalLinks
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Compose tests for [MoreAppsSheet]: its heading and the link on the company's name, the site
 * each app's row opens, each row as one button that says it opens the browser, the line shown
 * when no app opens a link, and the rows on a short screen. Run the class alone: Robolectric runs
 * of more than one class hit a native crash.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
class MoreAppsSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val opened = mutableListOf<String>()
    private var linkOpens = true
    private val heading = hasText("More from OneKash Labs") and isHeading()

    private fun show(motionEnabled: Boolean = true) {
        composeTestRule.setContent {
            MaterialTheme {
                MoreAppsSheet(
                    onDismiss = {},
                    motionEnabled = motionEnabled,
                    onOpenLink = { url -> opened += url; linkOpens },
                )
            }
        }
    }

    @Test
    fun `the sheet names the company and its two other apps`() {
        show()

        composeTestRule.onNode(heading).assertExists()
        composeTestRule.onNodeWithText("KashPass").assertExists()
        composeTestRule.onNodeWithText("Your KeePass vault, with no internet access").assertExists()
        composeTestRule.onNodeWithText("KashCake").assertExists()
        composeTestRule.onNodeWithText("Birthday reminders from your contacts").assertExists()
    }

    @Test
    fun `each row opens its app's site and the heading's link opens the company's`() {
        show()

        composeTestRule.onNodeWithText("KashPass").performClick()
        composeTestRule.onNodeWithText("KashCake").performClick()
        composeTestRule.onNode(heading).performFirstLinkClick()

        assertEquals(
            listOf("https://kashpass.onekash.org/", "https://kashcake.onekash.org/", "https://onekash.org/"),
            opened,
        )
        assertEquals(listOf(ExternalLinks.KASHPASS, ExternalLinks.KASHCAKE, ExternalLinks.ONEKASH_LABS), opened)
    }

    @Test
    fun `each row is one button that says it opens the browser`() {
        show()

        for ((title, detail) in listOf(
            "KashPass" to "Your KeePass vault, with no internet access",
            "KashCake" to "Birthday reminders from your contacts",
        )) {
            composeTestRule.onNode(
                hasClickAction() and
                    hasContentDescription("$title, $detail, Opens in browser") and
                    SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
            ).assertExists()
        }
    }

    @Test
    fun `a link no app opens says so until a link opens`() {
        linkOpens = false
        show()
        val liveRegion =
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        composeTestRule.onNode(liveRegion).assertExists()

        composeTestRule.onNode(heading).performFirstLinkClick()
        composeTestRule.onNode(liveRegion and hasText("No app can open this link.")).assertExists()

        linkOpens = true
        composeTestRule.onNodeWithText("KashCake").performClick()
        composeTestRule.onNodeWithText("No app can open this link.").assertDoesNotExist()
    }

    @Test
    fun `with motion off the sheet shows the same content`() {
        show(motionEnabled = false)

        composeTestRule.onNode(heading).assertIsDisplayed()
        composeTestRule.onNodeWithText("KashCake").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h420dp-mdpi")
    fun `on a short screen the last row can be scrolled to`() {
        show(motionEnabled = false)

        composeTestRule.onNodeWithText("KashCake").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `Kash and the app icons add nothing for TalkBack to read`() {
        show()
        composeTestRule.assertNoImageForTalkBack()
    }

    @Test
    fun `the link covers the name alone wherever a language puts it`() {
        val link = LinkAnnotation.Clickable("name", linkInteractionListener = null)
        listOf("More from OneKash Labs", "OneKash Labs: more apps").forEach { text ->
            val linked = linkedText(text, name = "OneKash Labs", link = link)

            assertEquals(text, linked.text)
            val range = linked.getLinkAnnotations(0, linked.length).single()
            assertEquals("OneKash Labs", text.substring(range.start, range.end))
        }
    }
}
