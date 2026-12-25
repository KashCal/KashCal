package org.onekash.kashcal.domain.whatsnew

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.R
import org.onekash.kashcal.util.ExternalLinks
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tests [ALL_RELEASE_NOTES] as [WhatsNewGate] serves it: the one booking page an upgrade shows,
 * whichever version it starts from, and what that page says and opens. Its "Find it in" labels
 * are the hub's own strings, so the expected ids here are the ones the hub renders.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS")
class WhatsNewReleasesTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun shown(lastShown: Int, current: Int = BOOKING_VERSION) =
        WhatsNewGate.releasesToShow(ALL_RELEASE_NOTES, lastShownVersion = lastShown, currentVersion = current)

    @Test
    fun `an upgrade from any older version shows the booking page alone`() {
        listOf(597, 857, 859).forEach { from ->
            assertEquals("from $from", listOf(WhatsNewHero.BOOKING), shown(lastShown = from).map { it.hero })
        }
    }

    @Test
    fun `a later version still shows the page to someone who skipped it, and never twice`() {
        assertEquals(1, shown(lastShown = 857, current = BOOKING_VERSION + 5).size)
        assertTrue(shown(lastShown = BOOKING_VERSION, current = BOOKING_VERSION + 5).isEmpty())
    }

    @Test
    fun `a new install shows nothing`() {
        val seed = WhatsNewSeeder.decideSeed(dsLastShown = 0, prevVersion = 0, current = BOOKING_VERSION)
        requireNotNull(seed)

        assertTrue(shown(lastShown = seed).isEmpty())
    }

    @Test
    fun `the booking page opens the waitlist and names its hub row`() {
        val note = shown(lastShown = 859).single()

        assertEquals("Let people book time with you", context.getString(note.titleRes))
        assertEquals(
            "Share a link, and people request a time when you're free. " +
                "We never see your events. Coming in 2027.",
            context.getString(note.bodyRes),
        )
        assertEquals("Join the waitlist", context.getString(note.actionLabelRes))
        assertEquals(ExternalLinks.BOOKING, context.getString(note.actionUrlRes))
        assertEquals(
            listOf(R.string.hub_section_own_your_calendar, R.string.hub_booking_waitlist),
            note.findInRes,
        )
    }

    @Test
    fun `every string a note names resolves to text`() {
        ALL_RELEASE_NOTES.forEach { note ->
            val ids = (
                listOf(note.titleRes, note.bodyRes, note.captionRes, note.actionLabelRes, note.actionUrlRes) +
                    note.findInRes
                ).filter { it != 0 }
            ids.forEach { id ->
                assertTrue(
                    "note ${note.versionCode} names blank string $id",
                    context.getString(id).isNotBlank(),
                )
            }
        }
    }

    private companion object {
        const val BOOKING_VERSION = 860
    }
}
