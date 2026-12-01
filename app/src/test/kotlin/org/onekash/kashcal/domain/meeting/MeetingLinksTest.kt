package org.onekash.kashcal.domain.meeting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MeetingLinksTest {

    // The shape of the iCloud test event seen live: a Teams meetup-join URL as the whole
    // LOCATION. Tenant and organizer ids are placeholders.
    private val teamsUrl = "https://teams.microsoft.com/l/meetup-join/19%3ameeting_ZmFrZS1tZWV0aW5n" +
        "LWlkLWZvci10ZXN0cy0wMDAw%40thread.v2/0?context=%7b%22Tid%22%3a%2200000000-0000-0000-0000-" +
        "000000000000%22%2c%22Oid%22%3a%2200000000-0000-0000-0000-000000000000%22%7d"

    @Test
    fun `teams url as the whole location names Microsoft Teams with no place`() {
        val display = resolveMeetingDisplay(location = teamsUrl, url = null, description = null)

        val link = assertLink(display)
        assertEquals("Microsoft Teams", link.platformName)
        assertEquals("teams.microsoft.com", link.host)
        assertEquals(teamsUrl, link.url)
        assertNull(display.place)
        assertEquals("Microsoft Teams", display.compactText())
    }

    @Test
    fun `room and zoom link keep the room as the place`() {
        val display = resolveMeetingDisplay(
            location = "Conference Room 4B, https://us02web.zoom.us/j/81234567890?pwd=x",
            url = null,
            description = null,
        )

        val link = assertLink(display)
        assertEquals("Zoom", link.platformName)
        assertEquals("us02web.zoom.us", link.host)
        assertEquals("Conference Room 4B", display.place)
        assertEquals("Conference Room 4B · Zoom", display.compactText())
    }

    @Test
    fun `schemeless zoom link is found`() {
        val display = resolveMeetingDisplay(location = "zoom.us/j/123456789", url = null, description = null)

        assertEquals("https://zoom.us/j/123456789", assertLink(display).url)
        assertNull(display.place)
    }

    @Test
    fun `non meeting url in location shows its host`() {
        val display = resolveMeetingDisplay(
            location = "https://www.example.com/e?x=1",
            url = null,
            description = null,
        )

        assertNull(display.link)
        assertEquals("example.com", display.place)
        assertEquals("example.com", display.compactText())
    }

    @Test
    fun `plain location is returned unchanged`() {
        val display = resolveMeetingDisplay(location = "123 Main St", url = null, description = null)

        assertNull(display.link)
        assertEquals("123 Main St", display.place)
        assertEquals("123 Main St", display.compactText())
    }

    @Test
    fun `lookalike host is not a meeting and shows its own host`() {
        val display = resolveMeetingDisplay(
            location = "https://teams.microsoft.com.evil.example/l/meetup-join/x",
            url = null,
            description = null,
        )

        assertNull(display.link)
        assertEquals("teams.microsoft.com.evil.example", display.place)
    }

    @Test
    fun `phone number and meeting link resolve the meeting link`() {
        val display = resolveMeetingDisplay(
            location = "Call (555) 123-4567 or zoom.us/j/123456789",
            url = null,
            description = null,
        )

        assertEquals("https://zoom.us/j/123456789", assertLink(display).url)
    }

    @Test
    fun `location meeting link beats the url property`() {
        val display = resolveMeetingDisplay(
            location = "https://zoom.us/j/123456789",
            url = "https://meet.google.com/abc-defg-hij",
            description = null,
        )

        assertEquals("Zoom", assertLink(display).platformName)
    }

    @Test
    fun `url property meeting link is used when location has none`() {
        val display = resolveMeetingDisplay(
            location = "Conference Room 4B",
            url = "https://meet.google.com/abc-defg-hij",
            description = null,
        )

        val link = assertLink(display)
        assertEquals("Google Meet", link.platformName)
        assertEquals("https://meet.google.com/abc-defg-hij", link.url)
        assertEquals("Conference Room 4B", display.place)
        assertEquals("Conference Room 4B · Google Meet", display.compactText())
    }

    @Test
    fun `non meeting url property is not a link`() {
        val display = resolveMeetingDisplay(location = null, url = "https://example.com/agenda", description = null)

        assertNull(display.link)
        assertNull(display.place)
    }

    @Test
    fun `facetime link is a meeting named FaceTime`() {
        val display = resolveMeetingDisplay(
            location = null,
            url = "https://facetime.apple.com/join#v=1&p=abc&k=def",
            description = null,
        )

        val link = assertLink(display)
        assertEquals("FaceTime", link.platformName)
        assertEquals("facetime.apple.com", link.host)
    }

    @Test
    fun `platform name followed by meeting is dropped from the place`() {
        val display = resolveMeetingDisplay(location = "Zoom meeting https://zoom.us/j/1", url = null, description = null)

        assertNull(display.place)
        assertEquals("Zoom", display.compactText())
    }

    @Test
    fun `platform phrase without a found link keeps the place`() {
        val display = resolveMeetingDisplay(location = "Microsoft Teams Meeting", url = null, description = null)

        assertNull(display.link)
        assertEquals("Microsoft Teams Meeting", display.place)
    }

    @Test
    fun `another platform name is kept as the place`() {
        val display = resolveMeetingDisplay(location = "Zoom", url = teamsUrl, description = null)

        assertEquals("Microsoft Teams", assertLink(display).platformName)
        assertEquals("Zoom", display.place)
    }

    @Test
    fun `blank inputs give nothing`() {
        val display = resolveMeetingDisplay(location = "  ", url = "", description = null)

        assertNull(display.link)
        assertNull(display.place)
        assertNull(display.compactText())
    }

    private fun assertLink(display: MeetingDisplay): MeetingLink {
        val link = display.link
        assertNotNull("expected a meeting link", link)
        return link!!
    }

    // ==================== Vendor properties, notes, Safe Links ====================
    //
    // The shapes below are real public invites (Outlook, Exchange, Outlook Web, Google Calendar
    // and Zoom), unfolded and unescaped as the parser stores them, with meeting ids, passcodes,
    // tenant and organizer ids, names and numbers replaced by placeholders.

    private val teamsJoin = "https://teams.microsoft.com/l/meetup-join/19%3ameeting_AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA%40" +
        "thread.v2/0?context=%7b%22Tid%22%3a%2200000000-0000-0000-0000-000000000000%22%2c%22Oid%22%3a%22" +
        "00000000-0000-0000-0000-000000000000%22%7d"
    private val teamsMeet = "https://teams.microsoft.com/meet/123456789012345?p=AbCdEfGhIjKlMnOpQr"
    private val meetingOptions = "https://teams.microsoft.com/meetingOptions/?organizerId=00000000-0000-0000-0000-000000000000" +
        "&tenantId=00000000-0000-0000-0000-000000000000&threadId=19_meeting_AAAA@thread.v2&messageId=0&language=en-US"

    // Outlook, older layout (2021-22).
    private val teamsOlderNotes = "Open office hours.\n\n" + "_".repeat(80) + "\nMicrosoft Teams meeting\n" +
        "Join on your computer, mobile app or room device\nClick here to join the meeting<$teamsJoin>\n" +
        "Meeting ID: 123 456 789 012\nPasscode: AbCdEf\n" +
        "Download Teams<https://www.microsoft.com/en-us/microsoft-teams/download-app> | " +
        "Join on the web<https://www.microsoft.com/microsoft-teams/join-a-meeting>\n" +
        "Or call in (audio only)\n+1 555-555-0100,,123456789#<tel:+15555550100,,123456789#>   United States\n"

    // Outlook 2023-25 layout: "Need help?" (aka.ms) comes before the join link.
    private val teams2023Notes = "A users meeting.\n\n" + "_".repeat(80) + "\n" +
        "Microsoft Teams Need help? <https://aka.ms/JoinTeamsMeeting?omkt=en-US>  \n" +
        "Join the meeting now <$teamsJoin>  \nMeeting ID: 123 456 789 012 \nPasscode: AbCdEf \n" +
        "________________________________\n\nFor organizers: Meeting options <$meetingOptions> | " +
        "Reset dial-in PIN <https://dialin.teams.microsoft.com/usp/pstnconferencing>"

    // Outlook Web 2026 layout with the short /meet/ link.
    private val teams2026Notes = "Weekly call.\n\n" + "_".repeat(80) + "\nMicrosoft Teams meeting\n\nJoin:\n" +
        "$teamsMeet\n\nMeeting ID:\n123 456 789 012 345\n\nPasscode:\nAbCdEfGh\n\n" +
        "Need\n help? | \nSystem reference \n\nFor organisers:\nMeeting\n options | \nReset dial-in PIN "

    // Outlook Web: the plain notes name the link but hold no URL.
    private val outlookWebNotes = "Topics\n\n" + "_".repeat(80) + "\nMicrosoft Teams\n\nNeed help?\n\n" +
        "Join the meeting now\n\nMeeting ID: 123 456 789 012\nPasscode: AbCdEf"
    private val outlookWebAltDesc = "<html><body><div><a href=\"https://aka.ms/JoinTeamsMeeting?omkt=en-US\" " +
        "id=\"x_meet_invite_block.action.help\">Need help?</a></div><div><a href=\"$teamsJoin\" target=\"_blank\" " +
        "rel=\"noopener noreferrer\" id=\"x_meet_invite_block.action.join_link\" title=\"Meeting join\">" +
        "Join the meeting now</a></div><div><a href=\"${meetingOptions.replace("&", "&amp;")}\" " +
        "id=\"x_meet_invite_block.action.organizer_meet_options\">Meeting options</a></div></body></html>"

    // Google Calendar's block.
    private val googleNotes = "-::~:~::~:~:~:~:~:~::-\nJoin with Google Meet: https://meet.google.com/abc-defg-hij\n" +
        "Or dial: (US) +1 555-555-0100 PIN: 123456789#\n" +
        "More phone numbers: https://tel.meet/abc-defg-hij?pin=1234567890123&hs=7\n\n" +
        "Learn more about Meet at: https://support.google.com/a/users/answer/9282720\n\n" +
        "Please do not edit this section.\n-::~:~::~:~:~:~:~:~::-"

    // Zoom's invitation text.
    private val zoomNotes = "Org is inviting you to a scheduled Zoom meeting.\nJoin Zoom Meeting\n" +
        "https://example.zoom.us/j/12345678901?pwd=AbCdEfGhIjKlMnOp.1\n\nMeeting chat link\n" +
        "https://example.zoom.us/launch/jc/12345678901\n\nMeeting ID: 123 4567 8901\nPasscode: 123456\n\n" +
        "Join instructions\nhttps://example.zoom.us/meetings/12345678901/invitations?signature=AbCdEf\n"

    private fun link(location: String? = null, url: String? = null, notes: String? = null, extra: Map<String, String>? = null) =
        resolveMeetingDisplay(location, url, notes, extra)

    @Test
    fun `teams vendor property comes first and outlook's location phrase is no place`() {
        val display = link(
            location = "Microsoft Teams Meeting",
            extra = mapOf("X-MICROSOFT-SKYPETEAMSMEETINGURL" to teamsJoin),
        )

        assertEquals(teamsJoin, assertLink(display).url)
        assertNull(display.place)
        assertEquals("Microsoft Teams", display.compactText())
    }

    @Test
    fun `google conference property with an empty location names Google Meet`() {
        val display = link(location = "", notes = googleNotes, extra = mapOf("X-GOOGLE-CONFERENCE" to "https://meet.google.com/abc-defg-hij"))

        assertEquals("Google Meet", assertLink(display).platformName)
        assertNull(display.place)
    }

    @Test
    fun `a vendor property on a non meeting host gives no link`() {
        val display = link(extra = mapOf("X-MICROSOFT-SKYPETEAMSMEETINGURL" to "https://aka.ms/m365-dev-call-join"))

        assertNull(display.link)
    }

    @Test
    fun `a vendor property key with parameters still counts`() {
        val display = link(extra = mapOf("X-GOOGLE-CONFERENCE;X-FOO=bar" to "https://meet.google.com/abc-defg-hij"))

        assertEquals("Google Meet", assertLink(display).platformName)
    }

    @Test
    fun `older outlook notes resolve the join link, not download or call-in links`() {
        assertEquals(teamsJoin, assertLink(link(location = "Microsoft Teams Meeting", notes = teamsOlderNotes)).url)
    }

    @Test
    fun `2023 outlook notes resolve the join link although need help comes first`() {
        assertEquals(teamsJoin, assertLink(link(notes = teams2023Notes)).url)
    }

    @Test
    fun `2026 outlook notes resolve the short meet link`() {
        assertEquals(teamsMeet, assertLink(link(notes = teams2026Notes)).url)
    }

    @Test
    fun `a short meet link beats a legacy meetup-join duplicate in the same notes`() {
        val notes = "Join:\n$teamsMeet\nSystem reference <$teamsJoin>"
        assertEquals(teamsMeet, assertLink(link(notes = notes)).url)
    }

    @Test
    fun `outlook web invite resolves from its vendor property`() {
        val display = link(
            location = "Microsoft Teams Meeting",
            notes = outlookWebNotes,
            extra = mapOf("X-MICROSOFT-SKYPETEAMSMEETINGURL" to teamsJoin, "X-ALT-DESC;FMTTYPE=text/html" to outlookWebAltDesc),
        )
        assertEquals(teamsJoin, assertLink(display).url)
    }

    @Test
    fun `outlook web invite with only the html notes resolves the join anchor`() {
        val display = link(
            location = "Microsoft Teams Meeting",
            notes = outlookWebNotes,
            extra = mapOf("X-ALT-DESC;FMTTYPE=text/html" to outlookWebAltDesc),
        )
        assertEquals(teamsJoin, assertLink(display).url)
        assertNull(display.place)
    }

    @Test
    fun `google meet notes resolve the meet link, not tel meet or support`() {
        assertEquals("https://meet.google.com/abc-defg-hij", assertLink(link(notes = googleNotes)).url)
    }

    @Test
    fun `zoom notes resolve the join link, not chat or instructions`() {
        assertEquals(
            "https://example.zoom.us/j/12345678901?pwd=AbCdEfGhIjKlMnOp.1",
            assertLink(link(notes = zoomNotes)).url
        )
    }

    @Test
    fun `notes with only must-not-match links give no link`() {
        val notes = "Options <$meetingOptions>\nLocal numbers https://zoom.us/u/abc\n" +
            "Chat https://zoom.us/launch/jc/123\nStart https://zoom.us/s/123?zak=x\n" +
            "Dial https://dialin.teams.microsoft.com/usp/pstnconferencing\nZoho https://meeting.zoho.com/meeting-start?key=1"
        assertNull(link(notes = notes).link)
    }

    @Test
    fun `location and url property still beat the notes`() {
        // A guard that holds since the resolver first read LOCATION and the URL property.
        assertEquals("Zoom", assertLink(link(location = "https://zoom.us/j/1", notes = googleNotes)).platformName)
        assertEquals("Microsoft Teams", assertLink(link(url = teamsJoin, notes = googleNotes)).platformName)
    }

    @Test
    fun `html notes are entity decoded before the link is read`() {
        val notes = "<p>Join: <a href=\"https://zoom.us/j/123456789?pwd=a&amp;uname=x\">here</a></p>"
        assertEquals("https://zoom.us/j/123456789?pwd=a&uname=x", assertLink(link(notes = notes)).url)
    }

    @Test
    fun `a safe links wrapped meeting link is unwrapped and opened directly`() {
        val wrapped = "https://eur01.safelinks.protection.outlook.com/?url=" +
            java.net.URLEncoder.encode(teamsJoin, "UTF-8") + "&data=05%7C02%7Cuser%40example.test%7C0&sdata=AbCd%3D&reserved=0"
        val display = link(notes = "Join the meeting now <$wrapped>")

        assertEquals(teamsJoin, assertLink(display).url)
    }

    @Test
    fun `a safe links wrapped non meeting link stays no link`() {
        val wrapped = "https://eur01.safelinks.protection.outlook.com/?url=https%3A%2F%2Fexample.com%2Fx&data=0&reserved=0"
        assertNull(link(notes = "See <$wrapped>").link)
    }

    @Test
    fun `localized outlook phrases are no place`() {
        val extra = mapOf("X-MICROSOFT-SKYPETEAMSMEETINGURL" to teamsJoin)
        assertNull(link(location = "Réunion Microsoft Teams", extra = extra).place)
        assertNull(link(location = "Microsoft Teams-Besprechung", extra = extra).place)
    }

    @Test
    fun `calendly's google meet phrase is no place`() {
        val display = link(location = "Google Meet (instructions in description)", notes = googleNotes)
        assertNull(display.place)
        assertEquals("Google Meet", display.compactText())
    }

    @Test
    fun `plain microsoft teams meeting phrase is no place`() {
        // A guard: the platform-name-plus-meeting rule already drops it.
        assertNull(link(location = "Microsoft Teams Meeting", url = teamsJoin).place)
    }

    @Test
    fun `location duplicating the vendor url has no place`() {
        val display = link(location = teamsJoin, extra = mapOf("X-MICROSOFT-SKYPETEAMSMEETINGURL" to teamsJoin))
        assertNull(display.place)
    }

    @Test
    fun `zoho meeting join link is named Zoho Meeting`() {
        val display = link(url = "https://meeting.zoho.eu/join?key=123456789")
        assertEquals("Zoho Meeting", assertLink(display).platformName)
    }

    @Test
    fun `a mail message link in the url property is never a meeting`() {
        // A guard: Apple exports put a message: link here.
        assertNull(link(url = "message:%3Ccalendar-0000@google.com%3E?c=1").link)
    }

    // ==================== Overlapping links, brackets and the scan limit ====================

    @Test
    fun `a schemeless meeting link running into a url does not crash`() {
        // The meeting link and the url come back as two links; the place is built around both.
        val first = link(location = "zoom.us/j/123,https://example.com/room")
        assertEquals("https://zoom.us/j/123", assertLink(first).url)
        assertEquals("example.com", first.place)
        val second = link(location = "meet.google.com/abc-defg-hij;https://x.example")
        assertEquals("Google Meet", assertLink(second).platformName)
    }

    @Test
    fun `brackets around a removed link are not left in the place`() {
        assertEquals("Room 4B", link(location = "Room 4B (https://zoom.us/j/123)").place)
        assertEquals("Room 4B", link(location = "Room 4B <https://zoom.us/j/123>").place)
        assertEquals("Room", link(location = "Room [https://zoom.us/j/1]").place)
        assertEquals("Room 4B", link(location = "(https://zoom.us/j/123) Room 4B").place)
        // Sentence punctuation after a link goes with the link.
        assertEquals("Room 4B", link(location = "Room 4B, https://zoom.us/j/1.").place)
        assertEquals("Meet in Room 5 or at", link(location = "Meet in Room 5 or at https://zoom.us/j/1!").place)
        assertEquals("Room 5", link(location = "https://zoom.us/j/1. Room 5").place)
    }

    @Test
    fun `brackets around a removed schemeless link are not left in the place`() {
        val inBrackets = link(location = "(zoom.us/j/123) Room 4B")
        assertEquals("Room 4B", inBrackets.place)
        assertEquals("https://zoom.us/j/123", assertLink(inBrackets).url)
        // Mid-place, the schemeless link leaves the same place as the https:// one.
        assertEquals(
            link(location = "Room 4B (https://zoom.us/j/123) Floor 2").place,
            link(location = "Room 4B (zoom.us/j/123) Floor 2").place,
        )
        assertEquals("Room 4B", link(location = "Room 4B <meet.google.com/abc-defg-hij>").place)
    }

    @Test
    fun `a schemeless link on a company subdomain keeps the whole host`() {
        val display = link(location = "acme.zoom.us/j/123")
        val meeting = assertLink(display)
        assertEquals("https://acme.zoom.us/j/123", meeting.url)
        assertEquals("acme.zoom.us", meeting.host)
        assertEquals("Zoom", meeting.platformName)
        assertNull(display.place)
        assertEquals("https://us02web.zoom.us/j/9", assertLink(link(location = "Room 1, us02web.zoom.us/j/9")).url)
    }

    @Test
    fun `a schemeless link whose host only ends like a meeting domain is not a meeting`() {
        // Without a scheme only a whole host counts: "notzoom.us" is not zoom.us.
        val display = link(location = "notzoom.us/j/123")
        assertNull(display.link)
        assertEquals("notzoom.us/j/123", display.place)
    }

    @Test
    fun `a location without a link keeps its own brackets`() {
        assertEquals("Room (4B)", link(location = "Room (4B)").place)
    }

    @Test
    fun `each platform's join path in notes is found`() {
        for ((notes, expected) in listOf(
            "Join: https://teams.live.com/meet/1234567890123?p=AbCdEf" to "https://teams.live.com/meet/1234567890123?p=AbCdEf",
            "Webinar: https://example.zoom.us/w/12345678901?tk=AbC" to "https://example.zoom.us/w/12345678901?tk=AbC",
            "My room: https://example.zoom.us/my/someone" to "https://example.zoom.us/my/someone",
            "Call: https://facetime.apple.com/join#v=1&p=abc&k=def" to "https://facetime.apple.com/join#v=1&p=abc&k=def",
            "Join: https://meeting.zoho.in/join?key=123456789" to "https://meeting.zoho.in/join?key=123456789",
        )) {
            assertEquals(notes, expected, link(notes = notes).link?.url)
        }
    }

    @Test
    fun `french outlook notes resolve the join link`() {
        val notes = "Microsoft Teams Besoin d'aide ? <https://aka.ms/JoinTeamsMeeting?omkt=fr-FR>\n" +
            "Rejoignez la réunion maintenant <$teamsJoin>\nID de la réunion : 123 456 789 012\n" +
            "Code secret : AbCdEf\nPour les organisateurs : Options de réunion <$meetingOptions>"
        val display = link(location = "Réunion Microsoft Teams", notes = notes)

        assertEquals(teamsJoin, assertLink(display).url)
        assertNull(display.place)
    }

    @Test
    fun `notes cut at the scan limit never yield a cut join link`() {
        // The Zoom link straddles the limit: the cut half must not become a shorter meeting id.
        val before = "x".repeat(8192 - 30) + " "
        val notes = before + "https://zoom.us/j/12345678901234567890 more"
        assertNull(link(notes = notes).link)
    }
}
