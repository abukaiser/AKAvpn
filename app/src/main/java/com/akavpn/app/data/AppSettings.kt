package com.akavpn.app.data

import android.content.Context
import androidx.core.content.edit

/** Dark grey, or pure black for OLED screens. The app is always dark so the status colours stay readable. */
enum class ThemeMode { DARK, AMOLED }

/** How cards are drawn. */
enum class SurfaceStyle { CARBON, FLAT, GLASS }

/** Accent colours. Each maps to a theme overlay in themes.xml. */
enum class Accent { RED, BLUE, OCEAN, EMERALD, AMBER, VIOLET, ROSE }

/**
 * DNS used while connected. [PROFILE] keeps the VPN provider's own DNS (recommended).
 * The others are public resolvers reached *through* the tunnel, so lookups still never leave the VPN.
 */
enum class DnsChoice(val servers: List<String>) {
    PROFILE(emptyList()),
    CLOUDFLARE(listOf("1.1.1.1", "1.0.0.1")),
    QUAD9(listOf("9.9.9.9", "149.112.112.112")),
    GOOGLE(listOf("8.8.8.8", "8.8.4.4")),
    ADGUARD(listOf("94.140.14.14", "94.140.15.15")),
}

/** App preferences. Nothing secret is stored here. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var theme: ThemeMode
        get() = enumOr(KEY_THEME, ThemeMode.AMOLED)
        set(v) = prefs.edit { putString(KEY_THEME, v.name) }

    var surface: SurfaceStyle
        get() = enumOr(KEY_SURFACE, SurfaceStyle.CARBON)
        set(v) = prefs.edit { putString(KEY_SURFACE, v.name) }

    var accent: Accent
        get() = enumOr(KEY_ACCENT, Accent.RED)
        set(v) = prefs.edit { putString(KEY_ACCENT, v.name) }

    /** Text size multiplier on top of the phone's own setting. */
    var fontScale: Float
        get() = prefs.getFloat(KEY_FONT_SCALE, 1f).takeIf { it in FONT_SCALES } ?: 1f
        set(v) = prefs.edit { putFloat(KEY_FONT_SCALE, v) }

    var autoConnect: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CONNECT, false)
        set(v) = prefs.edit { putBoolean(KEY_AUTO_CONNECT, v) }

    var showNotification: Boolean
        get() = prefs.getBoolean(KEY_NOTIFICATION, false)
        set(v) = prefs.edit { putBoolean(KEY_NOTIFICATION, v) }

    var haptics: Boolean
        get() = prefs.getBoolean(KEY_HAPTICS, true)
        set(v) = prefs.edit { putBoolean(KEY_HAPTICS, v) }

    var dns: DnsChoice
        get() = enumOr(KEY_DNS, DnsChoice.PROFILE)
        set(v) = prefs.edit { putString(KEY_DNS, v.name) }

    /** Apps that bypass the VPN (split tunnelling). */
    var excludedApps: Set<String>
        get() = prefs.getStringSet(KEY_EXCLUDED, emptySet())?.toSet() ?: emptySet()
        set(v) = prefs.edit { putStringSet(KEY_EXCLUDED, v.toSet()) }

    /** Settings › Updates › Check automatically: at most once a day, when the app is opened. */
    var autoUpdateCheck: Boolean
        get() = prefs.getBoolean(KEY_AUTO_UPDATE, true)
        set(v) = prefs.edit { putBoolean(KEY_AUTO_UPDATE, v) }

    private inline fun <reified T : Enum<T>> enumOr(key: String, default: T): T {
        val name = prefs.getString(key, null) ?: return default
        return enumValues<T>().firstOrNull { it.name == name } ?: default
    }

    companion object {
        val FONT_SCALES = listOf(0.85f, 1f, 1.15f, 1.3f)
        private const val KEY_THEME = "theme"
        private const val KEY_SURFACE = "surface"
        private const val KEY_ACCENT = "accent"
        private const val KEY_FONT_SCALE = "font_scale"
        private const val KEY_AUTO_CONNECT = "auto_connect"
        private const val KEY_NOTIFICATION = "notification"
        private const val KEY_HAPTICS = "haptics"
        private const val KEY_DNS = "dns"
        private const val KEY_AUTO_UPDATE = "auto_update"
        private const val KEY_EXCLUDED = "excluded_apps"
    }
}
