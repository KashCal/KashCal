package org.onekash.kashcal.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.onekash.kashcal.R

// The rows rise in one after another, starting half a second in so the sheet's hero shows first.
private const val ROWS_DELAY_MS = 520L
private const val ROW_STAGGER_MS = 60L
private const val ROW_DURATION_MS = 420
private const val ROW_RISE_DP = 14f

/** The sheets' entrance curve: a quick start that eases gently into place. */
internal val SheetEntranceEasing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

/**
 * Returns where an entrance starts, from [initialHeroPhase]: at the beginning, or with motion off
 * already at rest.
 */
internal fun entranceStartProgress(motionEnabled: Boolean): Float =
    if (initialHeroPhase(motionEnabled) == HeroPhase.END) 1f else 0f

/**
 * Returns one progress value per entry of [delaysMs], each going from 0 to 1 over [durationMs]
 * after its delay, along [easing]. It plays once per sheet: a rotation mid-entrance shows the end,
 * not a replay, and with motion off every value starts at 1.
 */
@Composable
internal fun rememberEntranceProgress(
    delaysMs: List<Long>,
    durationMs: Int,
    motionEnabled: Boolean,
    easing: Easing = SheetEntranceEasing,
): List<Animatable<Float, AnimationVector1D>> {
    var played by rememberSaveable { mutableStateOf(false) }
    val start = if (played) 1f else entranceStartProgress(motionEnabled)
    val progress = remember { List(delaysMs.size) { Animatable(start) } }
    LaunchedEffect(Unit) {
        if (played || !motionEnabled) return@LaunchedEffect
        played = true
        progress.forEachIndexed { index, value ->
            launch {
                delay(delaysMs[index])
                value.animateTo(1f, tween(durationMs, easing = easing))
            }
        }
    }
    return progress
}

/**
 * Returns whether sheet entrances and illustrations move, read once: false with "Remove
 * animations" on.
 */
@Composable
internal fun rememberHeroMotionEnabled(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) { heroMotionEnabled(resolver) }
}

/**
 * Lays out a full-height sheet the way the first-run sheet does: [body] as one group centered in
 * the space above [footer], which stays pinned at the bottom. At large font sizes the group
 * scrolls and the footer stays put.
 */
@Composable
internal fun CenteredSheetLayout(
    footer: @Composable () -> Unit = {},
    body: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
                content = body,
            )
        }
        footer()
    }
}

/**
 * Shows that no app opened a link while [failed], below the links it reports on. The text is
 * always in the tree, empty until then: TalkBack announces a live region when its text changes,
 * not when the node first appears.
 */
@Composable
internal fun LinkFailedLine(failed: Boolean) {
    Text(
        text = if (failed) stringResource(R.string.about_link_failed) else "",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .padding(top = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/**
 * Holds one row's picture, its two texts and what a tap does. The picture is either [icon], tinted
 * on the theme's tile, or [image], a drawable that fills the tile in its own colors.
 * [opensBrowser] swaps the chevron for the open-in-new glyph and has TalkBack say the row opens
 * the browser.
 */
internal class SheetRowSpec(
    val icon: ImageVector?,
    @StringRes val title: Int,
    @StringRes val detail: Int,
    val onClick: () -> Unit,
    val opensBrowser: Boolean = false,
    @DrawableRes val image: Int? = null,
) {
    init {
        require((icon == null) != (image == null)) { "A row takes an icon or an image" }
    }
}

/** Shows [rows], rising in one after another once per sheet. */
@Composable
internal fun RisingRows(rows: List<SheetRowSpec>, motionEnabled: Boolean) {
    val progress = rememberEntranceProgress(
        delaysMs = rows.indices.map { ROWS_DELAY_MS + it * ROW_STAGGER_MS },
        durationMs = ROW_DURATION_MS,
        motionEnabled = motionEnabled,
    )
    val risePx = with(LocalDensity.current) { ROW_RISE_DP.dp.toPx() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEachIndexed { index, row ->
            SheetRow(
                spec = row,
                modifier = Modifier.graphicsLayer {
                    val t = progress[index].value
                    alpha = t
                    translationY = (1f - t) * risePx
                },
            )
        }
    }
}

/** Shows one tappable row: a picture tile, a title and a detail line. */
@Composable
private fun SheetRow(
    spec: SheetRowSpec,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(spec.title)
    val detail = stringResource(spec.detail)
    val opensInBrowser = stringResource(R.string.cd_opens_in_browser)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = spec.onClick)
            // The open-in-new glyph is the only "leaves the app" cue and TalkBack skips it, so
            // the row's label says it.
            .semantics(mergeDescendants = true) {
                if (spec.opensBrowser) contentDescription = "$title, $detail, $opensInBrowser"
            }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            if (spec.image != null) {
                Image(
                    painter = painterResource(spec.image),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (spec.icon != null) {
                Icon(
                    imageVector = spec.icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = if (spec.opensBrowser) Icons.AutoMirrored.Filled.OpenInNew
            else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
