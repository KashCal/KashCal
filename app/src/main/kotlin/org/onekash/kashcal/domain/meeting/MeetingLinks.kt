package org.onekash.kashcal.domain.meeting

import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.domain.model.DisplayEvent
import org.onekash.kashcal.util.text.MEETING_DOMAINS
import org.onekash.kashcal.util.text.UrlType
import org.onekash.kashcal.util.text.ZOHO_MEETING_HOSTS
import org.onekash.kashcal.util.text.cleanHtmlEntities
import org.onekash.kashcal.util.text.displayHost
import org.onekash.kashcal.util.text.extractUrls
import org.onekash.kashcal.util.text.getUrlDisplayText
import org.onekash.kashcal.util.text.hostIsOrUnder
import org.onekash.kashcal.util.text.isMeetingUrl
import org.onekash.kashcal.util.text.isValidUrl
import org.onekash.kashcal.util.text.normalizeUrl
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/**
 * A video meeting's join link.
 *
 * @param url the link Join opens and Copy copies
 * @param platformName the name shown in place of the link ("Microsoft Teams")
 * @param host the link's host, lowercased and without www., shown under the name so the user sees
 *   where Join goes
 */
data class MeetingLink(
    val url: String,
    val platformName: String,
    val host: String,
)

/**
 * What an event's location shows: its meeting [link], if any, and the [place] left once links
 * are taken out of the location.
 */
data class MeetingDisplay(
    val link: MeetingLink?,
    val place: String?,
) {
    /**
     * Returns the one-line text for surfaces without room for an icon ("Conference Room 4B ·
     * Zoom"), or null when there is neither a place nor a link.
     */
    fun compactText(): String? =
        listOfNotNull(place, link?.platformName).joinToString(" · ").ifEmpty { null }
}

/**
 * Resolves an event's meeting link and place.
 *
 * The link is the first found, in this order: a vendor property in [extraProperties] (Outlook's
 * `X-MICROSOFT-SKYPETEAMSMEETINGURL`, Google's `X-GOOGLE-CONFERENCE`), a meeting link in
 * [location], a meeting [url] property, a join link in the first [MEETING_NOTES_SCAN_CHARS] of
 * the notes ([description]), and the Teams join anchor of the HTML notes (`X-ALT-DESC`). Outlook
 * Web invites carry their link only in the last and the first of these. Every source counts only
 * on a meeting host ([isMeetingUrl]), so a lookalike host gets no platform name; notes count only
 * join-shaped links ([isJoinShaped]), so the other links of an invitation's text ("Meeting
 * options", local numbers) are skipped. Outlook Safe Links are unwrapped first, and the link is
 * the meeting's own URL.
 *
 * The place is [location] with every web link taken out: a meeting link is removed (with the
 * brackets around it) and any other web link is replaced by its host, so no URL is left. A
 * location without a web link is the place as written. When a link was found and the place only
 * names its platform ("Zoom meeting", Outlook's "Microsoft Teams Meeting" and its translations),
 * there is no place.
 */
fun resolveMeetingDisplay(
    location: String?,
    url: String?,
    description: String?,
    extraProperties: Map<String, String>? = null,
): MeetingDisplay {
    val located = location?.takeIf { it.isNotBlank() }?.let(::splitLocation)
    val link = vendorLink(extraProperties)
        ?: located?.link
        ?: url?.let(::meetingLinkFor)
        ?: description?.takeIf { it.isNotBlank() }?.let(::notesLink)
        ?: extraProperties?.let(::htmlNotesLink)
    val place = located?.place?.takeUnless { link != null && namesPlatform(it, link.platformName) }
    return MeetingDisplay(link, place)
}

/** Returns [resolveMeetingDisplay] over this event's location, URL, notes and vendor properties. */
fun Event.meetingDisplay(): MeetingDisplay = resolveMeetingDisplay(location, url, description, extraProperties)

/** Returns [resolveMeetingDisplay] for this event; a device event has only location and notes. */
fun DisplayEvent.meetingDisplay(): MeetingDisplay = when (this) {
    is DisplayEvent.Room -> event.meetingDisplay()
    is DisplayEvent.Device -> resolveMeetingDisplay(location, url = null, description = description)
}

/**
 * Returns [raw] as a meeting link: on a meeting host after Outlook Safe Links are unwrapped, else
 * null.
 */
fun meetingLinkFor(raw: String): MeetingLink? {
    val url = unwrapSafeLink(normalizeUrl(raw.trim()))
    if (!isValidUrl(url) || !isMeetingUrl(url)) return null
    return MeetingLink(url = url, platformName = getUrlDisplayText(url), host = displayHost(url))
}

private class SplitLocation(val link: MeetingLink?, val place: String?)

