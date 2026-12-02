package org.onekash.kashcal.ui.components.recap

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.onekash.kashcal.R
import org.onekash.kashcal.domain.recap.Persona
import org.onekash.kashcal.domain.recap.RecapPage
import org.onekash.kashcal.domain.recap.YearRecap
import org.onekash.kashcal.ui.components.kash.KashArt
import org.onekash.kashcal.ui.components.kash.KashPose
import org.onekash.kashcal.ui.components.kash.KashYearArt
import org.onekash.kashcal.ui.components.kash.kashDrawable
import org.onekash.kashcal.ui.components.kash.kashUsesDarkFur
import org.onekash.kashcal.util.DateTimeUtils
import java.text.NumberFormat
import java.time.LocalDate

/** The Night owl hero is a night sky in both themes. */
private val NIGHT = Color(0xFF1D2A3A)

private val HERO_HEIGHT = 300.dp

/** True inside the sheet's invisible sizing copies: heroes skip their art (fixed height). */
internal val LocalRecapMeasureOnly = staticCompositionLocalOf { false }

/** What a page can ask the sheet to do. */
internal class RecapPageActions(
    val onOpenSyncSettings: () -> Unit,
    val onSupport: () -> Unit,
    val onShare: () -> Unit,
)

/**
 * Draws one page of the year recap. [card] is the last page's year card, drawn by the sheet so it
 * can record the shared pixels. Under [LocalRecapMeasureOnly] the page only sizes the pager.
 */
@Composable
internal fun RecapPageContent(
    page: RecapPage,
    recap: YearRecap,
    timePattern: String,
    actions: RecapPageActions,
    card: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (page) {
            RecapPage.COVER -> CoverPage(recap)
            RecapPage.HOURS -> HoursPage(recap, actions)
            RecapPage.TOP_CALENDAR -> TopCalendarPage(recap)
            RecapPage.BUSIEST_MONTH -> BusiestMonthPage(recap)
            RecapPage.PERSONA -> PersonaPage(recap, timePattern)
            RecapPage.REPEATS -> RepeatsPage(recap)
            RecapPage.FREE_DAYS -> FreeDaysPage(recap)
            RecapPage.LAST -> LastPage(recap, actions, card)
        }
    }
}

@Composable
private fun CoverPage(recap: YearRecap) {
    Hero(RecapColors.Teal) {
        KashArt(KashPose.CHEER, Modifier.size(170.dp))
        BigText(stringResource(R.string.recap_cover_title, yearText(recap.year)), 46)
    }
    PageTitle(stringResource(R.string.recap_cover_line))
}

@Composable
private fun HoursPage(recap: YearRecap, actions: RecapPageActions) {
    val numbers = NumberFormat.getIntegerInstance(currentLocale())
    val hours = recap.timedMinutes / 60
    val since = recap.sinceDate
    Hero(RecapColors.DodgerBlue) {
        if (recap.hoursEventCountOnly) {
            BigText(numbers.format(recap.eventCount), 72)
            UnitLine(pluralStringResource(R.plurals.recap_events_unit, recap.eventCount))
        } else {
            BigText(numbers.format(hours), 72)
            UnitLine(
                if (since != null) {
                    pluralStringResource(R.plurals.recap_hours_since_unit, hours.toInt(), dayMonth(since))
                } else {
                    pluralStringResource(R.plurals.recap_hours_unit, hours.toInt())
                },
            )
            Sub(pluralStringResource(R.plurals.recap_events_count, recap.eventCount, numbers.format(recap.eventCount)))
        }
    }
    // Whole days strictly below the total, so "more than" stays true at exact multiples.
    val days = ((recap.timedMinutes - 1).coerceAtLeast(0) / (24 * 60)).toInt()
    if (!recap.hoursEventCountOnly && days >= 1) {
        PageTitle(pluralStringResource(R.plurals.recap_hours_days, days, days))
    }
    if (recap.includesPlannedDays) Body(stringResource(R.string.recap_hours_december))
    if (since != null) {
        Body(stringResource(R.string.recap_since_body, dayMonth(since)))
        InlineRow(
            icon = { Icon(Icons.Default.History, null, tint = MaterialTheme.colorScheme.primary) },
            title = stringResource(R.string.recap_keep_full_year),
            action = stringResource(R.string.recap_sync_settings),
            onClick = actions.onOpenSyncSettings,
        )
    }
}

