package org.onekash.kashcal.ui.components.pickers

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAncestors
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.preferences.KashCalDataStore
import org.onekash.kashcal.widget.WidgetColorSource
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * A screen reader reads every color swatch as a named radio choice in one group: the tag color
 * sheet, the calendar color panel, the event form's panel and both accent sheets name each color
 * ("Tomato") or default ("Calendar default", "KashCal Teal"), and report whether it is selected.
The grid keeps its centered layout.
 * Run the class alone: Robolectric runs of more than one class hit a native crash.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
class SwatchAccessibilityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val teal = 0xFF008080.toInt()
    private val tomato = 0xFFFF6347.toInt()
    private val royalBlue = 0xFF4169E1.toInt()
    private val dimGray = 0xFF696969.toInt()

    @Before
    fun pinLocale() = Locale.setDefault(Locale.US)

    private fun render(sheet: @Composable () -> Unit) {
        composeTestRule.setContent { MaterialTheme { sheet() } }
    }

    private fun swatch(argb: Int) = composeTestRule.onNodeWithTag(swatchTestTag(argb))

    private fun defaultSwatch() = composeTestRule.onNodeWithTag(DEFAULT_SWATCH_TEST_TAG)

    private val isRadioButton =
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    private fun assertTomatoNamed(sheet: @Composable () -> Unit) {
        render(sheet)
        swatch(tomato).assert(hasContentDescription("Tomato"))
    }

    @Composable
    private fun accentSheet(selectedArgb: Int = teal, useDynamic: Boolean = false) =
        AccentColorSheet(
            selectedArgb = selectedArgb,
            useDynamic = useDynamic,
            onColorSelected = {},
            onUseDynamic = {},
            onDismiss = {},
        )

    @Composable
    private fun widgetSheet(
        source: WidgetColorSource = WidgetColorSource.SEED,
        selectedArgb: Int = teal,
    ) =
        WidgetAccentColorSheet(
            source = source,
            selectedArgb = selectedArgb,
            onFollowApp = {},
            onUseDynamic = {},
            onColorSelected = {},
            onDismiss = {},
        )

    @Composable
    private fun eventPanel(selectedArgb: Int?) =
        EventColorPalettePanel(
            selectedArgb = selectedArgb,
            calendarDefaultArgb = teal,
            expanded = true,
            onColorSelected = {},
            onCollapse = {},
        )

    @Test
    fun `tag color sheet names its swatches`() = assertTomatoNamed {
        ColorPaletteSheet(selectedArgb = teal, onColorSelected = {}, onDismiss = {})
    }

    @Test
    fun `calendar color panel names its swatches`() = assertTomatoNamed {
        ColorPalettePanel(
            selectedArgb = teal,
            expanded = true,
            onColorSelected = {},
            onCollapse = {},
        )
    }

    @Test
    fun `event form panel names its swatches`() =
        assertTomatoNamed { eventPanel(selectedArgb = teal) }

    @Test
    fun `app accent sheet names its swatches`() = assertTomatoNamed { accentSheet() }

    @Test
    fun `widget accent sheet names its swatches`() = assertTomatoNamed { widgetSheet() }

    @Test
    fun `event form panel names its default swatch`() {
        render { eventPanel(selectedArgb = teal) }
        defaultSwatch().assert(hasContentDescription("Calendar default"))
    }

    @Test
    fun `app accent sheet names its default swatch`() {
        render { accentSheet() }
        defaultSwatch().assert(hasContentDescription("KashCal Teal"))
    }

    @Test
    fun `widget accent sheet names its default swatch`() {
        render { widgetSheet() }
        defaultSwatch().assert(hasContentDescription("KashCal Teal"))
    }

    @Test
    fun `the picked swatch is a selected radio choice and the others are not`() {
        render { accentSheet(selectedArgb = tomato) }
        swatch(tomato).assert(isRadioButton).assertIsSelected()
        swatch(royalBlue).assert(isRadioButton).assertIsNotSelected()
    }

    @Test
    fun `the default swatch is selected when the event uses the calendar color`() {
        render { eventPanel(selectedArgb = null) }
        defaultSwatch().assert(isRadioButton).assertIsSelected()
    }

    @Test
    fun `no swatch is selected while the app accent follows the wallpaper`() {
        render { accentSheet(selectedArgb = tomato, useDynamic = true) }
        swatch(tomato).assertIsNotSelected()
    }

    @Test
    fun `no swatch is selected while the widget follows the app`() {
        render { widgetSheet(source = WidgetColorSource.FOLLOW_APP, selectedArgb = tomato) }
        swatch(tomato).assertIsNotSelected()
    }

    @Test
    fun `no swatch is selected while the widget follows the wallpaper`() {
        render { widgetSheet(source = WidgetColorSource.DYNAMIC, selectedArgb = tomato) }
        swatch(tomato).assertIsNotSelected()
    }

    @Test
    fun `the default swatch is selected when the accent is the brand color`() {
        render { accentSheet(selectedArgb = KashCalDataStore.ACCENT_SEED_DEFAULT) }
        defaultSwatch().assert(isRadioButton).assertIsSelected()
    }

    @Test
    fun `the selected swatch reads its name only`() {
        render { accentSheet(selectedArgb = tomato) }
        swatch(tomato).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Tomato"))
        )
    }

    @Test
    fun `the swatches form one selectable group`() {
        render { accentSheet() }
        val group = groupOf(swatch(tomato))
        assertEquals("default swatch", group, groupOf(defaultSwatch()))
        assertEquals("last swatch", group, groupOf(swatch(dimGray)))
    }

    /** Returns the id of the nearest selectable group above [node]; fails when there is none. */
    private fun groupOf(node: SemanticsNodeInteraction): Int =
        node.onAncestors()
            .filter(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))
            .onFirst()
            .fetchSemanticsNode()
            .id

    @Test
    fun `the more colors link sits outside the swatch group`() {
        render { accentSheet() }
        composeTestRule.onNodeWithText("More colors").onAncestors()
            .filter(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))
            .assertCountEquals(0)
    }

    @Test
    fun `the swatch rows stay centered`() {
        render { accentSheet() }
        // 24dp grid padding, then a 272dp row centered in the remaining 312dp ((312 - 272) / 2),
        // then the default swatch (56dp) and one gap (16dp) before Tomato.
        assertEquals(116.dp, swatch(tomato).getUnclippedBoundsInRoot().left)
    }
}
