package com.akavpn.app.config

import java.util.Locale

/** Finds a country code in a server's name ("wg-NL-FREE-12") or address ("nl-free-12.protonvpn.net") and shows its flag. */
object CountryFlag {
    private val CODES = Locale.getISOCountries().toSet() + "UK"

    /** The flag emoji, or null when no country is recognised. */
    fun of(name: String, server: String): String? = code(name, server)?.let { code ->
        val iso = if (code == "UK") "GB" else code
        iso.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
    }

    fun code(name: String, server: String): String? {
        // Capitals only: "no", "in" and "my" are also ordinary words.
        name.split(Regex("[^A-Za-z]+")).firstOrNull { it in CODES }?.let { return it }
        // The start of a host name such as "nl-free-12…" or "us41…"; never an IP address or "vpn.example.com".
        return Regex("^([a-z]{2})[-0-9]").find(server.lowercase())?.groupValues?.get(1)?.uppercase()?.takeIf { it in CODES }
    }

    /** "🇳🇱 wg-NL-FREE-12". */
    fun label(name: String, server: String): String = of(name, server)?.let { "$it $name" } ?: name
}
