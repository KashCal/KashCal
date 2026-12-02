package org.onekash.kashcal.ui.components.recap

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import org.onekash.kashcal.R
import org.onekash.kashcal.domain.recap.RecapPage
import org.onekash.kashcal.domain.recap.YearRecap
import org.onekash.kashcal.domain.share.ShareCardRenderer
import org.onekash.kashcal.ui.components.PagerSheet
import org.onekash.kashcal.ui.components.share.CardCapture
import org.onekash.kashcal.ui.components.share.SHARE_CARD_SIZE
import org.onekash.kashcal.ui.components.share.shareCapturedCard

/** Test tag on each invisible sizing copy of a page, so tests can tell it from the shown page. */
internal const val YEAR_RECAP_SIZER_TAG = "year_recap_sizer"

/** The year card on the last page is drawn at this scale of [SHARE_CARD_SIZE]. */
private const val CARD_PREVIEW_SCALE = 0.6f

/**
 * Shows the year recap in the shared [PagerSheet] shell, one page per entry of [YearRecap.pages]
 * (YearRecapSheetTest); the shell says how each exit reaches [onDismiss], and the last page's Done
 * calls it too. The last page draws the year card through [CardCapture], so Share sends exactly
 * what is on screen, through [shareCapturedCard] as the event share card does. Share and the
 * support row leave the sheet open.
 *
 * @param timePattern pattern for times of day in persona lines, e.g. "h:mm a".
 */
@Composable
fun YearRecapSheet(
    recap: YearRecap,
    timePattern: String,
    renderer: ShareCardRenderer,
    onDismiss: () -> Unit,
    onSupport: () -> Unit,
    onOpenSyncSettings: () -> Unit,
) {
    val context = LocalContext.current
    val pages = recap.pages
    val scope = rememberCoroutineScope()
    val graphicsLayer = rememberGraphicsLayer()
    val shareTitle = stringResource(R.string.action_share)
    val shareFailed = stringResource(R.string.share_as_card_share_failed)
    var isSharing by remember { mutableStateOf(false) }

    fun share() {
        if (isSharing) return
        isSharing = true
        scope.launch {
            try {
                shareCapturedCard(
                    context = context,
                    renderer = renderer,
                    layer = graphicsLayer,
                    fileNameHint = "year-${recap.year}",
                    chooserTitle = shareTitle,
                    failureText = shareFailed,
                )
            } finally {
                isSharing = false
            }
        }
    }

    val liveActions = RecapPageActions(onOpenSyncSettings, onSupport, ::share)
    val inertActions = RecapPageActions({}, {}, {})

    PagerSheet(
        pageCount = pages.size,
        onDismiss = onDismiss,
        sizerTag = YEAR_RECAP_SIZER_TAG,
        // getOrNull: a reload can drop a page before the pager clamps its index.
        headerStart = { page -> RecapHeaderLabel(pages.getOrNull(page), recap) },
        primaryAction = { controls, page, next ->
            when {
                // Tonal, so Share stays the one filled button on the last page.
                controls.isLast -> FilledTonalButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_done))
                }
                page == 0 -> Button(onClick = next) { Text(stringResource(R.string.action_start)) }
                else -> Button(onClick = next) { Text(stringResource(R.string.whats_new_next)) }
            }
        },
    ) { index, measureOnly, _ ->
        CompositionLocalProvider(LocalRecapMeasureOnly provides measureOnly) {
            val actions = if (measureOnly) inertActions else liveActions
            RecapPageContent(pages[index], recap, timePattern, actions) {
                Box(
                    modifier = Modifier.size(SHARE_CARD_SIZE * CARD_PREVIEW_SCALE),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!measureOnly) {
                        CardCapture(graphicsLayer, CARD_PREVIEW_SCALE) { YearRecapCard(recap, timePattern) }
                    }
                }
            }
        }
    }
}

/** The sheet header's "YOUR <year>" label, blank on the cover, whose hero already says it. */
@Composable
internal fun RecapHeaderLabel(page: RecapPage?, recap: YearRecap) {
    Text(
        text = if (page == RecapPage.COVER) "" else
            stringResource(R.string.recap_page_label, yearText(recap.year)),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

