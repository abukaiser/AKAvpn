package com.akavpn.app.config

import java.net.Inet6Address
import java.net.InetAddress
import java.util.Base64

/**
 * Checks an imported WireGuard .conf file and turns it into a "hardened" config that:
 *  - sends ALL traffic (IPv4 and IPv6) into the tunnel,
 *  - always uses the provider's DNS servers,
 *  - keeps the connection alive so the handshake happens right away.
 *
 * Every problem is reported in plain language. Pure Kotlin (no Android classes),
 * so it is covered by fast unit tests.
 */
object ProfileValidator {

    const val MAX_FILE_BYTES = 64 * 1024
    const val KEEPALIVE_SECONDS = 25

    /** Settings only meaningful for desktop wg-quick; harmless to drop on a phone. */
    private val DESKTOP_ONLY_KEYS = setOf("table", "preup", "postup", "predown", "postdown", "saveconfig", "fwmark")
    /** Settings from the official WireGuard Android app that would let traffic skip the VPN. */
    private val APP_SPLIT_KEYS = setOf("excludedapplications", "includedapplications")
    /** AmneziaWG obfuscation settings: the official WireGuard library cannot use these. */
    private val AMNEZIA_KEYS = setOf("jc", "jmin", "jmax", "s1", "s2", "h1", "h2", "h3", "h4", "i1", "i2", "i3", "i4", "i5")

    private val INTERFACE_KEYS = setOf("privatekey", "address", "dns", "mtu", "listenport")
    private val PEER_KEYS = setOf("publickey", "presharedkey", "endpoint", "allowedips", "persistentkeepalive")

    private val HOSTNAME = Regex("^(?=.{1,253}\\.?$)[0-9A-Za-z](?:[0-9A-Za-z-]{0,61}[0-9A-Za-z])?(?:\\.[0-9A-Za-z](?:[0-9A-Za-z-]{0,61}[0-9A-Za-z])?)*\\.?$")
    private val IPV4 = Regex("^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$")
    private val IPV6_CHARS = Regex("^[0-9A-Fa-f:.]+$")

    fun validate(bytes: ByteArray): ImportResult {
        if (bytes.isEmpty()) {
            return fail("This file is empty", "The file has nothing in it. Download the WireGuard configuration again from your VPN account.")
        }
        if (bytes.size > MAX_FILE_BYTES) {
            return fail("This file is too big", "A WireGuard profile is a small text file (usually under 1 KB). This one is ${bytes.size / 1024} KB, so it's probably not a VPN profile.")
        }
        val text = String(bytes, Charsets.UTF_8)
        if (text.contains('\u0000') || text.contains('\uFFFD')) {
            return fail("This isn't a text file", "WireGuard profiles are plain text files ending in .conf. This file looks like a picture, PDF or other non-text file.")
        }
        return validate(text)
    }

