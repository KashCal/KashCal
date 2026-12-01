package org.onekash.kashcal.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.onekash.kashcal.R
import org.onekash.kashcal.util.location.openInMaps
import org.onekash.kashcal.util.text.UrlType
import org.onekash.kashcal.util.text.extractUrls
import org.onekash.kashcal.util.text.shouldOpenExternally

/**
 * Shows an event sheet's location row: the [place] left once meeting links are taken out of
 * [rawLocation] (the join row shows those).
 *
 * A tap opens the first other link the location holds (a web page, a phone number, an email
 * address), else Maps for the place.
 */
@Composable
internal fun EventLocationRow(place: String, rawLocation: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val link = remember(rawLocation) { extractUrls(rawLocation).firstOrNull { it.type != UrlType.MEETING } }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.clickable {
            if (link == null) {
                openInMaps(context, place)
            } else if (shouldOpenExternally(link.url)) {
                try {
                    uriHandler.openUri(link.url)
                } catch (_: Exception) {
                    // No app handles the link; the tap does nothing.
                }
            }
        }
    ) {
        Icon(
            imageVector = if (link != null) Icons.Default.Link else Icons.Default.Place,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = place,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            textDecoration = TextDecoration.Underline,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            Icons.AutoMirrored.Filled.Launch,
            contentDescription = stringResource(if (link != null) R.string.cd_open_link else R.string.cd_open_maps),
            modifier = Modifier.size(14.dp),
            tint = MaterialTheme.colorScheme.primary
        )
    }
}
