package org.onekash.kashcal.data.ics

import android.util.Log
import org.onekash.icaldav.model.EventStatus
import org.onekash.icaldav.model.ICalEvent
import org.onekash.icaldav.model.ParseResult
import org.onekash.icaldav.parser.ICalParser
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.data.db.entity.IcsSubscription
import org.onekash.kashcal.sync.parser.icaldav.ICalEventMapper

private const val TAG = "IcsParserService"

/**
 * Parses ICS subscription feeds and imported ICS files with the icaldav [ICalParser], which
 * includes exception events (RECURRENCE-ID).
 *
 * [parseFeed] drops attendees and applies cancellations ([applyCancellations]): ICS subscriptions
 * are read-only, so cancelled events should not appear. [parseForImport] keeps both for a file
 * import.
 */
object IcsParserService {

    private val parser = ICalParser()

    /**
     * Returns true if [content] has a VCALENDAR wrapper, whatever components it holds.
     *
     * A substring check only; it doesn't parse. A feed whose server removed every event sends a
     * calendar with no components or only a VTIMEZONE (RFC 5545 §3.6 accepts any component), and
     * the refresh must read that as no events, or the removed events stay. A body without both
     * markers fails, such as most HTML pages or a download cut off before END:VCALENDAR.
     */
    fun isValidIcs(content: String): Boolean {
        return content.contains("BEGIN:VCALENDAR") &&
            content.contains("END:VCALENDAR")
    }

    /** What [parseFeed] read: the kept [events] and [parsedCount], the events read in all. */
    data class ParsedFeed(val events: List<Event>, val parsedCount: Int)

    /** Returns [parseFeed]'s events. */
    fun parseIcsContent(
        content: String,
        calendarId: Long,
        subscriptionId: Long
    ): List<Event> = parseFeed(content, calendarId, subscriptionId).events

    /**
     * Parses [content] into events, applies its cancellations ([applyCancellations]), and
     * counts every event read before they were dropped (0 when parsing fails), so a feed of only
     * cancelled events isn't taken for one that failed to parse.
     *
     * @param calendarId assigned to every parsed event.
     * @param subscriptionId builds each event's `caldavUrl` source key
     *   ([IcsSubscription.eventSourcePrefix] plus the event's import id).
     */
    fun parseFeed(
        content: String,
        calendarId: Long,
        subscriptionId: Long
    ): ParsedFeed {
        val result = parser.parseAllEvents(content)
        return when (result) {
            is ParseResult.Success -> {
                val events = applyCancellations(result.value)
                    .map { icalEvent ->
                        // Attendees are dropped: subscriptions are read-only copies; a file
                        // import reads them through [parseForImport].
                        ICalEventMapper.toEntity(
                            icalEvent = icalEvent,
                            rawIcal = null,
                            calendarId = calendarId,
                            caldavUrl = "${IcsSubscription.eventSourcePrefix(subscriptionId)}${icalEvent.importId}",
                            etag = null
                        ).event
                    }
                val dropped = result.value.size - events.size
                Log.d(TAG, "Parsed ${events.size} events from ICS (dropped $dropped cancelled or superseded)")
                ParsedFeed(events, result.value.size)
            }
            is ParseResult.Error -> {
                Log.e(TAG, "Failed to parse ICS content: ${result.error.message}")
                ParsedFeed(emptyList(), 0)
            }
        }
    }