    fun validate(rawText: String): ImportResult {
        val text = rawText.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')

        if (looksLikeOpenVpn(text)) {
            return fail(
                "This is an OpenVPN file, not WireGuard",
                "This app only works with WireGuard profiles. In your VPN account, choose the WireGuard configuration (a .conf file), not OpenVPN (.ovpn).",
            )
        }

        val notes = mutableListOf<String>()
        var section: String? = null
        var interfaceCount = 0
        var peerCount = 0
        val iface = LinkedHashMap<String, MutableList<String>>()
        val peer = LinkedHashMap<String, MutableList<String>>()

        for ((index, rawLine) in text.split('\n').withIndex()) {
            val lineNo = index + 1
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) continue

            if (line.startsWith("[") && line.endsWith("]")) {
                when (line.substring(1, line.length - 1).trim().lowercase()) {
                    "interface" -> { section = "interface"; interfaceCount++ }
                    "peer" -> { section = "peer"; peerCount++ }
                    else -> return fail(
                        "Unknown section on line $lineNo",
                        "The file has a section called $line. WireGuard profiles only have [Interface] and [Peer] sections. The file may be damaged or meant for another app.",
                    )
                }
                continue
            }

            val eq = line.indexOf('=')
            if (eq <= 0) {
                return fail(
                    "Line $lineNo doesn't make sense",
                    "Each line should look like “Name = value”. Line $lineNo doesn't. The file may have been changed or damaged. Download a fresh copy.",
                )
            }
            val key = line.substring(0, eq).trim().lowercase()
            val value = line.substring(eq + 1).trim()

            if (section == null) {
                return fail(
                    "This doesn't look like a WireGuard profile",
                    "A WireGuard profile starts with an [Interface] section. This file has settings before that. Make sure you picked the .conf file from your VPN account.",
                )
            }
            if (key in AMNEZIA_KEYS) {
                return fail(
                    "This profile is for AmneziaWG",
                    "The file contains AmneziaWG settings (like “${line.substring(0, eq).trim()}”). This app uses standard WireGuard, which can't use them. Download a standard WireGuard configuration instead.",
                )
            }
            if (section == "interface") {
                when (key) {
                    in INTERFACE_KEYS -> iface.getOrPut(key) { mutableListOf() }.add(value)
                    in DESKTOP_ONLY_KEYS -> noteOnce(notes, "Removed computer-only settings (such as PostUp) that phones can't use.")
                    in APP_SPLIT_KEYS -> noteOnce(notes, "Removed the “only some apps” setting: every app on your phone will use the VPN.")
                    else -> return unknownSetting(line.substring(0, eq).trim(), "[Interface]", lineNo)
                }
            } else {
                if (peerCount > 1) continue // reported below
                if (key in PEER_KEYS) peer.getOrPut(key) { mutableListOf() }.add(value)
                else return unknownSetting(line.substring(0, eq).trim(), "[Peer]", lineNo)
            }
        }

        if (interfaceCount == 0) {
            return fail(
                "This doesn't look like a WireGuard profile",
                "The file has no [Interface] section. Make sure you picked the WireGuard .conf file you downloaded from your VPN account.",
            )
        }
        if (interfaceCount > 1) {
            return fail("This file contains more than one profile", "It has $interfaceCount [Interface] sections. Download one configuration per file and import each one separately.")
        }
        if (peerCount == 0) {
            return fail("No VPN server in this file", "The file is missing its [Peer] section, which says which server to connect to. Download the configuration again.")
        }
        if (peerCount > 1) {
            return fail(
                "This file lists several servers",
                "This app connects to one server per profile, so it can send all your traffic safely. Download a separate configuration for each server and import them one by one.",
            )
        }

        // ---- [Interface] ----
        val privateKey = single(iface, "privatekey")
            ?: return fail("The private key is missing", "Your profile needs a “PrivateKey” line under [Interface]. Download the configuration again; don't edit the file by hand.")
        if (!isValidKey(privateKey)) {
            return fail("The private key is damaged", "The “PrivateKey” in this file isn't a valid WireGuard key. Download the configuration again; don't edit the file by hand.")
        }

        val addresses = splitList(iface["address"])
        if (addresses.isEmpty()) {
            return fail("The tunnel address is missing", "Your profile needs an “Address” line under [Interface] (for Proton it looks like 10.2.0.2/32). Download the configuration again.")
        }
        var hasIpv4Address = false
        var hasIpv6Address = false
        for (a in addresses) {
            when (cidrFamily(a)) {
                4 -> hasIpv4Address = true
                6 -> hasIpv6Address = true
                else -> return fail("The tunnel address is invalid", "“$a” in the “Address” line isn't a valid network address. Download the configuration again.")
            }
        }

        val dnsEntries = splitList(iface["dns"])
        val dnsServers = dnsEntries.filter { ipFamily(it) != 0 }
        val searchDomains = dnsEntries.filter { ipFamily(it) == 0 }
        for (d in searchDomains) {
            if (!HOSTNAME.matches(d)) {
                return fail("A DNS entry is invalid", "“$d” in the “DNS” line isn't a valid DNS server address. Download the configuration again.")
            }
        }
        if (dnsServers.isEmpty()) {
            return fail(
                "This profile doesn't set a DNS server",
                "Without a DNS server from your VPN provider, your phone could look up websites outside the VPN and reveal which sites you visit. Download a configuration that includes a “DNS = …” line (Proton's always do).",
            )
        }