@Composable
private fun TopCalendarPage(recap: YearRecap) {
    val shares = recap.calendarShares
    val top = shares.first()
    val percents = shares.map { stringResource(R.string.recap_percent, it.percent) }
    val description = stringResource(
        R.string.recap_cd_calendars,
        shares.zip(percents).joinToString(", ") { (s, pct) -> "${if (s.showsName) s.name.trim() else ""} $pct".trim() },
    )
    Hero(RecapColors.RoyalBlue) {
        BigText(percents.first(), 72)
        if (top.showsName) UnitLine(top.name.trim())
        Row(
            modifier = Modifier
                .padding(top = 18.dp)
                .width(240.dp)
                .height(18.dp)
                .clip(RoundedCornerShape(9.dp))
                .semantics { contentDescription = description },
        ) {
            shares.forEach { share ->
                Box(Modifier.weight(share.percent.coerceAtLeast(1).toFloat()).fillMaxHeight().background(Color(share.color)))
            }
        }
    }
    PageTitle(
        if (top.showsName) stringResource(R.string.recap_top_calendar_title, top.name.trim())
        else stringResource(R.string.recap_top_calendar_title_unnamed),
    )
    val second = shares.getOrNull(1)
    if (second != null && second.showsName) {
        Body(stringResource(R.string.recap_top_calendar_next, second.name.trim(), second.percent))
    }
}

@Composable
private fun BusiestMonthPage(recap: YearRecap) {
    val month = recap.busiestMonth ?: return
    val numbers = NumberFormat.getIntegerInstance(currentLocale())
    val counts = recap.monthlyCounts
    val max = counts.max().coerceAtLeast(1)
    val description = stringResource(
        R.string.recap_cd_months,
        counts.mapIndexed { i, c -> "${monthName(i + 1)} ${numbers.format(c)}" }.joinToString(", "),
    )
    Hero(RecapColors.Orchid) {
        BigText(monthName(month), 56)
        UnitLine(pluralStringResource(R.plurals.recap_events_count, counts[month - 1], numbers.format(counts[month - 1])))
        Row(
            modifier = Modifier.padding(top = 14.dp).height(120.dp).semantics { contentDescription = description },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            counts.forEachIndexed { i, c ->
                val color = if (i == month - 1) RecapColors.Orchid else tinted(RecapColors.Orchid, 0.38f)
                Box(
                    // An empty month keeps a sliver, so the bar row reads as twelve months.
                    Modifier.width(14.dp).fillMaxHeight((c.toFloat() / max).coerceAtLeast(0.02f))
                        .clip(RoundedCornerShape(4.dp)).background(color),
                )
            }
        }
    }
    PageTitle(stringResource(R.string.recap_busiest_month_title, monthName(month)))
    recap.busiestDay?.let { day ->
        Body(pluralStringResource(R.plurals.recap_busiest_day, day.count, weekdayDayMonth(day.date), day.count))
    }
}

@Composable
private fun PersonaPage(recap: YearRecap, timePattern: String) {
    val persona = recap.persona.persona
    val night = persona == Persona.NIGHT_OWL
    Hero(RecapColors.Lime, background = if (night) NIGHT else null) {
        val art = Modifier.size(170.dp)
        when (persona) {
            Persona.EARLY_BIRD -> KashArt(KashPose.MUG, art)
            // The night tile is dark in both themes, so Kash wears dark-surface fur on it.
            Persona.NIGHT_OWL -> Image(painterResource(kashDrawable(KashPose.WINK, darkFur = true)), null, art)
            Persona.WEEKEND_WARRIOR -> KashArt(KashPose.CHEER, art)
            Persona.CREATURE_OF_HABIT -> KashArt(KashPose.PAGE, art)
            Persona.JUGGLER -> KashArt(KashPose.ARMFUL, art)
            Persona.FREE_SPIRIT -> KashArt(KashPose.ASLEEP, art)
            Persona.SPRINTER -> KashArt(KashPose.CHART, art)
            Persona.STEADY -> KashYearArt(yearText(recap.year), darkFur = kashUsesDarkFur(), modifier = art)
        }
        BigText(personaName(persona), 44, color = if (night) Color.White else null)
    }
    Body(personaLine(recap, timePattern), top = 20.dp)
}

