package com.akavpn.app.system

import android.content.Context
import android.content.res.Configuration
import com.akavpn.app.data.AppSettings
import java.util.Locale

/** This context with the language chosen in Settings, for text shown outside the app's screens (notification, widget, tile). */
fun Context.localized(settings: AppSettings = AppSettings(this)): Context {
    val language = settings.language
    if (language.isEmpty()) return this
    return createConfigurationContext(Configuration(resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) })
}
