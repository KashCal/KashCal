package org.onekash.kashcal.domain.share

import org.onekash.kashcal.data.contacts.ContactEventUtils
import org.onekash.kashcal.data.db.entity.Event
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/**
 * Builds a standalone, non-recurring copy of one occurrence of [event] for the .ics the share
 * card attaches, so the recipient can add that one event and never the series.
 *
 * The copy has no stored ICS, so IcsPatcher generates it fresh
 * ([org.onekash.kashcal.util.IcsExporter.shareCopyText] passes none): the patch path keeps
 * ATTENDEE, ORGANIZER, RECURRENCE-ID and X-* properties from the original CalDAV body, so a
 * synced event would leak every attendee's email and RSVP.
 *
 * Cleared, so none of the sender's data or series state reaches the recipient:
 *  - `rrule`, `rdate`, `exdate`, `originalEventId` and `originalInstanceTime`, so the VEVENT has
 *    no RRULE, RDATE, EXDATE or RECURRENCE-ID.
 *  - `organizerEmail`, `organizerName`, `organizerSentBy` and `organizerScheduleStatus`: the
 *    recipient shouldn't get an ORGANIZER naming the sender, and some receiving calendars treat
 *    ORGANIZER as an iTIP-routing trigger.
 *  - `extraProperties` (the sender's X-* extensions), `etag` and `caldavUrl`.
 *
 * Set fresh:
 *  - `uid`: a random UUID, so the recipient's calendar inserts a new event instead of updating
 *    the sender's.
 *  - `startTs` and `endTs`: the tapped occurrence, all-day ranges as whole
 *    days ([normalizeAllDay]).
 *  - `dtstamp`, `createdAt` and `updatedAt`: [nowMs]; DTSTAMP is when the iCalendar object was
 *    created (RFC 5545 §3.8.7.2).
 *  - `id`: 0, since the copy is never stored in Room.
 *  - `title`: [title], the one the card shows.
 *  - `description`: the notes the app shows ([ContactEventUtils.visibleNotes]).
 *
 * Every other field (location, timezone, all-day flag, color and so on) is kept. Does no I/O;
 * [nowMs] is a parameter so tests can pin it.
 */
fun singleOccurrenceForShare(
    event: Event,
    occurrenceStartTs: Long,
    occurrenceEndTs: Long,
    nowMs: Long = System.currentTimeMillis(),
    title: String = event.title,
): Event {
    val (normalizedStart, normalizedEnd) = normalizeAllDay(occurrenceStartTs, occurrenceEndTs, event.isAllDay)
    return event.copy(
        id = 0L,
        uid = UUID.randomUUID().toString(),
        title = title,
        description = ContactEventUtils.visibleNotes(event),
        startTs = normalizedStart,
        endTs = normalizedEnd,
        rrule = null,
        rdate = null,
        exdate = null,
        originalEventId = null,
        originalInstanceTime = null,
        organizerEmail = null,
        organizerName = null,
        organizerSentBy = null,
        organizerScheduleStatus = null,
        extraProperties = null,
        etag = null,
        caldavUrl = null,
        dtstamp = nowMs,
        createdAt = nowMs,
        updatedAt = nowMs,
    )
}

/**
 * Returns an all-day range widened to whole days: UTC midnight of [startTs]'s date to
 * 23:59:59.999 UTC of [endTs]'s date. Both dates are read in UTC, where all-day times are stored
 * and where the preview ([shareCardZone]) and the ICS DATE serializer read them. The row's zone
 * says nothing about them. A timed range is returned unchanged.
 */
internal fun normalizeAllDay(
    startTs: Long,
    endTs: Long,
    isAllDay: Boolean,
): Pair<Long, Long> {
    if (!isAllDay) return startTs to endTs
    val startDate = Instant.ofEpochMilli(startTs).atZone(ZoneOffset.UTC).toLocalDate()
    val endDate = Instant.ofEpochMilli(endTs).atZone(ZoneOffset.UTC).toLocalDate()
    val newStart = startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    // The end is inclusive, like a stored all-day endTs; EventToICalEventMapper.exclusiveEndTs
    // adds 1 ms for the RFC 5545 exclusive DTEND. May 31 to Jun 3 gives an end of
    // Jun 3 23:59:59.999 UTC and DTEND=20260604.
    val newEnd = endDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() +
        (24L * 60 * 60 * 1000 - 1)
    return newStart to newEnd
}

/**
 * Returns the zone the share-card preview reads [Event.startTs] and [Event.endTs] in.
 *
 * All-day events always read in UTC. Local, ICS, CalDAV and device events all store an all-day
 * start at UTC midnight, but `Event.timezone` differs between them (null for ICS DATE values and
 * events created all-day, the series' zone for an occurrence edited to all-day, "UTC" or
 * whatever the sync adapter wrote for device events), and reading a UTC midnight in a zone west
 * of UTC shows the previous day.
 *
 * Timed events read in their own zone, falling back to the system zone for a null, blank or
 * invalid id, so a non-IANA name such as "Pacific Standard Time" doesn't crash the share
 * flow.
 */
fun shareCardZone(timezone: String?, isAllDay: Boolean): ZoneId {
    if (isAllDay) return UTC_ZONE
    return timezone?.takeIf { it.isNotBlank() }
        ?.let { runCatching { ZoneId.of(it) }.getOrNull() }
        ?: ZoneId.systemDefault()
}

private val UTC_ZONE: ZoneId = ZoneId.of("UTC")
