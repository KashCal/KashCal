package org.onekash.kashcal.ui.components.pickers

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import org.onekash.kashcal.R
import org.onekash.kashcal.data.preferences.KashCalDataStore
import org.onekash.kashcal.ui.shared.EventColorPalette
import org.onekash.kashcal.widget.WidgetColorSource

/**
 * Shows the widgets' accent color picker, independent of the app accent. Same grid and 92-color
 * wheel as [AccentColorSheet], plus a third source: following the app's colors, the default, so
 * the widgets stay in step until the user opts out.
 *
 * @param source decides which row or swatch shows as selected
 * @param selectedArgb the widget accent seed; highlighted only when [source] is SEED
 * @param onFollowApp called when the user picks the follow-the-app row
 * @param onUseDynamic called when the user picks the device's Material You palette
 * @param onColorSelected called with the chosen widget-only accent from a swatch or the wheel
 * @param onDismiss called on the sheet's dismiss request
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetAccentColorSheet(
    source: WidgetColorSource,
    selectedArgb: Int,
    onFollowApp: () -> Unit,
    onUseDynamic: () -> Unit,
    onColorSelected: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val defaultSeed = KashCalDataStore.ACCENT_SEED_DEFAULT

    var showWheel by rememberSaveable { mutableStateOf(false) }
    var wheelPendingArgb by rememberSaveable {
        mutableIntStateOf(EventColorPalette.nearestWheelEntry(selectedArgb).argb)
    }
    val wheelPending = EventColorPalette.entryForArgbOrDefault(wheelPendingArgb)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // Swipes and shows its handle as [ColorPaletteSheet] does.
        dragHandle = if (showWheel) null else { { BottomSheetDefaults.DragHandle() } },
        sheetGesturesEnabled = !showWheel
    ) {
        Crossfade(
            targetState = showWheel,
            animationSpec = tween(200),
            label = "widget-accent-sheet-mode"
        ) { wheelMode ->
            if (wheelMode) {
                WheelContent(
                    selected = wheelPending,
                    onSelectionChange = { wheelPendingArgb = it.argb },
                    onBack = { showWheel = false },
                    onDone = { onColorSelected(wheelPendingArgb) }
                )
            } else {
                Column {
                    // Follow the app's accent and color source (the default).
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.settings_widget_color_follow_app)) },
                        supportingContent = { Text(stringResource(R.string.settings_widget_color_follow_app_desc)) },
                        trailingContent = {
                            if (source == WidgetColorSource.FOLLOW_APP) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = stringResource(R.string.cd_checkmark),
                                )
                            }
                        },
                        modifier = Modifier.clickable { onFollowApp() },
                    )

                    // Material You wallpaper colors.
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.settings_accent_color_dynamic)) },
                        supportingContent = { Text(stringResource(R.string.settings_accent_color_dynamic_desc)) },
                        trailingContent = {
                            if (source == WidgetColorSource.DYNAMIC) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = stringResource(R.string.cd_checkmark),
                                )
                            }
                        },
                        modifier = Modifier.clickable { onUseDynamic() },
                    )

                    // The first cell commits the brand-teal default seed, not null, so a chosen
                    // swatch always resolves to a concrete color.
                    val defaultCell: @Composable () -> Unit = {
                        SwatchCell(
                            color = Color(defaultSeed),
                            label = R.string.settings_accent_color_brand,
                            isSelected = source == WidgetColorSource.SEED && selectedArgb == defaultSeed,
                            isDefault = true,
                            onClick = { onColorSelected(defaultSeed) }
                        )
                    }
                    val paletteCells: List<@Composable () -> Unit> =
                        EventColorPalette.entries.drop(1).map { entry ->
                            {
                                SwatchCell(
                                    color = Color(entry.argb),
                                    label = entry.labelRes,
                                    isSelected = source == WidgetColorSource.SEED && selectedArgb == entry.argb,
                                    isDefault = false,
                                    onClick = { onColorSelected(entry.argb) }
                                )
                            }
                        }
                    // Outside SEED no swatch is active, so the label names the source. Brand
                    // teal isn't a palette entry and would read as "Custom", so it gets its own.
                    val labelRes = when {
                        source == WidgetColorSource.FOLLOW_APP -> R.string.settings_widget_color_follow_app
                        source == WidgetColorSource.DYNAMIC -> R.string.settings_accent_color_dynamic
                        selectedArgb == defaultSeed -> R.string.settings_accent_color_brand
                        else -> EventColorPalette.stringResIdForColor(selectedArgb)
                    }
                    GridContentImpl(
                        cells = listOf(defaultCell) + paletteCells,
                        rowLabelRes = labelRes,
                        onMoreColors = {
                            wheelPendingArgb = EventColorPalette.nearestWheelEntry(selectedArgb).argb
                            showWheel = true
                        }
                    )
                }
            }
        }
    }
}
