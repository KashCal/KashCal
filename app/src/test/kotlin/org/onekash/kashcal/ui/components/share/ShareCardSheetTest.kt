package org.onekash.kashcal.ui.components.share

import android.content.Intent
import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.domain.share.DateChipText
import org.onekash.kashcal.domain.share.ShareCardRenderer
import org.onekash.kashcal.domain.share.ShareCardStyle
import org.onekash.kashcal.domain.share.StripePosition
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.io.IOException

/**
 * Tests what Send does to [ShareCardSheet]: the chooser opens and the sheet closes, or a failure
 * toasts and the sheet stays for a retry. Runs under Robolectric; run the class alone given the
 * repo's multi-class native-crash flake.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h9999dp-mdpi")
class ShareCardSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private var dismissed = 0

    private fun render(png: Result<Uri>) {
        val renderer: ShareCardRenderer = mockk()
        coEvery { renderer.writePng(any(), any(), any()) } returns png
        composeTestRule.setContent {
            MaterialTheme {
                ShareCardSheet(
                    title = "Brunch at Sam's",
                    location = null,
                    timeRangeText = "11:30 AM - 1:00 PM",
                    dateChip = DateChipText.Single("31", "MAY", "SUN"),
                    stripe = StripePosition.Hidden,
                    stripeLabels = ShareCardFixtures.labels12h,
                    isAllDay = false,
                    isMultiDay = false,
                    multiDayRangeText = null,
                    selectedStyle = ShareCardStyle.Standard,
                    onStyleChange = {},
                    onDismiss = { dismissed++ },
                    renderer = renderer,
                    fileNameHint = "brunch",
                )
            }
        }
        composeTestRule.waitForIdle()
    }

    private fun send() {
        composeTestRule.onNodeWithText("Send").performClick()
        composeTestRule.waitForIdle()
    }

    @Test
    fun `Send opens the chooser and closes the sheet`() {
        render(Result.success(Uri.parse("content://org.onekash.kashcal.fileprovider/share/brunch.png")))
        send()
        val started = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, started?.action)
        assertEquals(1, dismissed)
    }

    @Test
    fun `a failed image shows the toast and keeps the sheet`() {
        render(Result.failure(IOException("disk full")))
        send()
        assertEquals("Could not share card", ShadowToast.getTextOfLatestToast())
        assertNull(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity)
        assertEquals(0, dismissed)
    }
}
