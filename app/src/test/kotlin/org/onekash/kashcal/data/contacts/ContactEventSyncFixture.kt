package org.onekash.kashcal.data.contacts

import android.content.ContentResolver
import android.content.Context
import android.database.MatrixCursor
import android.provider.ContactsContract
import androidx.test.core.app.ApplicationProvider
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertTrue
import org.onekash.kashcal.data.db.entity.Account
import org.onekash.kashcal.data.db.entity.Calendar
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.data.preferences.KashCalDataStore
import org.onekash.kashcal.data.repository.AccountRepository
import org.onekash.kashcal.domain.generator.OccurrenceGenerator
import org.onekash.kashcal.domain.model.AccountProvider
import org.onekash.kashcal.reminder.ReminderAlarmFixture
import org.onekash.kashcal.testutil.TestDataStoreFactory
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * A real birthday or anniversary sync over [ReminderAlarmFixture]'s database and scheduler, with
 * the Contacts Provider a cursor over [rows]. The database has the triggers of a real install.
 *
 * Create it before changing the default time zone, and call [close] in `@After`.
 */
class ContactEventSyncFixture(private val type: ContactEventType) {

    /** One Event row of the Contacts Provider. */
    data class Row(val lookupKey: String, val name: String, val startDate: String)

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val contentResolver = mockk<ContentResolver>()
    private val accountRepository = mockk<AccountRepository>()
    val reminders = ReminderAlarmFixture(context, withProductionCallback = true)
    val dataStore: KashCalDataStore = TestDataStoreFactory.createDefault()
    val database = reminders.database
    val generator = OccurrenceGenerator(database, database.occurrencesDao(), database.eventsDao(), dataStore)

    /** What the phone's contacts hold; a test changes it between syncs. */
    var rows: List<Row> = emptyList()

    var calendarId = 0L
        private set

    private val repository: BaseContactEventRepository = when (type) {
        ContactEventType.BIRTHDAY -> ContactBirthdayRepository(
            accountRepository, database.calendarsDao(), database.eventsDao(), generator, reminders.scheduler,
            reminders.eventReader, contentResolver, dataStore, context,
        )
        ContactEventType.ANNIVERSARY -> ContactAnniversaryRepository(
            accountRepository, database.calendarsDao(), database.eventsDao(), generator, reminders.scheduler,
            reminders.eventReader, contentResolver, dataStore, context,
        )
    }

    /** Adds the contact calendar the sync writes to. */
    suspend fun seedCalendar() {
        val accountId = database.accountsDao().insert(Account(provider = AccountProvider.CONTACTS, email = type.accountEmail))
        calendarId = database.calendarsDao().insert(
            Calendar(accountId = accountId, caldavUrl = type.localCalendarUrl, displayName = type.name, color = -1)
        )
        coEvery {
            accountRepository.getAccountByProviderAndEmail(AccountProvider.CONTACTS, type.accountEmail)
        } coAnswers { database.accountsDao().getById(accountId) }
        coEvery { dataStore.getBirthdayReminder() } returns KashCalDataStore.DEFAULT_BIRTHDAY_REMINDER_MINUTES
        coEvery { dataStore.getAnniversaryReminder() } returns KashCalDataStore.DEFAULT_ANNIVERSARY_REMINDER_MINUTES
        every { contentResolver.query(ContactsContract.Data.CONTENT_URI, any(), any(), any(), any()) } answers {
            MatrixCursor(
                arrayOf(
                    ContactsContract.Data.LOOKUP_KEY,
                    ContactsContract.Data.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Event.START_DATE,
                )
            ).apply { rows.forEach { addRow(arrayOf(it.lookupKey, it.name, it.startDate)) } }
        }
    }

    suspend fun sync(): ContactEventSyncResult.Success {
        val result = repository.syncEvents()
        assertTrue("sync failed: $result", result is ContactEventSyncResult.Success)
        return result as ContactEventSyncResult.Success
    }

    suspend fun events(): List<Event> = database.eventsDao().getAllMasterEventsForCalendar(calendarId)

    /** The dates [event] is stored on, oldest first. */
    suspend fun dates(event: Event): List<LocalDate> = database.occurrencesDao().getForEvent(event.id)
        .map { Instant.ofEpochMilli(it.startTs).atZone(ZoneOffset.UTC).toLocalDate() }.sorted()

    fun close() = reminders.close()
}
