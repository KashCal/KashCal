package org.onekash.kashcal.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tests [PagerControls.at] and [pagerBackAction], the [PagerSheet] button rules.
 *
 * Skip shows on every page but the last, where Done ends the sheet. Back shows from page 2 on.
 * One page shows only Done. System back pages back, and dismisses from page 1.
 */
class PagerControlsTest {

    @Test
    fun `single page shows only Done`() {
        assertEquals(
            PagerControls(showSkip = false, showBack = false, showDots = false, isLast = true),
            PagerControls.at(page = 0, count = 1),
        )
    }

    @Test
    fun `first of three shows Skip and Next, no Back`() {
        assertEquals(
            PagerControls(showSkip = true, showBack = false, showDots = true, isLast = false),
            PagerControls.at(page = 0, count = 3),
        )
    }

    @Test
    fun `middle page shows Skip, Back and Next`() {
        assertEquals(
            PagerControls(showSkip = true, showBack = true, showDots = true, isLast = false),
            PagerControls.at(page = 1, count = 3),
        )
    }

    @Test
    fun `last of three shows Back and Done, no Skip`() {
        assertEquals(
            PagerControls(showSkip = false, showBack = true, showDots = true, isLast = true),
            PagerControls.at(page = 2, count = 3),
        )
    }

    @Test
    fun `five pages follow the same rules at both ends`() {
        assertEquals(
            PagerControls(showSkip = true, showBack = false, showDots = true, isLast = false),
            PagerControls.at(page = 0, count = 5),
        )
        assertEquals(
            PagerControls(showSkip = false, showBack = true, showDots = true, isLast = true),
            PagerControls.at(page = 4, count = 5),
        )
    }

    @Test
    fun `system back pages back after the first page and dismisses on it`() {
        assertEquals(PagerBackAction.DISMISS, pagerBackAction(page = 0))
        assertEquals(PagerBackAction.PREVIOUS_PAGE, pagerBackAction(page = 1))
        assertEquals(PagerBackAction.PREVIOUS_PAGE, pagerBackAction(page = 4))
    }
}
