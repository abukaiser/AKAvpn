package com.akavpn.app.config

/**
 * Applies the user's connection settings to a saved (hardened) config right before connecting.
 * The saved profile itself is never changed. Pure Kotlin so it's covered by fast unit tests.
 */
object ConfigTweaks {

    private val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
    private val APP_KEYS = setOf("excludedapplications", "includedapplications")

    /**
     * @param dnsServers replaces the profile's DNS servers when not empty. AllowedIPs stays
     *   0.0.0.0/0, ::/0, so the lookups still travel inside the tunnel and can't leak.
     * @param excludedApps package names that bypass the VPN. Invalid names are ignored.
     * @param onlyApps when not empty, only these apps use the VPN and [excludedApps] doesn't apply.
     */
    fun apply(config: String, dnsServers: List<String>, excludedApps: Set<String>, ownPackage: String? = null, onlyApps: Set<String> = emptySet()): String {
        val only = onlyApps.filter { PACKAGE.matches(it) && it != ownPackage }.sorted()
        val apps = only.ifEmpty { excludedApps }.filter { PACKAGE.matches(it) && it != ownPackage }.sorted()
        if (dnsServers.isEmpty() && apps.isEmpty()) return config

        val out = mutableListOf<String>()
        var section = ""
        var lastInterfaceLine = -1
        for (line in config.split('\n')) {
            val trimmed = line.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                section = trimmed.substring(1, trimmed.length - 1).trim().lowercase()
                out += line
                if (section == "interface") lastInterfaceLine = out.lastIndex
                continue
            }
            if (section == "interface") {
                val key = trimmed.substringBefore('=').trim().lowercase()
                when {
                    key in APP_KEYS -> continue
                    key == "dns" && dnsServers.isNotEmpty() -> out += "DNS = " + dnsServers.joinToString(", ")
                    else -> out += line
                }
                if (trimmed.isNotEmpty()) lastInterfaceLine = out.lastIndex
            } else {
                out += line
            }
        }
        if (apps.isNotEmpty() && lastInterfaceLine >= 0) {
            out.add(lastInterfaceLine + 1, (if (only.isEmpty()) "ExcludedApplications = " else "IncludedApplications = ") + apps.joinToString(", "))
        }
        return out.joinToString("\n")
    }
}
