package org.onekash.kashcal.testutil

import android.content.res.Configuration
import android.os.LocaleList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import java.util.Locale

/**
 * A locale whose numbering system is set explicitly: Robolectric formats numbers with the JDK,
 * where a bare "ar" may still give Latin digits.
 */
const val ARABIC_DIGITS = "ar-u-nu-arab"

/**
 * Runs [content] with [LocalConfiguration] set to [localeTag], or unchanged when null. Text from
 * string resources stays English; only what reads the configuration's locale changes. A sheet's
 * dialog window provides its own configuration, so this reaches only content outside one.
 */
@Composable
fun WithLocale(localeTag: String?, content: @Composable () -> Unit) {
    if (localeTag == null) {
        content()
        return
    }
    val config = Configuration(LocalConfiguration.current).apply {
        setLocales(LocaleList(Locale.forLanguageTag(localeTag)))
    }
    CompositionLocalProvider(LocalConfiguration provides config, content = content)
}
