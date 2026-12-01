package org.onekash.kashcal.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import org.onekash.kashcal.domain.meeting.MeetingDisplay

/**
 * Shows an event card's location as [MeetingDisplay] resolves it: the place on one line, then the
 * meeting's platform name after a video icon. Draws nothing when there is neither.
 *
 * The agenda, month list and search cards all use this, so none of them shows a meeting URL.
 */
@Composable
internal fun MeetingLocationLines(
    display: MeetingDisplay,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    if (display.place == null && display.link == null) return
    Column(modifier = modifier) {
        display.place?.let { place ->
            Text(place, style = style, color = color)
        }
        display.link?.let { link ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Videocam,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(link.platformName, style = style, color = color)
            }
        }
    }
}
