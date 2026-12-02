package org.onekash.kashcal.ui.components.recap

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.domain.recap.Persona
import org.onekash.kashcal.domain.recap.PersonaResult
import org.onekash.kashcal.domain.recap.RecapPage
import org.onekash.kashcal.domain.recap.YearRecap
import org.onekash.kashcal.domain.recap.YearRecapFixtures
import org.onekash.kashcal.testutil.ARABIC_DIGITS
import org.onekash.kashcal.testutil.WithLocale
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w480dp-h900dp-mdpi")
class YearRecapCardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun show(recap: YearRecap, fontScale: Float = 1f, dark: Boolean = false, localeTag: String? = null) {
        composeTestRule.setContent {
            val theme = if (dark) darkColorScheme() else MaterialTheme.colorScheme
            MaterialTheme(colorScheme = theme) {
                WithLocale(localeTag) {
                    CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                        YearRecapCard(recap, timePattern = "h:mm a")
                    }
                }
            }
        }
    }

    @Test
    fun `the year uses the locale's digits`() {
        show(YearRecapFixtures.full(), localeTag = ARABIC_DIGITS)
        composeTestRule.onNodeWithText("MY ٢٠٢٦").assertExists()
    }

    @Test
    fun `tiles in a row share one height`() {
        show(YearRecapFixtures.full())
        val heights = (0..3).map {
            composeTestRule.onNodeWithTag(yearRecapTileTag(it), useUnmergedTree = true).fetchSemanticsNode().size.height
        }
        assertEquals(heights[0], heights[1])
        assertEquals(heights[2], heights[3])
    }

    @Test
    fun `shows the year, persona, evidence and the four tiles`() {
        show(YearRecapFixtures.full())
        composeTestRule.onNodeWithText("MY 2026").assertExists()
        composeTestRule.onNodeWithText("Early bird").assertExists()
        composeTestRule.onNodeWithText("64 days started before 8:00 AM").assertExists()
        composeTestRule.onNodeWithText("1,236").assertExists()
        composeTestRule.onNodeWithText("hours").assertExists()
        composeTestRule.onNodeWithText("864 events").assertExists()
        composeTestRule.onNodeWithText("Work").assertExists()
        composeTestRule.onNodeWithText("top calendar, 41%").assertExists()
        composeTestRule.onNodeWithText("March").assertExists()
        composeTestRule.onNodeWithText("busiest month").assertExists()
        composeTestRule.onNodeWithText("97").assertExists()
        composeTestRule.onNodeWithText("days to yourself").assertExists()
        composeTestRule.onNodeWithText("KashCal").assertExists()
    }

    @Test
    fun `a tile whose page was left out is not shown`() {
        val pages = listOf(RecapPage.COVER, RecapPage.HOURS, RecapPage.PERSONA, RecapPage.LAST)
        show(YearRecapFixtures.full().copy(pages = pages, persona = PersonaResult(Persona.FREE_SPIRIT, 70)))
        composeTestRule.onNodeWithText("top calendar, 41%").assertDoesNotExist()
        composeTestRule.onNodeWithText("busiest month").assertDoesNotExist()
        composeTestRule.onNodeWithText("days to yourself").assertDoesNotExist()
        composeTestRule.onNodeWithText("864 events").assertExists()
    }

    @Test
    fun `no event title appears on the card`() {
        show(YearRecapFixtures.full())
        composeTestRule.onNodeWithText("Team standup", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Swim practice", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a calendar named like its account shows a neutral label`() {
        val recap = YearRecapFixtures.full()
        val hidden = recap.calendarShares.mapIndexed { i, s ->
            if (i == 0) s.copy(name = "user@example.test", showsName = false) else s
        }
        show(recap.copy(calendarShares = hidden))
        composeTestRule.onNodeWithText("user@example.test", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("41%").assertExists()
        composeTestRule.onNodeWithText("top calendar").assertExists()
    }

    @Test
    fun `an event-only year shows the event count in the hours tile`() {
        show(YearRecapFixtures.full().copy(timedMinutes = 0, timedEventCount = 0, eventCount = 12, hoursEventCountOnly = true))
        composeTestRule.onNodeWithText("12").assertExists()
        composeTestRule.onNodeWithText("events").assertExists()
    }

    @Test
    fun `the card keeps its size and type at large font and in dark theme`() {
        show(YearRecapFixtures.full(), fontScale = 2f, dark = true)
        composeTestRule.onNodeWithTag(YEAR_RECAP_CARD_TAG)
            .assertWidthIsEqualTo(420.dp)
            .assertHeightIsEqualTo(525.dp)
        composeTestRule.onNodeWithText("Early bird").assertHeightIsEqualTo(56.dp)
    }

    @Test
    fun `steady has a line without a number`() {
        show(YearRecapFixtures.full().copy(persona = PersonaResult(Persona.STEADY, 10)))
        composeTestRule.onNodeWithText("Steady").assertExists()
        composeTestRule.onNodeWithText("Every month close to your usual").assertExists()
    }

    @Test
    fun `the card shows Kash as decoration only`() {
        show(YearRecapFixtures.full())
        composeTestRule.onNodeWithTag(YEAR_RECAP_CARD_KASH_TAG).assertExists()
        composeTestRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription))
            .fetchSemanticsNodes()
            .let { assertEquals("content descriptions", 0, it.size) }
    }

    @Test
    fun `sprinter names the month its ratio was measured on`() {
        show(YearRecapFixtures.full().copy(busiestMonth = 12, persona = PersonaResult(Persona.SPRINTER, 25, month = 11)))
        composeTestRule.onNodeWithText("November was 2.5 times your usual month").assertExists()
    }
}
