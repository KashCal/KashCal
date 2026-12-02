package org.onekash.kashcal.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.onekash.kashcal.R
import org.onekash.kashcal.ui.shared.stepSwipe

/**
 * Shows [pageCount] pages in a full-height bottom sheet with Skip, page dots, Back and a primary
 * action, the shell What's New and the year recap share (PagerSheetTest).
 *
 * Skip, swiping the sheet down and system back on the first page call [onDismiss]; system back
 * on a later page goes back a page. A sideways swipe steps one page through [stepSwipe], as the
 * day sheet and the date pickers do; the pager only animates the step and takes no drag of its
 * own. The sheet fills the window's height, as the day sheet does, so no scrim shows above it:
 * the scrim closes the sheet on any touch that ends on it, a sideways swipe that starts there
 * included. Which controls a page shows comes from [PagerControls]: with one page there is no
 * header row and no dots.
 *
 * Every page is also laid out once, invisible and hidden from TalkBack, under the pager, so the
 * pager keeps the tallest page's height while paging and the buttons below it stay put. [page]
 * draws page `index`; `measureOnly` is true for those sizing copies, which sit under a node
 * tagged [sizerTag], and `settled` is true for the page the pager has come to rest on.
 *
 * @param pagerTag test tag on the box holding the pager, if any.
 * @param headerStart drawn at the start of the header row, before Skip, for the current page.
 * @param primaryAction the button at the end of the bottom row; `next` steps one page forward.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PagerSheet(
    pageCount: Int,
    onDismiss: () -> Unit,
    sizerTag: String,
    pagerTag: String? = null,
    headerStart: @Composable (page: Int) -> Unit = {},
    primaryAction: @Composable (controls: PagerControls, page: Int, next: () -> Unit) -> Unit,
    page: @Composable (index: Int, measureOnly: Boolean, settled: Boolean) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pagerState = rememberPagerState(pageCount = { pageCount })
    val scope = rememberCoroutineScope()
    val current = pagerState.currentPage
    val controls = PagerControls.at(current, pageCount)
    // Steps from the page a running scroll is heading to: currentPage only moves past halfway,
    // so a step from it mid-animation would land on the wrong page.
    fun step(delta: Int) {
        scope.launch { pagerState.animateScrollToPage(pagerState.targetPage + delta) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.fillMaxHeight(),
        // Back goes through the BackHandler below, so it can page back before it closes.
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false),
    ) {
        BackHandler {
            when (pagerBackAction(pagerState.targetPage)) {
                PagerBackAction.PREVIOUS_PAGE -> step(-1)
                PagerBackAction.DISMISS -> onDismiss()
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            if (controls.showDots) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Weighted, so Skip stays at the end whether or not there is leading content.
                    Box(Modifier.weight(1f)) { headerStart(current) }
                    HideableTextButton(
                        text = stringResource(R.string.whats_new_skip),
                        visible = controls.showSkip,
                        onClick = onDismiss,
                    )
                }
            }

            Box(
                modifier = (if (pagerTag != null) Modifier.testTag(pagerTag) else Modifier).stepSwipe(
                    canGoBack = pagerState.targetPage > 0,
                    canGoForward = pagerState.targetPage < pageCount - 1,
                    onStep = { step(it) },
                ),
            ) {
                repeat(pageCount) { index ->
                    Box(Modifier.alpha(0f).clearAndSetSemantics { testTag = sizerTag }) {
                        page(index, true, false)
                    }
                }
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.matchParentSize(),
                    userScrollEnabled = false,
                    verticalAlignment = Alignment.Top,
                ) { index ->
                    page(index, false, index == pagerState.settledPage)
                }
            }

            if (controls.showDots) {
                PageDots(page = current, count = pageCount)
            } else {
                Spacer(modifier = Modifier.height(24.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HideableTextButton(
                    text = stringResource(R.string.action_back),
                    visible = controls.showBack,
                    onClick = { step(-1) },
                )
                primaryAction(controls, current) { step(1) }
            }
        }
    }
}

/** A text button that, when not [visible], keeps its space but can't be seen, read or tapped. */
@Composable
private fun HideableTextButton(text: String, visible: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = visible,
        modifier = if (visible) Modifier else Modifier.alpha(0f).clearAndSetSemantics {},
    ) {
        Text(text = text, style = MaterialTheme.typography.labelLarge)
    }
}

/** The page position as dots, the current one stretched; TalkBack reads "Page N of M". */
@Composable
private fun PageDots(page: Int, count: Int) {
    val description = stringResource(R.string.whats_new_page_of, page + 1, count)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp)
            .semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        repeat(count) { index ->
            val current = index == page
            val width by animateDpAsState(if (current) 24.dp else 8.dp, label = "dot")
            Box(
                modifier = Modifier
                    .height(8.dp)
                    .width(width)
                    .clip(CircleShape)
                    .background(
                        if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
            )
        }
    }
}
