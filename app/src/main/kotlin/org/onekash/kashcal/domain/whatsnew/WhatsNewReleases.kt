package org.onekash.kashcal.domain.whatsnew

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import org.onekash.kashcal.R

/**
 * Every release note the What's New sheet can show.
 *
 * To announce a release, replace the notes here with a [ReleaseNote] for its versionCode, add its
 * strings (and any string array), generate their translations, and delete the old notes' strings
 * and drawings. Someone who skipped several releases then sees only the latest news. A release
 * without an entry shows nothing new. [WhatsNewGate] sorts by versionCode; entries sharing one
 * show as pages in the order listed here.
 */
val ALL_RELEASE_NOTES: ImmutableList<ReleaseNote> = persistentListOf(
    ReleaseNote(
        versionCode = 860,
        titleRes = R.string.booking_title,
        bodyRes = R.string.whats_new_v860_body,
        actionLabelRes = R.string.booking_join,
        actionUrlRes = R.string.booking_url,
        findInRes = listOf(R.string.hub_section_own_your_calendar, R.string.hub_booking_waitlist),
        hero = WhatsNewHero.BOOKING,
    ),
)
