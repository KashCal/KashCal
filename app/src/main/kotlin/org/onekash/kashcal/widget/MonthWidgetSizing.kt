package org.onekash.kashcal.widget

/** Fit readable weeks to each widget instance, reserving one event-title row per week. */
internal fun automaticMonthWidgetWeeks(widgetHeightDp: Float, fontScale: Float = 1f): Int {
    val scale = fontScale.coerceAtLeast(1f)
    val weekHeight = DAY_NUMBER_BLOCK_HEIGHT_DP * scale +
        TIMED_TITLE_ROW_HEIGHT_DP * scale + EVENT_ROW_GAP_DP
    return (monthWidgetGridHeightDp(widgetHeightDp, scale) / weekHeight)
        .toInt().coerceIn(1, WORST_CASE_MONTH_WEEKS)
}