@Composable
private fun RepeatsPage(recap: YearRecap) {
    val repeats = recap.topRepeats
    val first = repeats.first()
    val numbers = NumberFormat.getIntegerInstance(currentLocale())
    val description = stringResource(
        R.string.recap_cd_repeats,
        repeats.joinToString(", ") { "${it.title} ${numbers.format(it.count)}" },
    )
    Hero(RecapColors.HotPink) {
        Column(
            // One sentence for TalkBack instead of the summary and then every row again.
            modifier = Modifier.width(270.dp).clearAndSetSemantics { contentDescription = description },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            repeats.forEachIndexed { i, r ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(tinted(RecapColors.HotPink, 0.16f))
                        .padding(horizontal = 14.dp, vertical = if (i == 0) 16.dp else 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Titles are shown as typed: no emoji or other decoration is added here.
                    Text(
                        text = r.title,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(numbers.format(r.count), fontWeight = FontWeight.ExtraBold, fontSize = if (i == 0) 28.sp else 20.sp)
                }
            }
        }
    }
    PageTitle(pluralStringResource(R.plurals.recap_repeats_title, first.count, first.title, first.count))
    repeats.getOrNull(1)?.let { Body(pluralStringResource(R.plurals.recap_repeats_next, it.count, it.title, it.count)) }
}

@Composable
private fun FreeDaysPage(recap: YearRecap) {
    Hero(RecapColors.SeaGreen) {
        KashArt(KashPose.ASLEEP, Modifier.size(160.dp))
        BigText(pluralStringResource(R.plurals.recap_free_days_big, recap.freeDays, recap.freeDays), 52)
        UnitLine(stringResource(R.string.recap_free_days_unit))
    }
    PageTitle(pluralStringResource(R.plurals.recap_free_days_title, recap.freeDays, recap.freeDays))
    recap.longestFreeRun?.let { run ->
        Body(stringResource(R.string.recap_free_run, shortDayMonth(run.start), shortDayMonth(run.end)))
    }
}

@Composable
private fun LastPage(recap: YearRecap, actions: RecapPageActions, card: @Composable () -> Unit) {
    card()
    PageTitle(stringResource(R.string.recap_last_title, yearText(recap.year + 1)), top = 14.dp)
    Button(onClick = actions.onShare) {
        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.action_share))
    }
    InlineRow(
        icon = { Icon(Icons.Default.Favorite, null, tint = MaterialTheme.colorScheme.primary) },
        title = stringResource(R.string.recap_support_title),
        detail = stringResource(R.string.recap_support_detail),
        trailing = {
            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        },
        onClick = actions.onSupport,
    )
}

@Composable
private fun Hero(accent: Color, background: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    if (LocalRecapMeasureOnly.current) {
        Spacer(Modifier.fillMaxWidth().height(HERO_HEIGHT))
        return
    }
    val brush = if (background != null) {
        SolidColor(background)
    } else {
        Brush.verticalGradient(listOf(tinted(accent, 0.22f), tinted(accent, 0.10f)))
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(HERO_HEIGHT)
            .clip(RoundedCornerShape(28.dp))
            .background(brush),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        content = content,
    )
}

@Composable
private fun BigText(text: String, size: Int, color: Color? = null) {
    Text(
        text = text,
        fontSize = size.sp,
        lineHeight = (size + 4).sp,
        fontWeight = FontWeight.ExtraBold,
        color = color ?: MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
        maxLines = 2,
    )
}

@Composable
private fun UnitLine(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun Sub(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun PageTitle(text: String, top: Dp = 20.dp) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = top, bottom = 8.dp),
    )
}

@Composable
private fun Body(text: String, top: Dp = 0.dp) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = top),
    )
}

@Composable
private fun InlineRow(
    icon: @Composable () -> Unit,
    title: String,
    onClick: () -> Unit,
    detail: String? = null,
    action: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .padding(top = 14.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        icon()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (action != null) {
            Text(action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        trailing?.invoke()
    }
}

/** Returns [color] mixed into the theme's surface at [amount]. */
@Composable
private fun tinted(color: Color, amount: Float): Color = lerp(MaterialTheme.colorScheme.surface, color, amount)

@Composable
private fun dayMonth(date: LocalDate): String = skeleton(date, "MMMMd")

@Composable
private fun shortDayMonth(date: LocalDate): String = skeleton(date, "MMMd")

@Composable
private fun weekdayDayMonth(date: LocalDate): String = skeleton(date, "EEEEMMMMd")

/** Formats [date] in the language's order and digits ([DateTimeUtils.localizedFormatter]). */
@Composable
private fun skeleton(date: LocalDate, skeleton: String): String =
    DateTimeUtils.localizedFormatter(skeleton, currentLocale()).format(date)
