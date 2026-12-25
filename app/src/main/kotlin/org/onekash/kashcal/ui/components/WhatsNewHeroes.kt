package org.onekash.kashcal.ui.components

import android.content.ContentResolver
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.onekash.kashcal.R
import org.onekash.kashcal.domain.whatsnew.WhatsNewHero
import org.onekash.kashcal.ui.components.kash.KashWaveEntrance
import org.onekash.kashcal.util.DateTimeUtils
import java.time.LocalTime

/** Which frame an illustration shows while it isn't playing. */
internal enum class HeroPhase { START, END }

/**
 * Returns the frame an illustration rests on: the start, ready to play, or with motion off the
 * end, which shows the whole idea in one still.
 */
internal fun initialHeroPhase(motionEnabled: Boolean): HeroPhase =
    if (motionEnabled) HeroPhase.START else HeroPhase.END

/** Returns false when the system's "Remove animations" sets the animator duration scale to 0. */
internal fun heroMotionEnabled(resolver: ContentResolver): Boolean =
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f

/** The times the sample booking page offers, in the order it lists them. */
internal val BOOKING_ART_TIMES: List<LocalTime> = listOf(
    LocalTime.of(9, 0), LocalTime.of(10, 30),
    LocalTime.of(13, 0), LocalTime.of(14, 30),
    LocalTime.of(15, 15), LocalTime.of(16, 0),
)

/** Frame delays of the booking illustration: every time open, then one picked. */
internal val BOOKING_ART_FRAMES = listOf(1200L, 3400L)

/** Returns the time shown as picked in frame [frame] of [BOOKING_ART_FRAMES], or null for none. */
internal fun bookingArtPick(frame: Int): LocalTime? = if (frame >= 1) BOOKING_ART_TIMES[2] else null

/**
 * Draws [hero]'s illustration, decorative and hidden from TalkBack. It loops while [playing]
 * and [motionEnabled]; otherwise it rests on [initialHeroPhase]'s frame. Times use [timePattern].
 * Its text ignores the font scale, as a picture's would: the frame has a fixed height, and larger
 * text would push the sample times out of it.
 */
@Composable
internal fun WhatsNewHeroArt(
    hero: WhatsNewHero,
    timePattern: String,
    playing: Boolean,
    motionEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1f)) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) {
            val rest = initialHeroPhase(motionEnabled)
            val play = playing && motionEnabled
            when (hero) {
                WhatsNewHero.BOOKING -> BookingArt(timePattern, play, rest)
            }
        }
    }
}

/**
 * Runs [frames] in a loop while [play] is true, holding each for its delay in milliseconds, and
 * returns the current frame index. Not playing, it holds the first frame for [HeroPhase.START]
 * and the last for [HeroPhase.END].
 */
@Composable
private fun loopFrames(play: Boolean, rest: HeroPhase, frames: List<Long>): Int {
    val restFrame = if (rest == HeroPhase.START) 0 else frames.lastIndex
    var frame by remember { mutableIntStateOf(restFrame) }
    LaunchedEffect(play, rest) {
        frame = restFrame
        if (!play) return@LaunchedEffect
        while (true) {
            for (index in frames.indices) {
                frame = index
                delay(frames[index])
            }
        }
    }
    return frame
}

/** Kash beside a sample booking page, where a visitor picks one of the open times. */
@Composable
private fun BookingArt(timePattern: String, play: Boolean, rest: HeroPhase) {
    val pick = bookingArtPick(loopFrames(play, rest, BOOKING_ART_FRAMES))
    Row(
        modifier = Modifier.padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Still, so the picked time is the one thing that moves.
        KashWaveEntrance(motionEnabled = false, modifier = Modifier.width(104.dp))
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shadowElevation = 3.dp,
            // Narrower on a small screen, where Kash and the full page don't both fit.
            modifier = Modifier.weight(1f, fill = false).widthIn(max = 180.dp),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.whats_new_v860_sample_heading),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                BOOKING_ART_TIMES.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pair.forEach { time ->
                            BookingTime(
                                text = DateTimeUtils.formatTime(time.hour, time.minute, timePattern),
                                picked = time == pick,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One time on the sample booking page, filled in once [picked]. */
@Composable
private fun BookingTime(text: String, picked: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(
        if (picked) colors.primary else colors.surfaceContainerLowest, tween(300), label = "time container",
    )
    val content by animateColorAsState(
        if (picked) colors.onPrimary else colors.primary, tween(300), label = "time text",
    )
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = container,
        contentColor = content,
        border = BorderStroke(1.dp, colors.primary),
        modifier = modifier,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // Some languages write AM and PM as whole words.
            autoSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = 12.sp, stepSize = 0.5.sp),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 5.dp),
        )
    }
}