        val mtu = single(iface, "mtu")
        if (mtu != null && (mtu.toIntOrNull() ?: -1) !in 576..65535) {
            return fail("The MTU setting is invalid", "“MTU = $mtu” isn't a usable value. Remove that line or download the configuration again.")
        }
        val listenPort = single(iface, "listenport")
        if (listenPort != null && (listenPort.toIntOrNull() ?: -1) !in 0..65535) {
            return fail("The ListenPort setting is invalid", "“ListenPort = $listenPort” isn't a valid port number. Remove that line or download the configuration again.")
        }

        // ---- [Peer] ----
        val publicKey = single(peer, "publickey")
            ?: return fail("The server's public key is missing", "Your profile needs a “PublicKey” line under [Peer]. Download the configuration again.")
        if (!isValidKey(publicKey)) {
            return fail("The server's public key is damaged", "The “PublicKey” under [Peer] isn't a valid WireGuard key. Download the configuration again.")
        }
        val presharedKey = single(peer, "presharedkey")
        if (presharedKey != null && !isValidKey(presharedKey)) {
            return fail("The preshared key is damaged", "The “PresharedKey” under [Peer] isn't a valid WireGuard key. Download the configuration again.")
        }

        val endpointRaw = single(peer, "endpoint")
            ?: return fail("The server address is missing", "Your profile needs an “Endpoint” line under [Peer] that says which server to connect to. Download the configuration again.")
        val endpoint = parseEndpoint(endpointRaw)
            ?: return fail("The server address is invalid", "“$endpointRaw” isn't a valid server address. It should look like name-or-IP:port, for example 1.2.3.4:51820.")

        val allowed = splitList(peer["allowedips"])
        for (a in allowed) {
            if (cidrFamily(a) == 0) {
                return fail("The AllowedIPs setting is invalid", "“$a” in “AllowedIPs” isn't a valid network range. Download the configuration again.")
            }
        }
        val routesAllV4 = allowed.any { it.replace(" ", "") == "0.0.0.0/0" }
        if (!routesAllV4) {
            notes += "This profile was set to send only some traffic through the VPN. AKAvpn sends all of it through the VPN."
        }
        if (!hasIpv6Address) {
            notes += "This server doesn't support IPv6, so IPv6 is blocked while you're connected. Websites will use IPv4 instead."
        }

        val keepalive = single(peer, "persistentkeepalive")
        val keepaliveValue = when {
            keepalive == null || keepalive.equals("off", ignoreCase = true) || keepalive == "0" -> KEEPALIVE_SECONDS
            else -> keepalive.toIntOrNull()?.takeIf { it in 1..65535 }
                ?: return fail("The PersistentKeepalive setting is invalid", "“PersistentKeepalive = $keepalive” should be a number of seconds, like 25.")
        }

        // ---- Build the hardened config ----
        val out = StringBuilder()
        out.append("[Interface]\n")
        out.append("PrivateKey = ").append(privateKey).append('\n')
        out.append("Address = ").append(addresses.joinToString(", ")).append('\n')
        out.append("DNS = ").append((dnsServers + searchDomains).joinToString(", ")).append('\n')
        if (mtu != null) out.append("MTU = ").append(mtu).append('\n')
        if (listenPort != null) out.append("ListenPort = ").append(listenPort).append('\n')
        out.append("\n[Peer]\n")
        out.append("PublicKey = ").append(publicKey).append('\n')
        if (presharedKey != null) out.append("PresharedKey = ").append(presharedKey).append('\n')
        // Route everything. With no IPv6 address, the ::/0 route makes IPv6 go into a
        // tunnel that can't carry it, so IPv6 is blocked instead of leaking outside.
        out.append("AllowedIPs = 0.0.0.0/0, ::/0\n")
        out.append("Endpoint = ").append(endpoint.display).append('\n')
        out.append("PersistentKeepalive = ").append(keepaliveValue).append('\n')