    /**
     * Returns [events] without the CANCELLED ones, each cancelled occurrence made an excluded date
     * of its series.
     *
     * A CANCELLED component with a RECURRENCE-ID cancels that instance (RFC 5545 §3.8.4.4).
     * Feeds publish it without an EXDATE on the master, so if it were only dropped, the rule would
     * show the day as a normal occurrence. [ICalEventMapper.toEntity] converts an excluded date to
     * the master's value type, so a RECURRENCE-ID that is a date works on a timed series.
     * RANGE=THISANDFUTURE isn't read: the instances after the cancelled one stay.
     *
     * When a feed has several copies of one instance, the one with the highest SEQUENCE counts,
     * then the latest DTSTAMP, then the first in the feed (RFC 5546 §5.3). If that one is
     * CANCELLED, the live copies are dropped too.
     */
    private fun applyCancellations(events: List<ICalEvent>): List<ICalEvent> {
        val masterStarts = events.filter { it.recurrenceId == null }.associate { it.uid to it.dtStart }
        fun instanceOf(event: ICalEvent): Pair<String, Long>? =
            ICalEventMapper.normalizeRecurrenceId(event.recurrenceId, masterStarts[event.uid])
                ?.let { event.uid to it.timestamp }

        val cancelled = events.filter { it.recurrenceId != null }
            .groupBy(::instanceOf)
            .mapValues { (_, copies) ->
                copies.maxWith(compareBy({ it.sequence }, { it.dtstamp?.timestamp ?: Long.MIN_VALUE }))
            }
            .filterValues { it.status == EventStatus.CANCELLED }
        val excludedDates = cancelled.values.groupBy({ it.uid }, { it.recurrenceId })

        return events
            .filter { it.status != EventStatus.CANCELLED && instanceOf(it) !in cancelled }
            .map { event ->
                val excluded = excludedDates[event.uid].orEmpty().filterNotNull()
                if (event.recurrenceId != null || excluded.isEmpty()) event
                else event.copy(exdates = event.exdates + excluded)
            }
    }

    /**
     * Parses an ICS file for a one-shot import, keeping what [parseIcsContent] drops for
     * subscriptions: the METHOD, ORGANIZER and ATTENDEE rows, and CANCELLED components (a
     * cancellation has to reach the event it cancels). Returns null when the file doesn't parse.
     *
     * Each component is mapped as the pull maps it, with `calendarId` 0 and no URL, its
     * `itipDtstamp` set to the file's DTSTAMP, and the file's SCHEDULE-STATUS receipts cleared
     * (they describe a server's delivery, not this import). An exception is mapped with its
     * group's master DTSTART so its RECURRENCE-ID normalizes as the pull's does.
     *
     * Every component of a group carries the group's text from the file as [ImportedComponent.ics]
     * ([ImportedCopy]; the rules for a file's copy are on [Event.holdsFileCopy]). A group whose
     * copy doesn't re-parse to the same (UID, RECURRENCE-ID) set, or whose copy can't be built,
     * gets none and imports from its fields alone.
     */
    fun parseForImport(content: String): IcsImportFile? {
        val result = parser.parseWithMethod(content)
        if (result !is ParseResult.Success) {
            Log.e(TAG, "Failed to parse ICS file for import: ${(result as? ParseResult.Error)?.error?.message}")
            return null
        }
        val thisAndFuture = thisAndFutureKeys(content)
        val method = ImportMethod.fromValue(result.value.method?.name)
        val copies = copiesOf(content, dropAlarms = method?.isInvitation == true)
        val groups = result.value.events.groupBy { it.uid }.map { (uid, icalEvents) ->
            val masters = icalEvents.filter { it.recurrenceId == null }
            val masterDtStart = masters.singleOrNull()?.dtStart
            val copy = verifiedCopy(copies[uid], icalEvents)
            fun component(icalEvent: org.onekash.icaldav.model.ICalEvent): ImportedComponent {
                val mapped = ICalEventMapper.toEntity(
                    icalEvent = icalEvent,
                    rawIcal = copy,
                    calendarId = 0,
                    caldavUrl = null,
                    etag = null,
                    masterDtStart = if (icalEvent.recurrenceId != null) masterDtStart else null,
                )
                val recurrenceDigits = icalEvent.recurrenceId?.toICalString()?.let(::digitsOf)
                return ImportedComponent(
                    event = mapped.event.copy(
                        organizerScheduleStatus = null,
                        itipDtstamp = icalEvent.dtstamp?.timestamp,
                    ),
                    attendees = mapped.attendees.map { row ->
                        ImportedAttendee(
                            address = row.address,
                            displayName = row.displayName,
                            role = row.role,
                            partstat = row.partstat,
                            cutype = row.cutype,
                            rsvp = row.rsvp,
                            delegatedFrom = row.delegatedFrom,
                            delegatedTo = row.delegatedTo,
                            member = row.member,
                            sentBy = row.sentBy,
                        )
                    },
                    thisAndFuture = recurrenceDigits != null && "$uid|$recurrenceDigits" in thisAndFuture,
                    ics = mapped.ics,
                )
            }
            ImportGroup(
                uid = uid,
                masters = masters.map(::component),
                exceptions = icalEvents.filter { it.recurrenceId != null }.map(::component),
            )
        }
        return IcsImportFile(method, groups)
    }

