package org.onekash.kashcal.ui.components

/**
 * Which controls [PagerSheet] shows on one page (PagerControlsTest).
 *
 * Skip shows on every page but the last, where Done does the same; Back from the second page on;
 * the dots only when there is more than one page.
 */
internal data class PagerControls(
    val showSkip: Boolean,
    val showBack: Boolean,
    val showDots: Boolean,
    val isLast: Boolean,
) {
    companion object {
        /** Returns the controls for [page] (0-based) of [count] pages. */
        fun at(page: Int, count: Int): PagerControls {
            val isLast = page >= count - 1
            return PagerControls(
                showSkip = !isLast,
                showBack = page > 0,
                showDots = count > 1,
                isLast = isLast,
            )
        }
    }
}

/** What system back does in [PagerSheet]. */
internal enum class PagerBackAction { PREVIOUS_PAGE, DISMISS }

/** Returns what system back does on [page]: page back, or close the sheet from the first page. */
internal fun pagerBackAction(page: Int): PagerBackAction =
    if (page > 0) PagerBackAction.PREVIOUS_PAGE else PagerBackAction.DISMISS
