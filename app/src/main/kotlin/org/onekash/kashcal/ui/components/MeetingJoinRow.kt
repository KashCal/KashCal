package org.onekash.kashcal.ui.components

import android.content.ClipData
import android.content.ClipDescription
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.onekash.kashcal.R
import org.onekash.kashcal.domain.meeting.MeetingLink
import org.onekash.kashcal.util.text.shouldOpenExternally

/** Test tag of the join row. */
internal const val MEETING_JOIN_ROW_TAG = "meeting_join_row"

/** Test tag of the Join button while it is filled ([MeetingJoinRow] `isJoinNow`). */
internal const val MEETING_JOIN_FILLED_TAG = "meeting_join_filled"

/** Test tag of the Join button while it is tonal. */
internal const val MEETING_JOIN_TONAL_TAG = "meeting_join_tonal"

/**
 * Shows an event's meeting in the event sheets: a video icon, the platform name, the link's host
 * underneath (where Join goes), a Copy link button and Join.
 *
 * Join is filled while [isJoinNow] returns true
 * ([org.onekash.kashcal.domain.meeting.JoinWindow]) and tonal otherwise; the row's layout is the
 * same either way. Join opens [MeetingLink.url] ([openMeeting]). Copy marks the copied link
 * sensitive on Android 13+, which also shows its own copy confirmation there, so the "Link
 * copied" toast shows only on Android 12.
 */
@Composable
internal fun MeetingJoinRow(
    link: MeetingLink,
    isJoinNow: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val uriHandler = LocalUriHandler.current
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val copiedMessage = stringResource(R.string.link_copied)
    val joinDescription = stringResource(R.string.cd_join_meeting, link.platformName)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
            .testTag(MEETING_JOIN_ROW_TAG)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer)
        ) {
            Icon(
                Icons.Filled.Videocam,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .semantics(mergeDescendants = true) {
                    contentDescription = "${link.platformName}, ${link.host}"
                }
        ) {
            // The name wraps rather than ellipsizes: it is the row's whole message.
            Text(
                link.platformName,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            Text(
                link.host,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = {
            scope.launch {
                val clip = ClipData.newPlainText(link.platformName, link.url)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    // The link can carry a passcode; keep it out of the clipboard preview.
                    clip.description.extras = PersistableBundle().apply {
                        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                    }
                }
                clipboard.setClipEntry(ClipEntry(clip))
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    Toast.makeText(context, copiedMessage, Toast.LENGTH_SHORT).show()
                }
            }
        }) {
            Icon(
                Icons.Outlined.ContentCopy,
                contentDescription = stringResource(R.string.cd_copy_link),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        val onJoin = { uriHandler.openMeeting(link) }
        val joinModifier = Modifier.semantics { contentDescription = joinDescription }
        // Read here, so a minute tick recomposes this row, not the whole sheet.
        if (isJoinNow()) {
            Button(onClick = onJoin, modifier = joinModifier.testTag(MEETING_JOIN_FILLED_TAG)) {
                Text(stringResource(R.string.action_join))
            }
        } else {
            FilledTonalButton(onClick = onJoin, modifier = joinModifier.testTag(MEETING_JOIN_TONAL_TAG)) {
                Text(stringResource(R.string.action_join))
            }
        }
    }
}

/** Opens [link] behind [shouldOpenExternally]; with no app for it, nothing happens. */
internal fun UriHandler.openMeeting(link: MeetingLink) {
    if (!shouldOpenExternally(link.url)) return
    try {
        openUri(link.url)
    } catch (_: Exception) {
        // No app handles the link; the tap does nothing.
    }
}
