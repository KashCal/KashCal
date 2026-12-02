package org.onekash.kashcal.ui.components.share

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.onekash.kashcal.domain.share.ShareCardRenderer
import org.onekash.kashcal.util.ShareCardIntentBuilder
import org.onekash.kashcal.util.ShareChooser

/**
 * A shared card's layout size, the 4:5 of the PNG [ShareCardRenderer.writePng] writes
 * ([org.onekash.kashcal.domain.share.SHARE_CARD_PNG_WIDTH] by
 * [org.onekash.kashcal.domain.share.SHARE_CARD_PNG_HEIGHT]).
 */
internal val SHARE_CARD_SIZE = DpSize(420.dp, 525.dp)

/**
 * Lays [content] out at [SHARE_CARD_SIZE] whatever room the parent gives, records its draw into
 * [layer] and shows it at [previewScale] (CardCaptureTest).
 *
 * The scale applies after the record, so the layer holds the full-size card and the user sends
 * what the preview shows. The card is a designed image, not UI: font scale is locked to 1 so a
 * large system font can't push text off it; the device's density stays.
 */
@Composable
internal fun CardCapture(
    layer: GraphicsLayer,
    previewScale: Float,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val deviceDensity = LocalDensity.current
    val captureDensity = remember(deviceDensity) { Density(deviceDensity.density, fontScale = 1f) }
    CompositionLocalProvider(LocalDensity provides captureDensity) {
        Box(
            modifier = modifier
                .requiredSize(SHARE_CARD_SIZE)
                .scale(previewScale)
                .drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                },
        ) {
            content()
        }
    }
}

/**
 * Writes [layer] as a PNG through [renderer] and opens the KashCal share chooser
 * ([ShareChooser.createKashCalChooser]) titled [chooserTitle]; returns true when it opened.
 *
 * [icsUriProvider], when given, adds an .ics to the share (`ACTION_SEND_MULTIPLE`); a null
 * result or an exception from it shares the image alone. A failed image or no app to share with
 * shows [failureText] as a toast and returns false. A cancellation, from the write or the .ics,
 * is rethrown with no toast.
 */
internal suspend fun shareCapturedCard(
    context: Context,
    renderer: ShareCardRenderer,
    layer: GraphicsLayer,
    fileNameHint: String,
    chooserTitle: String,
    failureText: String,
    icsUriProvider: (suspend () -> Uri?)? = null,
): Boolean {
    val png = renderer.writePng(context, fileNameHint, layer).getOrElse { e ->
        if (e is CancellationException) throw e
        Log.w(TAG, "Card PNG failed", e)
        Toast.makeText(context, failureText, Toast.LENGTH_SHORT).show()
        return false
    }
    val ics = icsUriProvider?.let { provider ->
        try {
            provider()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "ICS export failed", e)
            null
        }
    }
    val chooser = ShareChooser.createKashCalChooser(
        context, ShareCardIntentBuilder.buildPayload(pngUri = png, icsUri = ics), chooserTitle,
    )
    return try {
        context.startActivity(chooser)
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "No activity to handle share", e)
        Toast.makeText(context, failureText, Toast.LENGTH_SHORT).show()
        false
    }
}

private const val TAG = "CardCapture"
