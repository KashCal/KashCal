package org.onekash.kashcal.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.onekash.kashcal.R
import org.onekash.kashcal.domain.whatsnew.ReleaseNote
import org.onekash.kashcal.ui.components.hub.AccountAvatar
import org.onekash.kashcal.util.ExternalLinks

/** Test tag on the box that holds the pager; its height is the tallest page's. */
internal const val WHATS_NEW_PAGER_TAG = "whats_new_pager"

/** Test tag on each invisible sizing copy of a page, so tests can tell it from the shown page. */
internal const val WHATS_NEW_SIZER_TAG = "whats_new_sizer"

/**
 * Shows the release notes the user hasn't acknowledged as a post-update bottom sheet, one page
 * per entry of [releases] in list order (oldest first, as `WhatsNewGate` returns them), in the
 * shared [PagerSheet] shell, which also says how each exit reaches [onDismiss].
 *
 * The last page's Done calls [onDismiss] too. A page shows the parts its [ReleaseNote] sets:
 * illustration, body, bullets, caption, a button that opens a URL, and the "Find it in" path,
 * which starts at the avatar showing [userInitials]. Illustrations ([WhatsNewHeroArt]) word their
 * sample times with [timePattern] and play only on the page the pager has settled on.
 */
@Composable
fun WhatsNewBanner(
    releases: List<ReleaseNote>,
    userInitials: String,
    timePattern: String,
    onDismiss: () -> Unit,
) {
    val motionEnabled = rememberHeroMotionEnabled()

    PagerSheet(
        pageCount = releases.size,
        onDismiss = onDismiss,
        sizerTag = WHATS_NEW_SIZER_TAG,
        pagerTag = WHATS_NEW_PAGER_TAG,
        primaryAction = { controls, _, next ->
            Button(onClick = { if (controls.isLast) onDismiss() else next() }) {
                Text(
                    text = stringResource(if (controls.isLast) R.string.action_done else R.string.whats_new_next),
                )
            }
        },
    ) { index, measureOnly, settled ->
        WhatsNewPage(
            release = releases[index],
            userInitials = userInitials,
            timePattern = timePattern,
            motionEnabled = motionEnabled,
            playing = settled,
            measureOnly = measureOnly,
        )
    }
}

/**
 * One page: illustration, then [ReleaseSection], then the "Find it in" path; the illustration
 * animates while [playing]. A [measureOnly] copy only sizes the pager ([PagerSheet] hides it): it
 * draws an empty illustration frame (its height is fixed) and has no buttons.
 */
@Composable
private fun WhatsNewPage(
    release: ReleaseNote,
    userInitials: String,
    timePattern: String,
    motionEnabled: Boolean,
    playing: Boolean,
    measureOnly: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HeroFrame {
            val hero = release.hero
            if (measureOnly) {
                // Nothing to draw: the frame's height is fixed.
            } else if (hero == null) {
                Icon(
                    imageVector = Icons.Default.Favorite,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(56.dp),
                )
            } else {
                WhatsNewHeroArt(
                    hero = hero,
                    timePattern = timePattern,
                    playing = playing,
                    motionEnabled = motionEnabled,
                )
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
        ReleaseSection(release, measureOnly = measureOnly)
        if (release.findInRes.isNotEmpty()) {
            FindItIn(labels = release.findInRes.map { stringResource(it) }, userInitials = userInitials)
        }
    }
}

/**
 * The fixed-height frame every page's illustration sits in, so titles line up. Its tint is light:
 * with the default teal accent, Kash would blend into primaryContainer.
 */
@Composable
private fun HeroFrame(content: @Composable () -> Unit) {
    val tint = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(188.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.22f), tint.copy(alpha = 0.08f)))),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/**
 * The menu path to the announced option: the avatar that opens the hub, then each label joined by
 * a chevron, wrapping onto more lines when it doesn't fit. Read by TalkBack as one sentence.
 */
@Composable
private fun FindItIn(labels: List<String>, userInitials: String) {
    val avatarLabel = stringResource(R.string.menu_more)
    Column(
        modifier = Modifier
            .padding(top = 18.dp)
            .semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.whats_new_find_it_in),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.Center,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            AccountAvatar(
                initials = userInitials,
                size = 26.dp,
                fontSize = 10.sp,
                modifier = Modifier.semantics { contentDescription = avatarLabel },
            )
            labels.forEachIndexed { index, label ->
                // The chevron travels with the chip after it, so no line ends on a chevron.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    PathChip(label = label, current = index == labels.lastIndex)
                }
            }
        }
    }
}

@Composable
private fun PathChip(label: String, current: Boolean) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (current) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        contentColor = if (current) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun ReleaseSection(release: ReleaseNote, measureOnly: Boolean) {
    val context = LocalContext.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(release.titleRes),
            style = MaterialTheme.typography.headlineSmall.copy(lineBreak = LineBreak.Heading),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )

        if (release.bodyRes != 0) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(release.bodyRes),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }

        if (release.bulletsRes != 0) {
            Spacer(modifier = Modifier.height(8.dp))
            stringArrayResource(release.bulletsRes).forEach { line ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.Start,
                ) {
                    Text(
                        text = "•",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        if (release.captionRes != 0) {
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = stringResource(release.captionRes),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }

        if (release.actionLabelRes != 0 && release.actionUrlRes != 0) {
            Spacer(modifier = Modifier.height(12.dp))
            val url = stringResource(release.actionUrlRes)
            val label = stringResource(release.actionLabelRes)
            if (measureOnly) {
                // A disabled Button still reports a click action, so a sizing copy only holds
                // the button's space, with the label for the lines it wraps to.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .padding(ButtonDefaults.ContentPadding),
                ) {
                    Text(text = label, style = MaterialTheme.typography.labelLarge)
                }
            } else {
                Button(
                    onClick = { ExternalLinks.openUrl(context, url) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp),
                ) {
                    Text(text = label, textAlign = TextAlign.Center)
                }
            }
        }
    }
}
