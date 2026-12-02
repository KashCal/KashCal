package org.onekash.kashcal.widget

/** Broad height bands keep intermediate weeks reachable on launcher cell grids. */
internal const val MONTH_WIDGET_WEEK_STEP_DP = 100f

/** Reserve the month toolbar only when the widget is taller than a compact launcher row. */
internal const val MONTH_WIDGET_HEADER_MIN_HEIGHT_DP = 100f

internal fun automaticMonthWidgetWeeks(
    widgetHeightDp: Float,
    fontScale: Float = 1f,
    monthWeekCount: Int = WORST_CASE_MONTH_WEEKS,
): Int = (widgetHeightDp / (MONTH_WIDGET_WEEK_STEP_DP * fontScale.coerceAtLeast(1f)))
    .toInt().coerceIn(1, monthWeekCount.coerceIn(1, WORST_CASE_MONTH_WEEKS))
