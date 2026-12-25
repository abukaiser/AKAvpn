package com.akavpn.app.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigTweaksTest {

    private val config = """
        [Interface]
        PrivateKey = aaaa
        Address = 10.2.0.2/32
        DNS = 10.2.0.1

        [Peer]
        PublicKey = bbbb
        AllowedIPs = 0.0.0.0/0, ::/0
        Endpoint = 1.2.3.4:51820
        PersistentKeepalive = 25

    """.trimIndent()

    @Test
    fun onlyChosenAppsReplaceTheBypassList() {
        val out = ConfigTweaks.apply(config, emptyList(), setOf("com.a.bank"), "com.akavpn.app", setOf("org.b.browser", "com.akavpn.app", "bad name"))
        assertTrue(out.contains("IncludedApplications = org.b.browser\n"))
        assertFalse(out.contains("ExcludedApplications"))
        // Nothing usable chosen: every app uses the VPN.
        assertSame(config, ConfigTweaks.apply(config, emptyList(), emptySet(), "com.akavpn.app", setOf("com.akavpn.app")))
    }

    @Test
    fun noSettingsLeavesConfigUntouched() {
        assertSame(config, ConfigTweaks.apply(config, emptyList(), emptySet()))
    }

    @Test
    fun replacesDnsOnly() {
        val out = ConfigTweaks.apply(config, listOf("1.1.1.1", "1.0.0.1"), emptySet())
        assertTrue(out.contains("DNS = 1.1.1.1, 1.0.0.1\n"))
        assertFalse(out.contains("10.2.0.1"))
        assertTrue("routes stay full-tunnel", out.contains("AllowedIPs = 0.0.0.0/0, ::/0"))
        assertTrue(out.endsWith("\n"))
    }

    @Test
    fun addsExcludedAppsInsideInterfaceSection() {
        val out = ConfigTweaks.apply(config, emptyList(), setOf("org.example.bank", "com.example.tv"), ownPackage = "com.akavpn.app")
        val lines = out.lines()
        val excluded = lines.indexOf("ExcludedApplications = com.example.tv, org.example.bank")
        assertTrue(excluded > lines.indexOf("[Interface]"))
        assertTrue(excluded < lines.indexOf("[Peer]"))
        assertEquals("added right after the last interface setting", lines.indexOf("DNS = 10.2.0.1") + 1, excluded)
    }

    @Test
    fun ignoresInvalidPackagesAndOwnApp() {
        val out = ConfigTweaks.apply(config, emptyList(), setOf("bad name", "com.akavpn.app", "x"), ownPackage = "com.akavpn.app")
        assertSame(config, out)
    }

    @Test
    fun parsesWithOfficialWireGuardParser() {
        val out = ConfigTweaks.apply(
            ProfileValidatorTestConfigs.VALID_HARDENED, listOf("9.9.9.9"), setOf("com.example.tv"),
        )
        val parsed = com.wireguard.config.Config.parse(out.byteInputStream())
        assertEquals(setOf("com.example.tv"), parsed.`interface`.excludedApplications)
        assertEquals("9.9.9.9", parsed.`interface`.dnsServers.single().hostAddress)
    }
}

/** A real-looking config as produced by [ProfileValidator]. */
internal object ProfileValidatorTestConfigs {
    val VALID_HARDENED: String
        get() {
            val key = "yAnz5TF+lXXJte14tji3zlMNq+hd2rYUIgJBgB3fBmk="
            val peer = "xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg="
            val result = ProfileValidator.validate(
                "[Interface]\nPrivateKey = $key\nAddress = 10.2.0.2/32\nDNS = 10.2.0.1\n\n[Peer]\nPublicKey = $peer\nAllowedIPs = 0.0.0.0/0\nEndpoint = 1.2.3.4:51820\n",
            )
            return (result as ImportResult.Valid).hardenedConfig
        }
}
