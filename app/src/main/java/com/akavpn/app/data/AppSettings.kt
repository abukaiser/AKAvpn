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

/** What split tunneling's app list means: apps that skip the VPN, or the only apps that use it. */
enum class SplitMode { BYPASS, ONLY }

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

    var splitMode: SplitMode
        get() = enumOr(KEY_SPLIT_MODE, SplitMode.BYPASS)
        set(v) = prefs.edit { putString(KEY_SPLIT_MODE, v.name) }

    /** The only apps that use the VPN, in [SplitMode.ONLY]. While empty, every app uses it. */
    var onlyApps: Set<String>
        get() = prefs.getStringSet(KEY_ONLY, emptySet())?.toSet() ?: emptySet()
        set(v) = prefs.edit { putStringSet(KEY_ONLY, v.toSet()) }

    /** Some apps currently connect outside the VPN. */
    val splitActive: Boolean get() = if (splitMode == SplitMode.ONLY) onlyApps.isNotEmpty() else excludedApps.isNotEmpty()

    /** "" follows the phone; otherwise a language code ("en", "bn"). */
    var language: String
        get() = prefs.getString(KEY_LANGUAGE, "").orEmpty()
        set(v) = prefs.edit { putString(KEY_LANGUAGE, v) }

    /** Ask for the fingerprint or screen lock when AKAvpn is opened. */
    var appLock: Boolean
        get() = prefs.getBoolean(KEY_APP_LOCK, false)
        set(v) = prefs.edit { putBoolean(KEY_APP_LOCK, v) }

    /** Connect when the phone joins a Wi-Fi network that isn't in [trustedWifi]. */
    var wifiAutoConnect: Boolean
        get() = prefs.getBoolean(KEY_WIFI_AUTO, false)
        set(v) = prefs.edit { putBoolean(KEY_WIFI_AUTO, v) }

    var trustedWifi: Set<String>
        get() = prefs.getStringSet(KEY_TRUSTED, emptySet())?.toSet() ?: emptySet()
        set(v) = prefs.edit { putStringSet(KEY_TRUSTED, v.toSet()) }

    /** The Wi-Fi connection already dealt with, so turning the VPN off there by hand is respected. */
    var lastWifiHandled: String
        get() = prefs.getString(KEY_LAST_WIFI, "").orEmpty()
        set(v) = prefs.edit { putString(KEY_LAST_WIFI, v) }

    /** When a paused VPN connects again (wall clock); 0 when not paused. Survives the app being closed. */
    var pausedUntil: Long
        get() = prefs.getLong(KEY_PAUSED, 0)
        set(v) = prefs.edit { putLong(KEY_PAUSED, v) }

    /** Apps that bypass the VPN, in [SplitMode.BYPASS]. */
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
        private const val KEY_SPLIT_MODE = "split_mode"
        private const val KEY_ONLY = "only_apps"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_APP_LOCK = "app_lock"
        private const val KEY_WIFI_AUTO = "wifi_auto"
        private const val KEY_TRUSTED = "trusted_wifi"
        private const val KEY_LAST_WIFI = "last_wifi"
        private const val KEY_PAUSED = "paused_until"
        private const val KEY_AUTO_UPDATE = "auto_update"
        private const val KEY_EXCLUDED = "excluded_apps"
    }
}
