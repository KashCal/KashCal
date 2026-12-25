package org.onekash.kashcal.data.contacts

import io.mockk.coEvery
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.contacts.ContactEventSyncFixture.Row
import org.onekash.kashcal.data.db.entity.Event
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tests that a birthday sync can update several events of one calendar, and that an updated event
 * keeps its UID: the database refuses two events with one UID in a calendar.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class ContactEventUpdateTest {

    private lateinit var fixture: ContactEventSyncFixture

    @Before
    fun setUp() = runBlocking {
        fixture = ContactEventSyncFixture(ContactEventType.BIRTHDAY)
        fixture.seedCalendar()
    }

    @After
    fun tearDown() = fixture.close()

    private suspend fun syncContacts(vararg rows: Row) {
        fixture.rows = rows.toList()
        fixture.sync()
    }

    private suspend fun rewriteStored(change: (Event) -> Event) =
        fixture.events().forEach { fixture.database.eventsDao().update(change(it)) }

    private suspend fun uids() = fixture.events().associate { it.title to it.uid }

    private suspend fun assertBothUpdatedAndUidsKept(before: Map<String, String>) {
        assertEquals(ContactEventSyncResult.Success(added = 0, updated = 2, deleted = 0), fixture.sync())
        assertEquals(before, uids())
        assertEquals(ContactEventSyncResult.Success(0, 0, 0), fixture.sync())
    }

    @Test
    fun `two February 29 birthdays stored with the plain yearly rule are both repaired`() = runBlocking {
        syncContacts(Row("ann", "Ann", "1992-02-29"), Row("bob", "Bob", "1996-02-29"))
        val before = uids()
        rewriteStored { it.copy(rrule = ContactEventUtils.YEARLY_RRULE) }

        assertBothUpdatedAndUidsKept(before)
    }

    @Test
    fun `two birthdays without a year both move on when a new year starts`() = runBlocking {
        syncContacts(Row("ann", "Ann", "--04-12"), Row("bob", "Bob", "--06-01"))
        val before = uids()
        val year = 365L * 24 * 60 * 60 * 1000
        rewriteStored { it.copy(startTs = it.startTs - year, endTs = it.endTs - year) }

        assertBothUpdatedAndUidsKept(before)
    }

    @Test
    fun `changing the birthday reminder updates every birthday`() = runBlocking {
        syncContacts(Row("ann", "Ann", "1990-04-12"), Row("bob", "Bob", "1985-06-01"))
        val before = uids()
        coEvery { fixture.dataStore.getBirthdayReminder() } returns 60

        assertBothUpdatedAndUidsKept(before)
    }

    @Test
    fun `an event already stored without a UID gets one with its next update`() = runBlocking {
        syncContacts(Row("ann", "Ann", "1990-04-12"), Row("bob", "Bob", "1985-06-01"))
        val ann = fixture.events().single { it.title == "Ann" }
        fixture.database.eventsDao().update(ann.copy(uid = ""))

        syncContacts(Row("ann", "Ann Lee", "1990-04-12"), Row("bob", "Bob Ray", "1985-06-01"))

        val uids = uids()
        assertEquals(setOf("Ann Lee", "Bob Ray"), uids.keys)
        assertTrue("blank UID in $uids", uids.values.none { it.isBlank() })
    }

    @Test
    fun `an event stored without a UID gets one though its contact is unchanged`() = runBlocking {
        syncContacts(Row("ann", "Ann", "1990-04-12"))
        rewriteStored { it.copy(uid = "") }

        assertEquals(ContactEventSyncResult.Success(added = 0, updated = 1, deleted = 0), fixture.sync())
        assertTrue(fixture.events().single().uid.isNotBlank())
        assertEquals(ContactEventSyncResult.Success(0, 0, 0), fixture.sync())
    }
}