// Characters left around a removed link, trimmed from both ends of the place, and the brackets a
// link was written in ("Room 4B (https://...)", "<https://...>").
private const val PLACE_SEPARATORS = " \t\r\n,;·|-–—:"
private val EMPTY_BRACKETS = Regex("""\(\s*\)|<\s*>|\[\s*]""")

private fun splitLocation(location: String): SplitLocation {
    val webLinks = extractUrls(location).filter { it.type == UrlType.MEETING || it.type == UrlType.WEB }
    // A location without a web link is shown exactly as written.
    if (webLinks.isEmpty()) return SplitLocation(link = null, place = location)
    var link: MeetingLink? = null
    val place = StringBuilder()
    var last = 0
    for (detected in webLinks) {
        // Defensive: extractUrls doesn't return overlapping links today, and an overlap here would
        // make the place range run backwards.
        if (detected.startIndex < last) continue
        place.append(location, last, detected.startIndex)
        if (detected.type == UrlType.MEETING) {
            if (link == null) link = meetingLinkFor(detected.url)
        } else {
            place.append(displayHost(detected.url))
        }
        last = detected.endIndex - trailingBrackets(location.substring(detected.startIndex, detected.endIndex), detected.url)
    }
    place.append(location, last, location.length)
    val trimmed = place.toString()
        .replace(EMPTY_BRACKETS, "")
        .trimEnd { it in PLACE_SEPARATORS || it in "(<[" }
        .trimStart { it in PLACE_SEPARATORS || it in ")>]" }
    return SplitLocation(link, trimmed.ifEmpty { null })
}

/**
 * Returns how many closing brackets at the end of [raw] the normalized [url] left out, so they stay
 * in the place and the bracket pair around the link is removed whole. Other punctuation the link
 * left out ("https://.../1.") goes with the link. Relies on [normalizeUrl] only trimming, cutting
 * trailing punctuation and prefixing https:// to a schemeless link.
 */
private fun trailingBrackets(raw: String, url: String): Int {
    val core = if (raw.startsWith("http", ignoreCase = true)) url else url.removePrefix("https://")
    val leftOut = raw.drop(core.length.coerceAtMost(raw.length))
    return leftOut.takeLastWhile { it in ")]>" }.length.coerceAtMost(leftOut.length)
}

// Vendor properties holding the join URL, matched on the property name before any parameter.
private val VENDOR_PROPERTIES = setOf("X-MICROSOFT-SKYPETEAMSMEETINGURL", "X-GOOGLE-CONFERENCE")

private fun propertyName(key: String) = key.substringBefore(';').uppercase(Locale.ROOT)

private fun vendorLink(extraProperties: Map<String, String>?): MeetingLink? =
    extraProperties?.entries?.firstNotNullOfOrNull { (key, value) ->
        if (propertyName(key) in VENDOR_PROPERTIES) meetingLinkFor(value) else null
    }

/**
 * How much of an event's notes is read for its meeting link. Real invites put the join link
 * within their first 1,600 characters.
 */
const val MEETING_NOTES_SCAN_CHARS = 8192

/**
 * Returns the join link in an invitation's notes: the first join-shaped meeting link, except
 * that a Teams `/meet/` link beats the legacy `/l/meetup-join/` copy Outlook lists as "System
 * reference". Notes naming no meeting host or Safe Links aren't scanned.
 */
private fun notesLink(description: String): MeetingLink? {
    val text = cleanHtmlEntities(scannedNotes(description))
    if (!mentionsMeetingHost(text)) return null
    val joinLinks = extractUrls(text)
        .filter { it.type == UrlType.MEETING || it.type == UrlType.WEB }
        .mapNotNull { meetingLinkFor(it.url) }
        .filter { isJoinShaped(it.url) }
    return joinLinks.firstOrNull { isTeamsShortLink(it.url) } ?: joinLinks.firstOrNull()
}

/**
 * Returns the first [MEETING_NOTES_SCAN_CHARS] characters of [description], cut back to the last
 * whitespace when the notes reach the limit, so a link split at the limit isn't read as a shorter
 * one. The inbox's copy of longer notes is exactly that long, so notes of exactly the limit are
 * cut too, and a join link as their very last word is lost.
 */
private fun scannedNotes(description: String): String {
    if (description.length < MEETING_NOTES_SCAN_CHARS) return description
    val head = description.take(MEETING_NOTES_SCAN_CHARS)
    val cut = head.indexOfLast { it.isWhitespace() }
    return if (cut > 0) head.take(cut) else head
}

private fun mentionsMeetingHost(text: String): Boolean =
    MEETING_DOMAINS.any { text.contains(it, ignoreCase = true) } ||
        text.contains(SAFE_LINKS_HOST, ignoreCase = true)