        return ImportResult.Valid(
            hardenedConfig = out.toString(),
            summary = ProfileSummary(
                endpointHost = endpoint.host,
                endpointPort = endpoint.port,
                ipv6Supported = hasIpv6Address,
                ipv4Supported = hasIpv4Address,
                dnsServers = dnsServers,
            ),
            notes = notes,
        )
    }

    // ---------------------------------------------------------------- helpers

    private fun fail(title: String, detail: String) = ImportResult.Invalid(ValidationProblem(title, detail))

    private fun unknownSetting(name: String, section: String, lineNo: Int) = fail(
        "Unknown setting “$name”",
        "Line $lineNo has a setting under $section that WireGuard doesn't recognise. The file may be meant for another app or have been edited. Download a fresh copy.",
    )

    private fun noteOnce(notes: MutableList<String>, note: String) {
        if (note !in notes) notes += note
    }

    private fun single(map: Map<String, List<String>>, key: String): String? =
        map[key]?.lastOrNull()?.takeIf { it.isNotEmpty() }

    private fun splitList(values: List<String>?): List<String> =
        values.orEmpty().flatMap { it.split(',') }.map { it.trim() }.filter { it.isNotEmpty() }

    private fun looksLikeOpenVpn(text: String): Boolean {
        val lower = text.lowercase()
        return lower.contains("<ca>") || Regex("(?m)^\\s*(client|dev tun|remote\\s+\\S+|proto (udp|tcp))\\s*").containsMatchIn(lower) &&
            !lower.contains("[interface]")
    }

    fun isValidKey(key: String): Boolean {
        if (key.length != 44 || !key.endsWith("=")) return false
        return try {
            Base64.getDecoder().decode(key).size == 32
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    /** Returns 4 or 6 for an IP literal, 0 otherwise. Never does a DNS lookup. */
    fun ipFamily(value: String): Int {
        val v = value.trim()
        if (IPV4.matches(v)) return 4
        if (v.count { it == ':' } >= 2 && IPV6_CHARS.matches(v)) {
            return try {
                // A string of only hex digits, colons and dots is parsed as a literal, never resolved.
                if (InetAddress.getByName(v) is Inet6Address) 6 else 0
            } catch (_: Exception) {
                0
            }
        }
        return 0
    }

    /** Returns 4 or 6 for a valid "address/prefix" (prefix optional), 0 otherwise. */
    fun cidrFamily(value: String): Int {
        val parts = value.trim().split('/')
        if (parts.size > 2) return 0
        val family = ipFamily(parts[0])
        if (family == 0) return 0
        if (parts.size == 2) {
            val prefix = parts[1].toIntOrNull() ?: return 0
            if (prefix < 0 || prefix > (if (family == 4) 32 else 128)) return 0
        }
        return family
    }

    data class Endpoint(val host: String, val port: Int, val display: String)

    fun parseEndpoint(raw: String): Endpoint? {
        val v = raw.trim()
        val host: String
        val portText: String
        if (v.startsWith("[")) {
            val close = v.indexOf(']')
            if (close < 0 || close + 1 >= v.length || v[close + 1] != ':') return null
            host = v.substring(1, close)
            portText = v.substring(close + 2)
            if (ipFamily(host) != 6) return null
        } else {
            val colon = v.lastIndexOf(':')
            if (colon <= 0) return null
            host = v.substring(0, colon)
            portText = v.substring(colon + 1)
            if (ipFamily(host) != 4 && !HOSTNAME.matches(host)) return null
        }
        val port = portText.toIntOrNull() ?: return null
        if (port !in 1..65535) return null
        return Endpoint(host, port, v)
    }
}

data class ValidationProblem(val title: String, val detail: String)

data class ProfileSummary(
    val endpointHost: String,
    val endpointPort: Int,
    val ipv6Supported: Boolean,
    val ipv4Supported: Boolean,
    val dnsServers: List<String>,
)

sealed interface ImportResult {
    data class Valid(val hardenedConfig: String, val summary: ProfileSummary, val notes: List<String>) : ImportResult
    data class Invalid(val problem: ValidationProblem) : ImportResult
}
