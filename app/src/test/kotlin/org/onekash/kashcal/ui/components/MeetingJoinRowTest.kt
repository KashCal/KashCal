package org.onekash.kashcal.ui.components

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.domain.meeting.MeetingLink
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], qualifiers = "w360dp-h720dp-mdpi")
class MeetingJoinRowTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val link = MeetingLink(
        url = "https://teams.microsoft.com/l/meetup-join/19%3ameeting_x%40thread.v2/0",
        platformName = "Microsoft Teams",
        host = "teams.microsoft.com",
    )

    private val opened = mutableListOf<String>()

    private fun show(isJoinNow: Boolean = false) {
        composeTestRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalUriHandler provides object : UriHandler {
                    override fun openUri(uri: String) {
                        opened += uri
                    }
                }) {
                    MeetingJoinRow(link = link, isJoinNow = { isJoinNow })
                }
            }
        }
    }

    @Test
    fun `shows the name and host and never the url`() {
        show()

        composeTestRule.onAllNodes(hasText("Microsoft Teams")).assertCountEquals(1)
        composeTestRule.onAllNodes(hasText("teams.microsoft.com")).assertCountEquals(1)
        composeTestRule.onAllNodes(hasText("https://", substring = true)).assertCountEquals(0)
        composeTestRule.onNodeWithContentDescription("Microsoft Teams, teams.microsoft.com").assertExists()
    }

    @Test
    fun `join opens the meeting url`() {
        show()

        composeTestRule.onNodeWithContentDescription("Join Microsoft Teams").performClick()

        assertEquals(listOf(link.url), opened)
    }

    @Test
    fun `join is filled only while it is time to join`() {
        show(isJoinNow = true)

        composeTestRule.onAllNodesWithTag(MEETING_JOIN_FILLED_TAG).assertCountEquals(1)
        composeTestRule.onAllNodesWithTag(MEETING_JOIN_TONAL_TAG).assertCountEquals(0)
    }

    @Test
    fun `join is tonal outside the window`() {
        show(isJoinNow = false)

        composeTestRule.onAllNodesWithTag(MEETING_JOIN_TONAL_TAG).assertCountEquals(1)
        composeTestRule.onAllNodesWithTag(MEETING_JOIN_FILLED_TAG).assertCountEquals(0)
    }

    @Test
    fun `copy and join are 48dp targets at least 4dp apart`() {
        show()

        val copy = composeTestRule.onNodeWithContentDescription("Copy link").fetchSemanticsNode()
        val join = composeTestRule.onNodeWithTag(MEETING_JOIN_TONAL_TAG).fetchSemanticsNode()
        // mdpi: one pixel per dp.
        assertTrue("copy ${copy.touchBoundsInRoot}", copy.touchBoundsInRoot.height >= 48f && copy.touchBoundsInRoot.width >= 48f)
        assertTrue("join ${join.touchBoundsInRoot}", join.touchBoundsInRoot.height >= 48f)
        assertTrue("gap ${join.boundsInRoot.left - copy.boundsInRoot.right}", join.boundsInRoot.left - copy.boundsInRoot.right >= 4f)
    }

    @Test
    @Config(sdk = [33])
    fun `copy marks the link sensitive and shows no toast on Android 13 and later`() {
        show()

        composeTestRule.onNodeWithContentDescription("Copy link").performClick()
        composeTestRule.waitForIdle()

        val clip = clipboard().primaryClip!!
        assertEquals(link.url, clip.getItemAt(0).text.toString())
        assertTrue(clip.description.extras!!.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
        assertNull(ShadowToast.getTextOfLatestToast())
    }

    @Test
    @Config(sdk = [32])
    fun `copy shows a toast on Android 12`() {
        show()

        composeTestRule.onNodeWithContentDescription("Copy link").performClick()
        composeTestRule.waitForIdle()

        assertEquals(link.url, clipboard().primaryClip!!.getItemAt(0).text.toString())
        assertEquals("Link copied", ShadowToast.getTextOfLatestToast())
    }

    private fun clipboard(): ClipboardManager =
        ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
}
