package org.onekash.kashcal.ui.components.recap

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.onekash.kashcal.R
import org.onekash.kashcal.domain.recap.Persona
import org.onekash.kashcal.domain.recap.RecapPage
import org.onekash.kashcal.domain.recap.YearRecap
import org.onekash.kashcal.ui.components.kash.KashPose
import org.onekash.kashcal.ui.components.kash.kashDrawable
import org.onekash.kashcal.ui.components.share.SHARE_CARD_SIZE
import org.onekash.kashcal.util.DateTimeUtils
import java.text.NumberFormat
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.util.Locale

/** Test tag on the year card's fixed-size box. */
internal const val YEAR_RECAP_CARD_TAG = "year_recap_card"

/** Test tag on the card's Kash drawing. */
internal const val YEAR_RECAP_CARD_KASH_TAG = "year_recap_card_kash"

/** Test tag on the card's tile at [index], in reading order. */
internal fun yearRecapTileTag(index: Int) = "year_recap_tile_$index"

private val INK = Color(0xFF1A1C20)
private val MUTED = Color(0xFF44474E)

/**
 * Lays out the year card: the last page's hero and the shared image, so what the user sees is
 * what gets sent (YearRecapCardTest). Pure visual, like
 * [org.onekash.kashcal.ui.components.share.ShareCardComposable], at [SHARE_CARD_SIZE].
 *
 * Colors are fixed, not the theme's, and font scale is locked to 1, so every user shares the
 * same card. It shows only counts, the persona, the busiest month and the top calendar's name
 * when [org.onekash.kashcal.domain.recap.CalendarShare.showsName] allows it; event titles never
 * appear. A tile whose page was left out of the story is left out here too.
 *
 * @param timePattern pattern for the persona line's time of day, e.g. "h:mm a".
 */
@Composable
fun YearRecapCard(recap: YearRecap, timePattern: String, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1f)) {
        Box(
            modifier = modifier
                .requiredSize(SHARE_CARD_SIZE)
                .testTag(YEAR_RECAP_CARD_TAG)
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.verticalGradient(listOf(tint(RecapColors.Teal, 0.22f), tint(RecapColors.Teal, 0.09f)))),
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(top = 36.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.recap_card_eyebrow, yearText(recap.year)),
                    color = MUTED,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                )
                Text(
                    text = personaName(recap.persona.persona),
                    color = INK,
                    fontSize = 52.sp,
                    lineHeight = 56.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    modifier = Modifier.padding(top = 4.dp, start = 20.dp, end = 20.dp),
                )
                Text(
                    text = personaLine(recap, timePattern),
                    color = MUTED,
                    fontSize = 16.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp, start = 24.dp, end = 24.dp),
                )
                Spacer(Modifier.height(22.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    cardTiles(recap).withIndex().chunked(2).forEach { row ->
                        // Tiles in a row share the taller one's height, so a tile with a detail
                        // line doesn't stand above its neighbour.
                        Row(
                            modifier = Modifier.height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            row.forEach { (i, tile) -> CardTile(tile, Modifier.testTag(yearRecapTileTag(i))) }
                        }
                    }
                }
                // The gap takes what the text leaves, so long translations push Kash down
                // rather than run over it.
                Spacer(Modifier.weight(1f))
                Image(
                    painter = painterResource(kashDrawable(KashPose.CALENDAR, darkFur = false)),
                    contentDescription = null,
                    modifier = Modifier.width(84.dp).testTag(YEAR_RECAP_CARD_KASH_TAG),
                )
                Text(text = stringResource(R.string.app_name), color = MUTED, fontSize = 14.sp)
            }
        }
    }
}

private data class Tile(val value: String, val label: String, val color: Color, val detail: String? = null)