private val ANCHOR_TAG = Regex("""<a\b[^>]*>""", RegexOption.IGNORE_CASE)

// Teams marks its join anchor with this id; a forwarded or re-rendered copy prefixes "x_".
private const val TEAMS_JOIN_ANCHOR = "meet_invite_block.action.join_link"
private val TEAMS_JOIN_ANCHOR_ID =
    Regex("""\bid\s*=\s*"(?:x_)?meet_invite_block\.action\.join_link"""", RegexOption.IGNORE_CASE)
private val HREF = Regex("""\bhref\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)

/** Returns the Teams join anchor's link from the HTML notes (`X-ALT-DESC`). */
private fun htmlNotesLink(extraProperties: Map<String, String>): MeetingLink? {
    val html = extraProperties.entries.firstOrNull { propertyName(it.key) == "X-ALT-DESC" }?.value
        ?: return null
    if (!html.contains(TEAMS_JOIN_ANCHOR, ignoreCase = true)) return null
    return ANCHOR_TAG.findAll(html)
        .filter { TEAMS_JOIN_ANCHOR_ID.containsMatchIn(it.value) }
        .firstNotNullOfOrNull { tag ->
            HREF.find(tag.value)?.let { meetingLinkFor(cleanHtmlEntities(it.groupValues[1])) }
        }
}

private const val SAFE_LINKS_HOST = "safelinks.protection.outlook.com"

/**
 * Returns the target of an Outlook Safe Links URL (`*.safelinks.protection.outlook.com/?url=...`),
 * or [url] itself. Join opens the target, so it reaches the meeting app directly.
 */
private fun unwrapSafeLink(url: String): String {
    val uri = try {
        URI(url)
    } catch (_: Exception) {
        return url
    }
    val host = uri.host?.lowercase(Locale.ROOT) ?: return url
    if (!hostIsOrUnder(host, SAFE_LINKS_HOST)) return url
    val target = uri.rawQuery?.split('&')?.firstOrNull { it.startsWith("url=") }?.removePrefix("url=")
        ?: return url
    return try {
        URLDecoder.decode(target, Charsets.UTF_8.name())
    } catch (_: Exception) {
        url
    }
}

private val MEET_CODE_PATH = Regex("^/[a-z]{3}-[a-z]{4}-[a-z]{3}$")
private val TEAMS_SHORT_PATH = Regex("^/meet/\\d+")

private fun isTeamsHost(host: String) =
    hostIsOrUnder(host, "teams.microsoft.com") || hostIsOrUnder(host, "teams.live.com")

/**
 * Returns whether a meeting [url] is a join link rather than another page of the platform, by the
 * paths real Teams, Zoom, Meet, FaceTime and Zoho invites use. Other platforms aren't probed, so
 * any path but `/` counts there.
 */
private fun isJoinShaped(url: String): Boolean {
    val uri = try {
        URI(url)
    } catch (_: Exception) {
        return false
    }
    val host = uri.host?.lowercase(Locale.ROOT) ?: return false
    val path = uri.rawPath.orEmpty()
    return when {
        isTeamsHost(host) -> path.startsWith("/l/meetup-join/") || TEAMS_SHORT_PATH.containsMatchIn(path)
        hostIsOrUnder(host, "zoom.us") -> path.startsWith("/j/") || path.startsWith("/w/") || path.startsWith("/my/")
        hostIsOrUnder(host, "meet.google.com") -> MEET_CODE_PATH.matches(path)
        hostIsOrUnder(host, "facetime.apple.com") || ZOHO_MEETING_HOSTS.any { hostIsOrUnder(host, it) } ->
            path.startsWith("/join")
        else -> path.length > 1
    }
}

private fun isTeamsShortLink(url: String): Boolean = try {
    val uri = URI(url)
    isTeamsHost(uri.host?.lowercase(Locale.ROOT).orEmpty()) && TEAMS_SHORT_PATH.containsMatchIn(uri.rawPath.orEmpty())
} catch (_: Exception) {
    false
}

// Location texts that only name the platform, beyond "<name>" and "<name> meeting": Outlook's
// French and German Teams phrases and Calendly's Meet phrase, seen in real invites. Keyed by the
// platform names getUrlDisplayText gives.
private val PLATFORM_PHRASES = mapOf(
    "Microsoft Teams" to setOf("réunion microsoft teams", "microsoft teams-besprechung"),
    "Google Meet" to setOf("google meet (instructions in description)"),
)

private fun namesPlatform(place: String, platformName: String): Boolean {
    val text = place.trim().lowercase(Locale.ROOT)
    val name = platformName.lowercase(Locale.ROOT)
    return text == name || text == "$name meeting" || text in PLATFORM_PHRASES[platformName].orEmpty()
}
