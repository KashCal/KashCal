package org.onekash.kashcal.domain.reader

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.db.KashCalDatabase
import org.onekash.kashcal.data.db.entity.Account
import org.onekash.kashcal.data.db.entity.Attendee
import org.onekash.kashcal.data.db.entity.Calendar
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.data.db.entity.Occurrence
import org.onekash.kashcal.data.db.entity.SyncStatus
import org.onekash.kashcal.domain.meeting.resolveMeetingDisplay
import org.onekash.kashcal.domain.model.AccountProvider
import org.onekash.kashcal.testutil.TestDatabases
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** Tests that the inbox carries each invitation's URL and notes for its meeting link. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class PendingInvitationMeetingTest {

    private lateinit var database: KashCalDatabase

    private val account = Account(
        id = 1L,
        provider = AccountProvider.CALDAV,
        email = "self@example.test",
        calendarUserAddresses = listOf("mailto:self@example.test"),
    )
    private val calendar = Calendar(
        id = 9L,
        accountId = account.id,
        caldavUrl = "https://caldav.example.test/cal9/",
        displayName = "Work",
        color = 0xFF00AA00.toInt(),
    )

    private companion object {
        val NOW_MS: Long = Instant.parse("2035-05-01T00:00:00Z").toEpochMilli()
        val START_MS: Long = Instant.parse("2035-06-01T10:00:00Z").toEpochMilli()
        const val HOUR_MS = 3_600_000L
    }

    @Before
    fun setup() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = TestDatabases.inMemory(context).allowMainThreadQueries().build()
        database.accountsDao().insert(account)
        database.calendarsDao().insert(calendar)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun insertInvitation(
        uid: String,
        startTs: Long = START_MS,
        location: String? = null,
        url: String? = null,
        description: String? = null,
    ): Long {
        val eventId = database.eventsDao().insert(
            Event(
                uid = uid,
                calendarId = calendar.id,
                title = "Invite $uid",
                location = location,
                url = url,
                description = description,
                startTs = startTs,
                endTs = startTs + HOUR_MS,
                dtstamp = 0L,
                syncStatus = SyncStatus.SYNCED,
                organizerEmail = "mailto:organizer@example.test",
                organizerName = "Org",
                caldavUrl = "${calendar.caldavUrl}$uid.ics",
            )
        )
        database.occurrencesDao().insert(
            Occurrence(
                eventId = eventId,
                calendarId = calendar.id,
                startTs = startTs,
                endTs = startTs + HOUR_MS,
                startDay = 20350601,
                endDay = 20350601,
                isCancelled = false,
            )
        )
        database.attendeesDao().insertAll(
            listOf(Attendee(eventId = eventId, address = "mailto:self@example.test", partstat = "NEEDS-ACTION"))
        )
        return eventId
    }

    @Test
    fun `an invitation's url property names its meeting`() = runTest {
        val id = insertInvitation("meet", location = "Room 4B", url = "https://meet.google.com/abc-defg-hij")

        val invitation = EventReader(database).getPendingInvitations(now = NOW_MS).first().single { it.eventId == id }

        assertEquals("https://meet.google.com/abc-defg-hij", invitation.url)
        val display = resolveMeetingDisplay(invitation.location, invitation.url, invitation.description)
        assertEquals("Room 4B · Google Meet", display.compactText())
    }

    @Test
    fun `an invitation without a url or notes keeps nulls`() = runTest {
        val id = insertInvitation("plain", location = "Room 4B")

        val invitation = EventReader(database).getPendingInvitations(now = NOW_MS).first().single { it.eventId == id }

        assertNull(invitation.url)
        assertNull(invitation.description)
    }

    @Test
    fun `more than five hundred invitations all get their urls`() = runTest {
        repeat(501) { i ->
            insertInvitation("bulk$i", startTs = START_MS + i * HOUR_MS, url = "https://zoom.us/j/$i")
        }

        val invitations = EventReader(database).getPendingInvitations(now = NOW_MS).first()

        assertEquals(501, invitations.size)
        assertEquals(501, invitations.count { it.url?.startsWith("https://zoom.us/j/") == true })
    }
}
