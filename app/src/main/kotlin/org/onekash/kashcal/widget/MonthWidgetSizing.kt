package org.onekash.kashcal.widget

/** The provider's default height, at which every week of the month is visible. */
internal const val MONTH_WIDGET_FULL_MONTH_HEIGHT_DP = 304f

/** Shrink from the actual month's row count as soon as the default height is reduced. */
internal fun automaticMonthWidgetWeeks(
    widgetHeightDp: Float,
    fontScale: Float = 1f,
    monthWeekCount: Int = WORST_CASE_MONTH_WEEKS,
): Int {
    val scale = fontScale.coerceAtLeast(1f)
    val monthRows = monthWeekCount.coerceIn(1, WORST_CASE_MONTH_WEEKS)
    val minimumWeekHeight = DAY_NUMBER_BLOCK_HEIGHT_DP * scale +
        TIMED_TITLE_ROW_HEIGHT_DP * scale + EVENT_ROW_GAP_DP
    val fullMonthWeekHeight = monthWidgetGridHeightDp(MONTH_WIDGET_FULL_MONTH_HEIGHT_DP) / monthRows * scale
    val weekHeight = maxOf(minimumWeekHeight, fullMonthWeekHeight)
    return (monthWidgetGridHeightDp(widgetHeightDp, scale) / weekHeight)
        .toInt().coerceIn(1, monthRows)
}
