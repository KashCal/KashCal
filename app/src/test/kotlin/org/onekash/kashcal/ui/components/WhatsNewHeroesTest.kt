package org.onekash.kashcal.ui.components

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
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
import org.onekash.kashcal.domain.whatsnew.WhatsNewHero
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalTime

/**
 * Tests the What's New illustrations ([WhatsNewHeroArt]): the frame each starts on with and
 * without motion ([initialHeroPhase], [heroMotionEnabled]), the sample booking page's times and
 * which one gets picked, that it fits its frame, and that TalkBack reads none of it.
 *
 * Runs under Robolectric with native graphics so text has its real size (the fit tests measure
 * it); run the class alone given the repo's multi-class native-crash flake.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h9999dp-mdpi")
class WhatsNewHeroesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun render(timePattern: String = "h:mm a", fontScale: Float = 1f, frameWidth: Dp = 312.dp) {
        composeTestRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                MaterialTheme {
                    // By default the frame the banner draws an illustration in on a 360dp screen.
                    Box(modifier = Modifier.size(frameWidth, 188.dp).testTag(FRAME)) {
                        WhatsNewHeroArt(
                            hero = WhatsNewHero.BOOKING,
                            timePattern = timePattern,
                            playing = true,
                            motionEnabled = false,
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    private fun node(text: String) = composeTestRule.onNodeWithText(text, useUnmergedTree = true)

    /**
     * Returns true when part of [text] isn't drawn: ellipsized, or wrapped past its last line.
     * didOverflowWidth isn't used: a wrap-content text can report a sub-pixel overflow.
     */
    private fun overflows(text: String): Boolean {
        val layouts = mutableListOf<TextLayoutResult>()
        node(text).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        val layout = layouts.single()
        val last = layout.lineCount - 1
        return layout.isLineEllipsized(last) || layout.getLineEnd(last, visibleEnd = true) < text.length
    }

    @Test
    fun `without motion an illustration starts on its end frame`() {
        assertEquals(HeroPhase.END, initialHeroPhase(motionEnabled = false))
        assertEquals(HeroPhase.START, initialHeroPhase(motionEnabled = true))
    }

    @Test
    fun `motion follows the system animator duration scale`() {
        val resolver = context.contentResolver
        assertTrue(heroMotionEnabled(resolver))
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        assertFalse(heroMotionEnabled(resolver))
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        assertTrue(heroMotionEnabled(resolver))
    }

    @Test
    fun `the booking page lists its times in the 12-hour format`() {
        render()
        node(context.getString(R.string.whats_new_v860_sample_heading)).assertExists()
        TIMES_12H.forEach { node(it).assertExists() }
    }

    @Test
    fun `the booking page lists its times in the 24-hour format`() {
        render(timePattern = "HH:mm")
        TIMES_24H.forEach { node(it).assertExists() }
    }

    @Test
    fun `the booking page starts with no time picked and ends with 1 PM picked`() {
        assertNull(bookingArtPick(0))
        assertEquals(LocalTime.of(13, 0), bookingArtPick(BOOKING_ART_FRAMES.lastIndex))
        assertTrue(bookingArtPick(BOOKING_ART_FRAMES.lastIndex) in BOOKING_ART_TIMES)
    }

    @Test
    fun `TalkBack reads none of the booking page`() {
        render()
        composeTestRule.onNodeWithText(context.getString(R.string.whats_new_v860_sample_heading)).assertDoesNotExist()
        TIMES_12H.forEach { composeTestRule.onNodeWithText(it).assertDoesNotExist() }
    }

    @Test
    fun `the booking page fits its frame`() {
        assertBookingPageFits(TIMES_12H)
    }

    @Test
    fun `the booking page fits its frame at large text`() {
        assertBookingPageFits(TIMES_12H, fontScale = 2f)
    }

    @Test
    @Config(qualifiers = "de-w360dp-h9999dp-mdpi")
    fun `the booking page fits its frame in German`() {
        assertBookingPageFits(TIMES_24H, timePattern = "HH:mm")
    }

    @Test
    fun `on a narrow phone the booking page keeps a margin inside its frame`() {
        // The frame on a 320dp screen.
        assertBookingPageFits(TIMES_12H, frameWidth = 272.dp)
        val frame = composeTestRule.onNodeWithTag(FRAME).fetchSemanticsNode().boundsInRoot
        val rightTime = node("10:30 AM").fetchSemanticsNode().boundsInRoot
        // 4dp inside the time, 12dp inside the page, then at least 8dp of the frame's tint.
        assertTrue("page touches the frame's edge: $rightTime in $frame", rightTime.right <= frame.right - 24f)
    }

    private fun assertBookingPageFits(
        times: List<String>,
        timePattern: String = "h:mm a",
        fontScale: Float = 1f,
        frameWidth: Dp = 312.dp,
    ) {
        render(timePattern, fontScale, frameWidth)
        val frame = composeTestRule.onNodeWithTag(FRAME).fetchSemanticsNode().boundsInRoot
        (times + context.getString(R.string.whats_new_v860_sample_heading)).forEach { text ->
            val bounds = node(text).fetchSemanticsNode().boundsInRoot
            assertTrue("$text is outside $frame: $bounds", bounds.top >= frame.top && bounds.bottom <= frame.bottom)
            assertTrue("$text is outside $frame: $bounds", bounds.left >= frame.left && bounds.right <= frame.right)
            assertFalse("$text is cut off", overflows(text))
        }
    }

    private companion object {
        const val FRAME = "frame"
        val TIMES_12H = listOf("9:00 AM", "10:30 AM", "1:00 PM", "2:30 PM", "3:15 PM", "4:00 PM")
        val TIMES_24H = listOf("09:00", "10:30", "13:00", "14:30", "15:15", "16:00")
    }
}
