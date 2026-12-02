package org.onekash.kashcal.widget

/** The provider's default height, at which every week of the month is visible. */
internal const val MONTH_WIDGET_FULL_MONTH_HEIGHT_DP = 304f

/** Small launcher allocations must reach one week before the host hits its resize floor. */
internal const val MONTH_WIDGET_COMPACT_HEIGHT_DP = 180f

/** Grow from a compact week to the actual month's row count at the default height. */
internal fun automaticMonthWidgetWeeks(
    widgetHeightDp: Float,
    fontScale: Float = 1f,
    monthWeekCount: Int = WORST_CASE_MONTH_WEEKS,
): Int {
    val scale = fontScale.coerceAtLeast(1f)
    val monthRows = monthWeekCount.coerceIn(1, WORST_CASE_MONTH_WEEKS)
    val minimumWeekHeight = DAY_NUMBER_BLOCK_HEIGHT_DP * scale +
        TIMED_TITLE_ROW_HEIGHT_DP * scale + EVENT_ROW_GAP_DP
    val availableHeight = monthWidgetGridHeightDp(widgetHeightDp, scale)
    val fullMonthHeight = monthWidgetGridHeightDp(MONTH_WIDGET_FULL_MONTH_HEIGHT_DP) * scale
    val compactHeight = monthWidgetGridHeightDp(MONTH_WIDGET_COMPACT_HEIGHT_DP) * scale
    val growth = (availableHeight - compactHeight) / (fullMonthHeight - compactHeight)
    val proportionalRows = (1f + growth * (monthRows - 1)).toInt()
    val readableRows = (availableHeight / minimumWeekHeight).toInt()
    return minOf(proportionalRows, readableRows).coerceIn(1, monthRows)
}
