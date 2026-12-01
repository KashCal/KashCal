package org.onekash.kashcal.domain.meeting

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * When a meeting's Join is the thing to do now: the event sheet fills its Join button and the
 * agenda and month-list cards show a Join chip.
 *
 * Reminder notifications offer Join whenever they fire; this window doesn't gate them.
 */
object JoinWindow {

    /**
     * How long before the start Join is emphasized. Close enough to the start that a filled Join
     * means "now", and independent of reminder offsets, so a one-hour reminder doesn't keep it
     * filled for an hour.
     */
    val LEAD: Duration = 10.minutes

    /**
     * Returns whether [nowMs] is from [LEAD] before [startTs] through [endTs], both inclusive.
     * Always false for an all-day, declined or cancelled event.
     */
    fun isOpen(
        startTs: Long,
        endTs: Long,
        nowMs: Long,
        isAllDay: Boolean,
        isDeclinedByMe: Boolean,
        isCancelled: Boolean,
    ): Boolean {
        if (isAllDay || isDeclinedByMe || isCancelled) return false
        return nowMs >= startTs - LEAD.inWholeMilliseconds && nowMs <= endTs
    }
}
