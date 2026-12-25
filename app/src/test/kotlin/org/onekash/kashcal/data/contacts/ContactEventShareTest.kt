package org.onekash.kashcal.data.contacts

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.contacts.ContactEventSyncFixture.Row
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.domain.model.EventExport
import org.onekash.kashcal.domain.share.singleOccurrenceForShare
import org.onekash.kashcal.util.IcsExporter
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Tests the files other people get of a synced contact birthday or anniversary: none holds the
 * text the app stores the year in ([ContactEventUtils.encodeEventYear]).
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class ContactEventShareTest {

    private val fixtures = mutableListOf<ContactEventSyncFixture>()

    @After
    fun tearDown() = fixtures.forEach { it.close() }

    private suspend fun synced(type: ContactEventType): Event {
        val fixture = ContactEventSyncFixture(type).also { fixtures += it }
        fixture.seedCalendar()
        fixture.rows = listOf(Row("ann", "Ann", "1985-04-12"))
        fixture.sync()
        return fixture.events().single()
    }

    private suspend fun syncedBirthday() = synced(ContactEventType.BIRTHDAY)

    private val anotherEvent = Event(
        id = 7, uid = "e@example.test", calendarId = 1, title = "Standup", description = "Bring notes",
        startTs = 1_798_272_000_000L, endTs = 1_798_273_800_000L, timezone = "UTC", dtstamp = 0L,
    )

    private fun yearLines(ics: String) = ics.lines().filter { "birthYear" in it }

    @Test
    fun `the share card's file has no stored year`() = runBlocking {
        for (type in ContactEventType.entries) {
            val event = synced(type)
            val shownOn = ContactEventUtils.getEventTimestamp(4, 12, 2027)
            val copy = singleOccurrenceForShare(event, shownOn, shownOn + (event.endTs - event.startTs))

            val ics = IcsExporter().shareCopyText(copy, fromDevice = false)

            assertEquals(type.name, emptyList<String>(), yearLines(ics))
        }
    }

    @Test
    fun `an exported birthday or anniversary calendar has no stored year`() = runBlocking {
        for (type in ContactEventType.entries) {
            val export = EventExport(synced(type), emptyList(), emptyMap())

            val ics = IcsExporter().buildCalendarText(listOf(export), type.name)

            assertEquals(type.name, emptyList<String>(), yearLines(ics))
        }
    }

    @Test
    fun `a birthday exported alone has no stored birth year`() = runBlocking {
        val birthday = syncedBirthday()
        val context: Context = ApplicationProvider.getApplicationContext()
        val shared = File(context.cacheDir, "shared").apply { deleteRecursively() }

        // The URI lookup can fail depending on test order, so the written file is read instead.
        IcsExporter().exportEvent(context, EventExport(birthday, emptyList(), emptyMap()))

        val ics = shared.listFiles()!!.single().readText()
        assertEquals(emptyList<String>(), yearLines(ics))
    }

    @Test
    fun `the share card's file has the title it is given`() = runBlocking {
        val birthday = syncedBirthday()
        val shownOn = ContactEventUtils.getEventTimestamp(4, 12, 2027)
        val copy = singleOccurrenceForShare(birthday, shownOn, shownOn, title = "Ann's 42nd Birthday")

        val ics = IcsExporter().shareCopyText(copy, fromDevice = false)

        assertEquals(listOf("SUMMARY:Ann's 42nd Birthday"), ics.lines().filter { it.startsWith("SUMMARY") })
    }

    @Test
    fun `another event keeps its notes in every file`() {
        val copy = singleOccurrenceForShare(anotherEvent, anotherEvent.startTs, anotherEvent.endTs)
        val exporter = IcsExporter()

        for (ics in listOf(
            exporter.shareCopyText(copy, fromDevice = false),
            exporter.buildCalendarText(listOf(EventExport(anotherEvent, emptyList(), emptyMap())), "Work"),
        )) {
            assertTrue(ics, "DESCRIPTION:Bring notes" in ics.lines())
            assertTrue(ics, "SUMMARY:Standup" in ics.lines())
        }
    }
}
