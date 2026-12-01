package org.onekash.kashcal.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.onekash.kashcal.R
import org.onekash.kashcal.domain.meeting.JoinWindow
import org.onekash.kashcal.domain.meeting.MeetingDisplay
import org.onekash.kashcal.domain.model.DisplayEvent

/** Test tag of a card's Join chip. */
internal const val MEETING_JOIN_CHIP_TAG = "meeting_join_chip"

/**
 * Shows a Join chip on an agenda or month-list card while [displayEvent]'s [JoinWindow] is open;
 * nothing without a meeting link or without [now], the list's minute clock.
 *
 * [now] is read here, not in the card, so a minute tick recomposes only this slot. The chip is
 * its own button: tapping it opens the meeting ([openMeeting]) and doesn't open the card.
 */
@Composable
internal fun MeetingJoinChip(
    displayEvent: DisplayEvent,
    meeting: MeetingDisplay,
    now: (() -> Long)?,
    modifier: Modifier = Modifier,
) {
    val link = meeting.link ?: return
    if (now == null) return
    val open = JoinWindow.isOpen(
        startTs = displayEvent.startTs,
        endTs = displayEvent.endTs,
        nowMs = now(),
        isAllDay = displayEvent.isAllDay,
        isDeclinedByMe = displayEvent.isDeclinedByMe,
        isCancelled = displayEvent.isCancelled,
    )
    if (!open) return
    val uriHandler = LocalUriHandler.current
    val description = stringResource(R.string.cd_join_meeting, link.platformName)
    Button(
        onClick = { uriHandler.openMeeting(link) },
        contentPadding = PaddingValues(horizontal = 12.dp),
        modifier = modifier
            .height(32.dp)
            .semantics { contentDescription = description }
            .testTag(MEETING_JOIN_CHIP_TAG)
    ) {
        Icon(Icons.Filled.Videocam, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text(stringResource(R.string.action_join))
    }
}
