package org.onekash.kashcal.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import org.onekash.kashcal.R
import org.onekash.kashcal.ui.components.kash.KashWaveEntrance
import org.onekash.kashcal.util.ExternalLinks

/**
 * Shows the other apps by OneKash Labs at full height, laid out like [AboutSheet]: Kash waving, a
 * heading whose company name links to the company's site, and a row per app that opens the app's
 * own site. Swiping it down, tapping outside it or Back calls [onDismiss].
 *
 * [onOpenLink] opens a link with [ExternalLinks.openUrl] unless a caller passes its own, and
 * returns false when no app opens it; a line under the rows then says so until a link opens. With
 * "Remove animations" on, nothing moves.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreAppsSheet(
    onDismiss: () -> Unit,
    motionEnabled: Boolean = rememberHeroMotionEnabled(),
    onOpenLink: (String) -> Boolean = LocalContext.current.let { context ->
        { url -> ExternalLinks.openUrl(context, url) }
    },
) {
    var linkFailed by rememberSaveable { mutableStateOf(false) }
    fun open(url: String) {
        linkFailed = !onOpenLink(url)
    }
    fun row(@DrawableRes image: Int, @StringRes title: Int, @StringRes detail: Int, url: String) =
        SheetRowSpec(
            icon = null,
            title = title,
            detail = detail,
            onClick = { open(url) },
            opensBrowser = true,
            image = image,
        )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.fillMaxHeight(),
    ) {
        CenteredSheetLayout {
            KashWaveEntrance(motionEnabled = motionEnabled, modifier = Modifier.size(160.dp))
            Spacer(modifier = Modifier.height(8.dp))
            val company = stringResource(R.string.onekash_labs)
            Text(
                text = linkedText(
                    text = stringResource(R.string.hub_more_from, company),
                    name = company,
                    // Not LinkAnnotation.Url: it fails silently when no app opens the link.
                    link = LinkAnnotation.Clickable(
                        tag = "company",
                        styles = TextLinkStyles(
                            SpanStyle(
                                color = MaterialTheme.colorScheme.primary,
                                textDecoration = TextDecoration.Underline,
                            ),
                        ),
                    ) { open(ExternalLinks.ONEKASH_LABS) },
                ),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(modifier = Modifier.height(24.dp))
            RisingRows(
                rows = listOf(
                    row(
                        R.drawable.app_kashpass,
                        R.string.more_apps_kashpass_title,
                        R.string.more_apps_kashpass_detail,
                        ExternalLinks.KASHPASS,
                    ),
                    row(
                        R.drawable.app_kashcake,
                        R.string.more_apps_kashcake_title,
                        R.string.more_apps_kashcake_detail,
                        ExternalLinks.KASHCAKE,
                    ),
                ),
                motionEnabled = motionEnabled,
            )
            LinkFailedLine(linkFailed)
        }
    }
}

/** Returns [text] with [link] on the part that is [name], or without a link when it has none. */
internal fun linkedText(text: String, name: String, link: LinkAnnotation.Clickable): AnnotatedString =
    buildAnnotatedString {
        append(text)
        val start = text.indexOf(name)
        if (start >= 0) addLink(link, start, start + name.length)
    }
