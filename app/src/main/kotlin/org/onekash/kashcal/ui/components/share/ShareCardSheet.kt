package org.onekash.kashcal.ui.components.share

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.onekash.kashcal.R
import org.onekash.kashcal.domain.share.DateChipText
import org.onekash.kashcal.domain.share.ShareCardRenderer
import org.onekash.kashcal.domain.share.ShareCardStyle
import org.onekash.kashcal.domain.share.StripePosition

/**
 * Shows a bottom sheet that previews an event as a card image and shares it.
 *
 * The on-screen preview is the source of the shared pixels: [CardCapture] records it, and Send
 * shares the recording through [shareCapturedCard] (the PNG, plus an .ics from
 * [icsUriProvider]). The sheet closes once the chooser opens and stays open on a failure, so the
 * user can retry (ShareCardSheetTest).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareCardSheet(
    title: String?,
    location: String?,
    timeRangeText: String?,
    dateChip: DateChipText,
    stripe: StripePosition,
    stripeLabels: List<String>,
    isAllDay: Boolean,
    isMultiDay: Boolean,
    multiDayRangeText: String?,
    selectedStyle: ShareCardStyle,
    onStyleChange: (ShareCardStyle) -> Unit,
    onDismiss: () -> Unit,
    renderer: ShareCardRenderer,
    fileNameHint: String,
    /**
     * Provides an .ics to attach, so recipients can tap the file to add the event; what a null
     * result or a failure does is [shareCapturedCard]'s rule.
     */
    icsUriProvider: (suspend () -> Uri?)? = null,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val attribution = stringResource(R.string.share_as_card_attribution)
    val chooserTitle = stringResource(R.string.share_as_card_chooser_title)

    val graphicsLayer = rememberGraphicsLayer()
    val allDayLabel = stringResource(R.string.share_as_card_all_day)
    val sendFailedLabel = stringResource(R.string.share_as_card_share_failed)

    // The preview shows the card about 240 dp wide; CardCapture records it at full size.
    val previewScale = 240.dp / SHARE_CARD_SIZE.width

    var isSending by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            // No sheet title: the live preview shows what the sheet is for.

            // Live preview. The host Box fits the scaled preview (240 × 5/4 = 300 dp tall).
            //
            // No Crossfade between styles: switching is instant so the captured layer is never
            // an interpolated frame. A chip tap gives haptic feedback instead.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 36.dp, vertical = 16.dp)
                    .height(300.dp),
                contentAlignment = Alignment.Center,
            ) {
                CardCapture(graphicsLayer, previewScale) {
                    ShareCardComposable(
                        title = title,
                        location = location,
                        timeRangeText = timeRangeText,
                        style = selectedStyle,
                        dateChip = dateChip,
                        stripe = stripe,
                        stripeLabels = stripeLabels,
                        isAllDay = isAllDay,
                        isMultiDay = isMultiDay,
                        multiDayRangeText = multiDayRangeText,
                        attribution = attribution,
                        allDayLabel = allDayLabel,
                    )
                }
            }

            // Two emoji chips with a selected state need no "Style" label.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StyleChip(
                    label = stringResource(R.string.share_as_card_chip_standard),
                    emoji = "✨",
                    selected = selectedStyle == ShareCardStyle.Standard,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onStyleChange(ShareCardStyle.Standard)
                    },
                    modifier = Modifier.weight(1f),
                )
                StyleChip(
                    label = stringResource(R.string.share_as_card_chip_celebration),
                    emoji = "🎉",
                    selected = selectedStyle == ShareCardStyle.Celebration,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onStyleChange(ShareCardStyle.Celebration)
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            // Room above the primary action so the chips don't crowd Send.
            Spacer(Modifier.height(32.dp))

            // Send is the sheet's primary action: a full-width filled button with an icon.
            Button(
                onClick = {
                    if (isSending) return@Button
                    isSending = true
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    scope.launch {
                        try {
                            val opened = shareCapturedCard(
                                context = context,
                                renderer = renderer,
                                layer = graphicsLayer,
                                fileNameHint = fileNameHint,
                                chooserTitle = chooserTitle,
                                failureText = sendFailedLabel,
                                icsUriProvider = icsUriProvider,
                            )
                            // On a failure the sheet stays open so the user can retry.
                            if (opened) onDismiss()
                        } finally {
                            isSending = false
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .height(52.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.share_as_card_send))
            }
        }
    }
}

@Composable
private fun StyleChip(
    label: String,
    emoji: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
    } else {
        Color.Transparent
    }
    val labelColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline
    }

    androidx.compose.material3.OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(44.dp),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.5.dp, borderColor),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
            containerColor = bg,
            contentColor = labelColor,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) {
        Text(emoji, modifier = Modifier.padding(end = 6.dp))
        Text(
            text = label,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
    }
}
