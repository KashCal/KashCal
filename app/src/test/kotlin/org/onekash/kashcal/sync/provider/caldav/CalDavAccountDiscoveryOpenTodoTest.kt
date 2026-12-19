package org.onekash.kashcal.sync.provider.caldav

import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.sync.client.OkHttpCalDavClientFactory
import org.onekash.kashcal.sync.discovery.DiscoveryResult
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Signs in to a CalDAV server that answers with replies captured from OpenTodo v1.18.0 (an
 * Events app password, an account with no projects), through the real client, quirks and
 * discovery service.
 *
 * OpenTodo serves its Inbox task list at `<home>/inbox/` as an ordinary calendar collection
 * (`<d:collection/><c:calendar/>`, VEVENT) and advertises no `schedule-inbox-URL` on the
 * principal, so it is not an RFC 6638 scheduling Inbox. An account whose tasks all sit in the
 * Inbox has no other calendar (#473).
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class CalDavAccountDiscoveryOpenTodoTest {

    private lateinit var server: MockWebServer

    private fun fixture(path: String): String =
        javaClass.classLoader!!.getResourceAsStream(path)!!.use { it.readBytes().decodeToString() }

    @Before
    fun setup() {
        val principal = fixture("caldav/opentodo/principal.xml")
        val homeSet = fixture("caldav/opentodo/calendar_home_set.xml")
        val listing = fixture("caldav/resourcetype_proof/opentodo.xml")
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                // OpenTodo redirects the well-known URI to its DAV root.
                "/.well-known/caldav" -> MockResponse().setResponseCode(301).setHeader("Location", "/dav/")
                "/dav/" -> multistatus(principal)
                "/dav/principals/$USER_ID/" -> multistatus(homeSet)
                "/dav/calendars/$USER_ID/" -> multistatus(listing)
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun multistatus(body: String) = MockResponse()
        .setResponseCode(207)
        .setHeader("Content-Type", "application/xml; charset=utf-8")
        .setBody(body)

    @Test
    fun `an account whose only list is the Inbox signs in with the Inbox as its calendar`() = runTest {
        val service = CalDavAccountDiscoveryService(OkHttpCalDavClientFactory(), mockk(), mockk())

        val result = service.discoverCalendars(
            serverUrl = server.url("/dav/").toString(),
            username = "user@example.test",
            password = "app-password",
        )

        assertTrue("Expected CalendarsFound but got $result", result is DiscoveryResult.CalendarsFound)
        val calendars = (result as DiscoveryResult.CalendarsFound).calendars
        assertEquals(listOf("Inbox"), calendars.map { it.displayName })
        assertTrue(calendars.single().href.endsWith("/dav/calendars/$USER_ID/inbox/"))
    }

    private companion object {
        const val USER_ID = "00000000-0000-4000-8000-000000000473"
    }
}
