package com.akavpn.app.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileValidatorTest {

    // Random test keys. Not real credentials.
    private val priv = "GArf25UrA+jrWn9NUIWBGNH1F5mS1raxTRbUW8GcdmA="
    private val pub = "D+VbRRWxe69PQbsT7DBx7RW/XjBZcNkw3wwlccbuFjQ="

    /** Shaped like a Proton VPN Free WireGuard download. */
    private val proton = """
        [Interface]
        # Key for phone
        # Bouncing = 1
        # NetShield = 0
        # Moderate NAT = off
        # NAT-PMP (Port Forwarding) = off
        # VPN Accelerator = on
        PrivateKey = $priv
        Address = 10.2.0.2/32
        DNS = 10.2.0.1

        [Peer]
        # NL-FREE#1
        PublicKey = $pub
        AllowedIPs = 0.0.0.0/0
        Endpoint = 185.107.56.1:51820
    """.trimIndent()

    private fun valid(text: String): ImportResult.Valid {
        val r = ProfileValidator.validate(text)
        assertTrue("expected valid but got $r", r is ImportResult.Valid)
        return r as ImportResult.Valid
    }

    private fun invalidTitle(text: String): String {
        val r = ProfileValidator.validate(text)
        assertTrue("expected invalid but got $r", r is ImportResult.Invalid)
        return (r as ImportResult.Invalid).problem.title
    }

    @Test fun acceptsProtonStyleProfile() {
        val r = valid(proton)
        assertEquals("185.107.56.1", r.summary.endpointHost)
        assertEquals(51820, r.summary.endpointPort)
        assertEquals(listOf("10.2.0.1"), r.summary.dnsServers)
        assertFalse(r.summary.ipv6Supported)
    }

    @Test fun hardenedConfigRoutesEverythingAndBlocksIpv6() {
        val cfg = valid(proton).hardenedConfig
        assertTrue(cfg.contains("AllowedIPs = 0.0.0.0/0, ::/0"))
        assertTrue(cfg.contains("DNS = 10.2.0.1"))
        assertTrue(cfg.contains("PersistentKeepalive = 25"))
        assertTrue(cfg.contains("PrivateKey = $priv"))
        assertFalse("comments must be dropped", cfg.contains("#"))
    }

    @Test fun notesIpv6BlockedWhenServerIsIpv4Only() {
        assertTrue(valid(proton).notes.any { it.contains("IPv6 is blocked") })
    }

    @Test fun ipv6CapableProfileIsReported() {
        val r = valid(proton.replace("Address = 10.2.0.2/32", "Address = 10.2.0.2/32, 2a07:b944::2:2/128"))
        assertTrue(r.summary.ipv6Supported)
        assertFalse(r.notes.any { it.contains("IPv6 is blocked") })
    }

    @Test fun splitTunnelIsForcedToFullTunnel() {
        val r = valid(proton.replace("AllowedIPs = 0.0.0.0/0", "AllowedIPs = 10.0.0.0/8"))
        assertTrue(r.hardenedConfig.contains("AllowedIPs = 0.0.0.0/0, ::/0"))
        assertTrue(r.notes.any { it.contains("only some traffic") })
    }

    @Test fun keepsExistingKeepalive() {
        val r = valid(proton.replace("Endpoint = 185.107.56.1:51820", "Endpoint = 185.107.56.1:51820\nPersistentKeepalive = 15"))
        assertTrue(r.hardenedConfig.contains("PersistentKeepalive = 15"))
    }

    @Test fun acceptsWindowsLineEndingsAndBom() {
        valid("﻿" + proton.replace("\n", "\r\n"))
    }

    @Test fun acceptsHostnameAndIpv6Endpoints() {
        assertEquals("nl-free-01.protonvpn.net", valid(proton.replace("185.107.56.1:51820", "nl-free-01.protonvpn.net:51820")).summary.endpointHost)
        assertEquals("2001:db8::1", valid(proton.replace("185.107.56.1:51820", "[2001:db8::1]:51820")).summary.endpointHost)
    }

    @Test fun stripsDesktopOnlyAndAppSplitSettings() {
        val r = valid(proton.replace("DNS = 10.2.0.1", "DNS = 10.2.0.1\nPostUp = iptables -A x\nTable = off\nExcludedApplications = com.example"))
        assertFalse(r.hardenedConfig.contains("PostUp"))
        assertFalse(r.hardenedConfig.contains("ExcludedApplications"))
        assertEquals(2, r.notes.count { it.startsWith("Removed") })
    }

    @Test fun rejectsEmptyAndBinaryFiles() {
        assertEquals("This file is empty", (ProfileValidator.validate(ByteArray(0)) as ImportResult.Invalid).problem.title)
        val binary = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0, 0, 0)
        assertEquals("This isn't a text file", (ProfileValidator.validate(binary) as ImportResult.Invalid).problem.title)
        val huge = ByteArray(ProfileValidator.MAX_FILE_BYTES + 1) { 'a'.code.toByte() }
        assertEquals("This file is too big", (ProfileValidator.validate(huge) as ImportResult.Invalid).problem.title)
    }

    @Test fun rejectsOpenVpnFiles() {
        assertEquals("This is an OpenVPN file, not WireGuard", invalidTitle("client\ndev tun\nproto udp\nremote 1.2.3.4 1194\n<ca>\nxyz\n</ca>"))
    }

    @Test fun rejectsMissingOrBadPrivateKey() {
        assertEquals("The private key is missing", invalidTitle(proton.replace("PrivateKey = $priv\n", "")))
        assertEquals("The private key is damaged", invalidTitle(proton.replace(priv, "notakey=")))
    }

    @Test fun rejectsMissingDns() {
        assertEquals("This profile doesn't set a DNS server", invalidTitle(proton.replace("DNS = 10.2.0.1\n", "")))
    }

    @Test fun rejectsBadOrMissingEndpoint() {
        assertEquals("The server address is missing", invalidTitle(proton.replace("Endpoint = 185.107.56.1:51820", "")))
        assertEquals("The server address is invalid", invalidTitle(proton.replace("185.107.56.1:51820", "185.107.56.1")))
        assertEquals("The server address is invalid", invalidTitle(proton.replace("185.107.56.1:51820", "185.107.56.1:70000")))
    }

    @Test fun rejectsBadPublicKeyAndAddress() {
        assertEquals("The server's public key is damaged", invalidTitle(proton.replace(pub, "AAAA")))
        assertEquals("The tunnel address is invalid", invalidTitle(proton.replace("10.2.0.2/32", "10.2.0.300/32")))
        assertEquals("The tunnel address is invalid", invalidTitle(proton.replace("10.2.0.2/32", "10.2.0.2/33")))
    }

    @Test fun rejectsStructuralProblems() {
        assertEquals("No VPN server in this file", invalidTitle(proton.substringBefore("[Peer]")))
        assertEquals("This file lists several servers", invalidTitle(proton + "\n\n[Peer]\nPublicKey = $pub\nEndpoint = 1.2.3.4:51820\nAllowedIPs = 0.0.0.0/0\n"))
        assertEquals("This doesn't look like a WireGuard profile", invalidTitle("hello = world"))
        assertTrue(invalidTitle(proton.replace("[Peer]", "[Server]")).startsWith("Unknown section"))
        assertTrue(invalidTitle(proton.replace("DNS = 10.2.0.1", "DNS = 10.2.0.1\nFoo = bar")).startsWith("Unknown setting"))
        assertTrue(invalidTitle(proton.replace("DNS = 10.2.0.1", "DNS = 10.2.0.1\njust some text")).startsWith("Line"))
    }

    @Test fun rejectsAmneziaProfiles() {
        assertEquals("This profile is for AmneziaWG", invalidTitle(proton.replace("DNS = 10.2.0.1", "DNS = 10.2.0.1\nJc = 4")))
    }

    @Test fun keyValidation() {
        assertTrue(ProfileValidator.isValidKey(priv))
        assertFalse(ProfileValidator.isValidKey(priv.dropLast(2) + "!="))
        assertFalse(ProfileValidator.isValidKey(""))
    }
}
