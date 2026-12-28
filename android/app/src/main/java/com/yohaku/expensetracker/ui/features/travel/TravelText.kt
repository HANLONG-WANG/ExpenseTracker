package com.yohaku.expensetracker.ui.features.travel

import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.yohaku.expensetracker.ui.theme.LocalLanguage
import java.util.Locale

/** The ledger's chosen language can differ from the device locale. */
@Composable internal fun travelText(@StringRes id:Int):String {
    val context=LocalContext.current
    val language=LocalLanguage.current
    val localized=remember(context,language) {
        context.createConfigurationContext(Configuration(context.resources.configuration).apply {
            setLocale(if(language=="ja")Locale.JAPAN else Locale.SIMPLIFIED_CHINESE)
        })
    }
    return localized.getString(id)
}
