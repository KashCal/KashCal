package org.onekash.kashcal.sync.discovery

import android.util.Log
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.sync.integration.multiserver.CollectionResourceTypeProof
import org.onekash.kashcal.sync.quirks.DefaultQuirks
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Replays the multi-server collection-discovery safety proof offline.
 *
 * `MultiServerCalendarResourceTypeProofTest` and `MultiServerAddressBookResourceTypeProofTest`
 * capture the invariant live (behind `-Pintegration`, against real servers). This test
 * replays the redacted PROPFIND fixtures those runs committed under
 * `resources/{caldav,carddav}/resourcetype_proof/`, so the proof runs in the ordinary suite
 * with no network and an edit to the discovery or quirks filtering can't silently break it.
 *
 * The guarantees, per fixture: the production listing shows no scheduling or notification
 * collection, not even one that also claims `<calendar>`
 * ([CollectionResourceTypeProof.scheduledRowsListed]); and every collection a name filter skips
 * is one the app wouldn't surface anyway (it lacks the `<calendar>` or `<addressbook>`
 * resourcetype or, for a VTODO-only calendar like iCloud's `tasks`, fails the VEVENT component
 * gate). Generic CalDAV has no name filter ([DefaultQuirks.shouldSkipCalendar]); the OpenTodo
 * fixture holds a real calendar at `.../inbox/` (#473).
 *
 * The test calls the shipped listings and predicates (`DefaultQuirks.extractCalendars`,
 * `ICloudQuirks.extractCalendars`, `DefaultQuirks.shouldSkipCalendar`, which always answers
 * false, `ICloudQuirks.shouldSkipCalendar`, `DefaultCardDavQuirks.shouldSkipAddressBook`)
 * through [CollectionResourceTypeProof], never a copy, so the proof can't drift from
 * production.
 *
 * Two captured server behaviours are pinned as named cases because a naive gate gets them
 * wrong:
 *   - SOGo folds `schedule-outbox` onto its real primary calendar, so the gate must be a
 *     positive `has <calendar>` test, never a negative `lacks scheduling` one.
 *   - Cyrus advertises a full `supported-calendar-component-set` (VEVENT and others) on its
 *     Inbox/Outbox, so the component set isn't a safe discriminator; resourcetype is.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class CollectionResourceTypeProofFixtureTest {

    @Before
    fun setup() {
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.d(any(), any<String>()) } returns 0
        every { Log.i(any(), any<String>()) } returns 0
    }

    @After
    fun tearDown() = unmockkAll()

    private fun load(path: String): String =
        javaClass.classLoader!!.getResourceAsStream(path)!!
            .use { it.readBytes().decodeToString() }

    private fun fixtures(protocol: String): List<Pair<String, String>> =
        SERVERS.getValue(protocol).mapNotNull { name ->
            javaClass.classLoader
                ?.getResourceAsStream("$protocol/resourcetype_proof/$name.xml")
                ?.use { it.readBytes().decodeToString() }
                ?.let { name to it }
        }

    @Test
    fun `every caldav fixture - production name filter only skips collections the app would not surface`() {
        val loaded = fixtures("caldav")
        assertTrue("no CalDAV proof fixtures on the classpath", loaded.isNotEmpty())
        loaded.forEach { (server, xml) ->
            val rows = CollectionResourceTypeProof.parseCollections(xml)
            assertTrue("$server: fixture parsed to zero collections", rows.isNotEmpty())
            assertTrue("$server: fixture surfaced no app-visible calendar", rows.any { it.appSurfacesAsCalendar })
            val isICloud = server.equals("icloud", ignoreCase = true)
            val disagreements = rows.filter {
                CollectionResourceTypeProof.calDavNameFilterSkips(it, isICloud) && it.appSurfacesAsCalendar
            }
            assertTrue(
                "$server: production name filter skips a collection the app WOULD surface " +
                    "(resourcetype + VEVENT gate) — the filter is not safe redundancy on " +
                    disagreements.map { it.href },
                disagreements.isEmpty(),
            )
        }
    }

    @Test
    fun `every carddav fixture - production name filter only skips collections the app would not surface`() {
        val loaded = fixtures("carddav")
        assertTrue("no CardDAV proof fixtures on the classpath", loaded.isNotEmpty())
        loaded.forEach { (server, xml) ->
            val rows = CollectionResourceTypeProof.parseCollections(xml)
            assertTrue("$server: fixture parsed to zero collections", rows.isNotEmpty())
            assertTrue("$server: fixture surfaced no app-visible address book", rows.any { it.appSurfacesAsAddressBook })
            val disagreements = rows.filter {
                CollectionResourceTypeProof.cardDavNameFilterSkips(it) && it.appSurfacesAsAddressBook
            }
            assertTrue(
                "$server: production name filter skips an address book the app WOULD surface on " +
                    disagreements.map { it.href },
                disagreements.isEmpty(),
            )
        }
    }

    @Test
    fun `production listing drops every scheduling collection each fixture exposes`() {
        var schedulingSeen = 0
        fixtures("caldav").forEach { (server, xml) ->
            val rows = CollectionResourceTypeProof.parseCollections(xml)
            val listings = CollectionResourceTypeProof.listingsFor(server, xml)
            // Pinning the generic listing to the gated rows also proves both sides spell hrefs
            // alike, so the membership checks in scheduledRowsListed can't pass vacuously.
            assertEquals(
                "$server: generic listing differs from the resourcetype + VEVENT gates",
                rows.filter { it.appSurfacesAsCalendar }.map { it.href }.toSet(),
                listings.getValue("generic"),
            )
            schedulingSeen += rows.count { it.isStandaloneScheduling }
            val shown = CollectionResourceTypeProof.scheduledRowsListed(rows, listings)
            assertTrue("$server: the production listing shows scheduling collections $shown", shown.isEmpty())
        }
        assertTrue("no scheduling collections found in any fixture — coverage is hollow", schedulingSeen > 0)
    }

    @Test
    fun `SOGo folds schedule-outbox onto its real calendar so the gate must be positive`() {
        val xml = load("caldav/resourcetype_proof/sogo.xml")
        val rows = CollectionResourceTypeProof.parseCollections(xml)
        val listed = CollectionResourceTypeProof.genericListingHrefs(xml)
        val folded = rows.filter { it.foldsSchedulingResourceType }
        assertTrue("SOGo fixture no longer shows the schedule-outbox fold", folded.isNotEmpty())
        folded.forEach {
            // Real calendar despite the folded scheduling resourcetype...
            assertTrue("SOGo folded collection should still be a real calendar: ${it.href}", it.isCalendar)
            // ...and the production listing must show it.
            assertTrue("SOGo folded real calendar must be listed: ${it.href}", it.href in listed)
        }
    }

    @Test
    fun `Cyrus advertises full component set on scheduling collections so component-set is not a discriminator`() {
        val xml = load("caldav/resourcetype_proof/cyrus.xml")
        val rows = CollectionResourceTypeProof.parseCollections(xml)
        val schedulingWithComps = rows.filter {
            !it.isCalendar && it.supportedComponents.contains("VEVENT")
        }
        assertTrue(
            "Cyrus fixture no longer shows a scheduling collection advertising VEVENT",
            schedulingWithComps.isNotEmpty(),
        )
        // The resourcetype gate alone must exclude these even though their component set
        // looks calendar-like ([DefaultQuirks.shouldSkipCalendar] skips nothing behind it).
        val listed = CollectionResourceTypeProof.genericListingHrefs(xml)
        schedulingWithComps.forEach {
            assertFalse("Cyrus scheduling collection must not surface: ${it.href}", it.appSurfacesAsCalendar)
            assertFalse("generic listing shows Cyrus scheduling collection ${it.href}", it.href in listed)
        }
    }

    companion object {
        // Fixture basenames per protocol, matching the lowercased server names
        // `CollectionResourceTypeProof.writeFixture` writes, plus `opentodo`, captured by hand
        // from a local OpenTodo with an Events app password (no live run writes it). Only
        // listed names are replayed; an absent file is skipped (mapNotNull), so a server
        // unreachable at capture time never fails this offline test.
        private val SERVERS = mapOf(
            "caldav" to listOf(
                "icloud", "baikal", "baikaldigest", "radicale",
                "nextcloud", "zoho", "sogo", "cyrus", "stalwart", "xandikos", "opentodo",
            ),
            "carddav" to listOf("icloud", "radicale", "baikal", "nextcloud", "cyrus", "xandikos"),
        )
    }
}