@Composable
private fun cardTiles(recap: YearRecap): List<Tile> {
    val numbers = NumberFormat.getIntegerInstance(currentLocale())
    return buildList {
        add(
            if (recap.hoursEventCountOnly) {
                Tile(
                    numbers.format(recap.eventCount),
                    pluralStringResource(R.plurals.recap_tile_events, recap.eventCount),
                    RecapColors.DodgerBlue,
                )
            } else {
                val hours = recap.timedMinutes / 60
                Tile(
                    numbers.format(hours),
                    pluralStringResource(R.plurals.recap_tile_hours, hours.toInt()),
                    RecapColors.DodgerBlue,
                    detail = pluralStringResource(R.plurals.recap_events_count, recap.eventCount, numbers.format(recap.eventCount)),
                )
            },
        )
        val top = recap.calendarShares.firstOrNull()
        if (RecapPage.TOP_CALENDAR in recap.pages && top != null) {
            add(
                if (top.showsName) {
                    Tile(top.name.trim(), stringResource(R.string.recap_tile_top_calendar_share, top.percent), RecapColors.RoyalBlue)
                } else {
                    Tile(stringResource(R.string.recap_percent, top.percent), stringResource(R.string.recap_tile_top_calendar), RecapColors.RoyalBlue)
                },
            )
        }
        val month = recap.busiestMonth
        if (RecapPage.BUSIEST_MONTH in recap.pages && month != null) {
            add(Tile(monthName(month), stringResource(R.string.recap_tile_busiest_month), RecapColors.Orchid))
        }
        if (RecapPage.FREE_DAYS in recap.pages) {
            add(
                Tile(
                    numbers.format(recap.freeDays),
                    pluralStringResource(R.plurals.recap_tile_free_days, recap.freeDays),
                    RecapColors.SeaGreen,
                ),
            )
        }
    }
}

@Composable
private fun CardTile(tile: Tile, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .width(180.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(18.dp))
            .background(tint(tile.color, 0.16f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(
            text = tile.value,
            color = INK,
            fontSize = 28.sp,
            lineHeight = 32.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(text = tile.label, color = MUTED, fontSize = 14.sp, maxLines = 2)
        tile.detail?.let { Text(text = it, color = MUTED, fontSize = 12.sp, maxLines = 1) }
    }
}

/** Returns [color] mixed into white at [amount], the tint the card's surfaces use. */
private fun tint(color: Color, amount: Float): Color = lerp(Color.White, color, amount)

/** Returns the persona's name. */
@Composable
internal fun personaName(persona: Persona): String = stringResource(
    when (persona) {
        Persona.EARLY_BIRD -> R.string.recap_persona_early_bird
        Persona.NIGHT_OWL -> R.string.recap_persona_night_owl
        Persona.WEEKEND_WARRIOR -> R.string.recap_persona_weekend_warrior
        Persona.CREATURE_OF_HABIT -> R.string.recap_persona_creature_of_habit
        Persona.JUGGLER -> R.string.recap_persona_juggler
        Persona.FREE_SPIRIT -> R.string.recap_persona_free_spirit
        Persona.SPRINTER -> R.string.recap_persona_sprinter
        Persona.STEADY -> R.string.recap_persona_steady
    },
)

/** Returns the line under the persona, built from its evidence number. */
@Composable
internal fun personaLine(recap: YearRecap, timePattern: String): String {
    val n = recap.persona.evidence
    val locale = currentLocale()
    val timeFormat = DateTimeFormatter.ofPattern(timePattern, locale).withDecimalStyle(DecimalStyle.of(locale))
    fun time(t: LocalTime) = t.format(timeFormat)
    return when (recap.persona.persona) {
        Persona.EARLY_BIRD -> pluralStringResource(R.plurals.recap_persona_early_bird_line, n, n, time(Persona.EARLY_END))
        Persona.NIGHT_OWL -> pluralStringResource(R.plurals.recap_persona_night_owl_line, n, n, time(Persona.LATE_END))
        Persona.WEEKEND_WARRIOR -> stringResource(R.string.recap_persona_weekend_warrior_line, n)
        Persona.CREATURE_OF_HABIT -> stringResource(R.string.recap_persona_creature_of_habit_line, n)
        Persona.JUGGLER -> pluralStringResource(R.plurals.recap_persona_juggler_line, n, n, Persona.HEAVY_DAY_EVENTS)
        Persona.FREE_SPIRIT -> stringResource(R.string.recap_persona_free_spirit_line, n)
        Persona.SPRINTER -> {
            val ratio = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }.format(n / 10.0)
            stringResource(R.string.recap_persona_sprinter_line, monthName(recap.persona.month ?: recap.busiestMonth ?: 1), ratio)
        }
        Persona.STEADY -> stringResource(R.string.recap_persona_steady_line)
    }
}

/** Returns the month's standalone name in the app's locale, e.g. "March". */
@Composable
internal fun monthName(month: Int): String =
    DateTimeFormatter.ofPattern("LLLL", currentLocale()).format(java.time.Month.of(month))

@Composable
internal fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

/** Returns [year] in the current locale's digits ([DateTimeUtils.formatYear]). */
@Composable
internal fun yearText(year: Int): String = DateTimeUtils.formatYear(year, currentLocale())