    /** Returns [ImportedCopy.build]'s copies, or none when the text can't be scanned. */
    private fun copiesOf(content: String, dropAlarms: Boolean): Map<String, String> = try {
        ImportedCopy.build(content, dropAlarms)
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't keep the file's text: ${e.javaClass.simpleName}")
        emptyMap()
    } catch (e: StackOverflowError) {
        Log.w(TAG, "Couldn't keep the file's text: ${e.javaClass.simpleName}")
        emptyMap()
    }

    /**
     * Returns [copy] when it parses to the same (UID, RECURRENCE-ID) set as [events], the group
     * the parser read from the whole file; null otherwise, so a copy the text scan got wrong is
     * never stored.
     */
    internal fun verifiedCopy(copy: String?, events: List<org.onekash.icaldav.model.ICalEvent>): String? =
        copy?.takeIf { identities(it) == events.map(::identity).toSet() }

    /** Returns the (UID, RECURRENCE-ID) set [copy] parses to, empty when it doesn't parse. */
    private fun identities(copy: String): Set<Pair<String, String?>> = try {
        (parser.parseAllEvents(copy).getOrNull() ?: emptyList()).map(::identity).toSet()
    } catch (e: Exception) {
        emptySet()
    }

    private fun identity(event: org.onekash.icaldav.model.ICalEvent): Pair<String, String?> =
        event.uid to event.recurrenceId?.toICalString()

    /**
     * Returns "uid|digits" keys for every RECURRENCE-ID in [content] that carries
     * RANGE=THISANDFUTURE: the parsed model drops the RANGE parameter (RFC 5545 §3.2.13), so it
     * is read from the unfolded text, one VEVENT at a time.
     */
    private fun thisAndFutureKeys(content: String): Set<String> {
        val unfolded = content.replace(Regex("""\r?\n[ \t]"""), "")
        return Regex("""BEGIN:VEVENT(.*?)END:VEVENT""", RegexOption.DOT_MATCHES_ALL)
            .findAll(unfolded)
            .mapNotNull { block ->
                val lines = block.groupValues[1].lines()
                val uid = lines.firstOrNull { it.startsWith("UID:", ignoreCase = true) }
                    ?.substringAfter(':')?.trim() ?: return@mapNotNull null
                val recurrenceId = lines.firstOrNull { it.startsWith("RECURRENCE-ID", ignoreCase = true) }
                    ?: return@mapNotNull null
                val params = recurrenceId.substringBefore(':')
                if (!params.contains("RANGE=THISANDFUTURE", ignoreCase = true)) return@mapNotNull null
                "$uid|${digitsOf(recurrenceId.substringAfterLast(':'))}"
            }
            .toSet()
    }

    private fun digitsOf(value: String): String = value.filter { it.isDigit() }.take(14)

    /**
     * Returns the calendar name from [content], or null if it doesn't parse or has none.
     *
     * Prefers RFC 7986 NAME over X-WR-CALNAME (`ICalCalendar.effectiveName`), falling back to
     * PRODID when neither is set. Only tests call it.
     */
    fun getCalendarName(content: String): String? {
        val calendar = parser.parse(content).getOrNull() ?: return null
        calendar.effectiveName?.let { return it }
        return calendar.prodId?.takeIf { it.isNotBlank() }
    }
}
