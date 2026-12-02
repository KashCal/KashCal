package org.onekash.kashcal.data.calendar_provider

import org.onekash.icaldav.model.ICalDateTime
import org.onekash.kashcal.util.DateTimeUtils
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * The EXDATE column of CalendarProvider's Events table.
 *
 * The platform stores it as lines separated by newlines, each an optional `zone;` prefix and
 * comma-separated stamps, each parsed as it stands (no trimming): `yyyyMMdd'T'HHmmss'Z'`, a local
 * `yyyyMMdd'T'HHmmss` read in the line's zone (UTC without a prefix), or a `yyyyMMdd` date
 * (RecurrenceSet.parseRecurrenceDates in frameworks/opt/calendar). A stamp it can't parse, an
 * empty one between commas included, makes it skip the whole series, so a list this file can't
 * read is not rewritten, only added to. This file is stricter than the platform in one place: a
 * UTC stamp with characters after its `Z` (a carriage return, a space) is unreadable here and
 * read by the platform. It is looser in others: an empty line, a prefix with nothing after it
 * and a blank list read as no stamps here, where the platform skips the series; such a list is
 * rewritten by [mergedExdate].
 */

/** One stored EXDATE stamp and the instant it names, or null when [readExdate] can't read it. */
internal data class ExdateStamp(val text: String, val instant: Long?)

/**
 * Reads a series' stored EXDATE, stamp by stamp.
 *
 * A stamp is unreadable when it isn't one of the forms in the file header. It is also unreadable
 * when its line's prefix isn't a zone id, when it is a date on a timed series, or when it is a
 * time on an all-day series that isn't UTC midnight: the platform reads those three as other
 * instants than the occurrence a reader would expect. Empty strings at the end of a line's split
 * are dropped, as the platform's Java split drops them.
 */
internal fun readExdate(exdate: String, isAllDay: Boolean): List<ExdateStamp> =
    exdate.split('\n').dropLastWhile { it.isEmpty() }.flatMap { line ->
        val prefixEnd = line.indexOf(';')
        val zone = if (prefixEnd < 0) ZoneOffset.UTC else runCatching { ZoneId.of(line.substring(0, prefixEnd)) }.getOrNull()
        line.substring(prefixEnd + 1).split(',').dropLastWhile { it.isEmpty() }
            .map { ExdateStamp(it, zone?.let { z -> readExdateStamp(it, isAllDay, z) }) }
    }

/**
 * Returns series EXDATE [existing] with the occurrence at [occurrenceTs] added, or null when it
 * already excludes that occurrence.
 *
 * When every stamp reads ([readExdate]), the list is rewritten as one line in one form (dates
 * for an all-day series, UTC stamps otherwise) with repeats dropped. When one doesn't, the
 * stored text is kept, less trailing whitespace, and the new stamp is added on a line of its own.
 *
 * @param occurrenceTs the occurrence's original start; UTC midnight for an all-day series
 */
internal fun mergedExdate(existing: String?, occurrenceTs: Long, isAllDay: Boolean): String? {
    val newStamp = formatExdateStamp(occurrenceTs, isAllDay)
    if (existing.isNullOrBlank()) return newStamp
    val stamps = readExdate(existing, isAllDay)
    if (stamps.any { it.instant == occurrenceTs }) return null
    val instants = stamps.mapNotNull { it.instant }
    if (instants.size == stamps.size) {
        return (instants.map { formatExdateStamp(it, isAllDay) } + newStamp).distinct().joinToString(",")
    }
    return existing.trimEnd() + "\n" + newStamp
}

private fun readExdateStamp(stamp: String, isAllDay: Boolean, zone: ZoneId): Long? {
    if (!EXDATE_STAMP.matches(stamp) || (stamp.length == 8 && !isAllDay)) return null
    val instant = runCatching { ICalDateTime.parse(stamp, zone.id).timestamp }.getOrNull() ?: return null
    return instant.takeIf { !isAllDay || DateTimeUtils.normalizeToUtcMidnight(it) == it }
}

private fun formatExdateStamp(ts: Long, isAllDay: Boolean): String =
    ICalDateTime.fromTimestamp(ts, timezone = null, isDate = isAllDay).toICalString()

/** The stamp forms in the file header. */
private val EXDATE_STAMP = Regex("""\d{8}(T\d{6}Z?)?""")
