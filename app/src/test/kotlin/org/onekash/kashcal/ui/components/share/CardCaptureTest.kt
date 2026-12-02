package org.onekash.kashcal.ui.components.share

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.domain.share.ShareCardRenderer
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.io.IOException

/** Tests [CardCapture] and [shareCapturedCard], the capture and send both share sheets use. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h640dp-mdpi")
class CardCaptureTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val png = Uri.parse("content://org.onekash.kashcal.fileprovider/share/card.png")
    private val ics = Uri.parse("content://org.onekash.kashcal.fileprovider/share/card.ics")
    private val layer: GraphicsLayer = mockk()

    private fun activity(): ComponentActivity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()

    private fun renderer(result: Result<Uri>): ShareCardRenderer = mockk<ShareCardRenderer>().also {
        coEvery { it.writePng(any(), any(), any()) } returns result
    }

    private suspend fun share(
        context: Context,
        result: Result<Uri>,
        icsUriProvider: (suspend () -> Uri?)? = null,
    ): Boolean = shareCapturedCard(
        context = context,
        renderer = renderer(result),
        layer = layer,
        fileNameHint = "card",
        chooserTitle = "Share",
        failureText = "Could not share card",
        icsUriProvider = icsUriProvider,
    )

    private fun payload(chooser: Intent?): Intent? =
        if (Build.VERSION.SDK_INT >= 33) chooser?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        else @Suppress("DEPRECATION") chooser?.getParcelableExtra(Intent.EXTRA_INTENT)

    @Test
    fun `the capture keeps the card size and locks font scale`() {
        var seen = 0f
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale = 2f)) {
                Box(Modifier.size(240.dp, 300.dp)) {
                    CardCapture(rememberGraphicsLayer(), previewScale = 240f / 420f, Modifier.testTag("capture")) {
                        seen = LocalDensity.current.fontScale
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(1f, seen)
        val size = composeTestRule.onNodeWithTag("capture").fetchSemanticsNode().size
        assertEquals(420, size.width)
        assertEquals(525, size.height)
    }

    @Test
    fun `a written image opens the chooser with the image and the ics`() = runTest {
        val context = activity()
        assertTrue(share(context, Result.success(png)) { ics })
        val chooser = shadowOf(context).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser?.action)
        assertEquals(Intent.ACTION_SEND_MULTIPLE, payload(chooser)?.action)
    }

    @Test
    fun `a failing ics provider still shares the image`() = runTest {
        val context = activity()
        assertTrue(share(context, Result.success(png)) { throw IOException("no ics") })
        assertEquals(Intent.ACTION_SEND, payload(shadowOf(context).nextStartedActivity)?.action)
    }

    @Test
    fun `a failed image toasts and opens nothing`() = runTest {
        val context = activity()
        assertFalse(share(context, Result.failure(IOException("disk full"))))
        assertEquals("Could not share card", ShadowToast.getTextOfLatestToast())
        assertNull(shadowOf(context).nextStartedActivity)
    }

    @Test
    fun `no app to share with toasts`() = runTest {
        val context = object : ContextWrapper(activity()) {
            override fun startActivity(intent: Intent?) = throw ActivityNotFoundException()
        }
        assertFalse(share(context, Result.success(png)))
        assertEquals("Could not share card", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `a cancelled image write is rethrown without a toast`() = runTest {
        val context = activity()
        try {
            share(context, Result.failure(CancellationException("left")))
            fail("expected a cancellation")
        } catch (_: CancellationException) {
        }
        assertNull(ShadowToast.getLatestToast())
        assertNull(shadowOf(context).nextStartedActivity)
    }

    @Test
    fun `a cancelled ics provider is rethrown without a toast`() = runTest {
        val context = activity()
        try {
            share(context, Result.success(png)) { throw CancellationException("left") }
            fail("expected a cancellation")
        } catch (_: CancellationException) {
        }
        assertNull(ShadowToast.getLatestToast())
        assertNull(shadowOf(context).nextStartedActivity)
    }
}
