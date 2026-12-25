package com.akavpn.app.vpn

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import com.akavpn.app.AkaVpnApp
import com.wireguard.android.backend.Backend
import com.wireguard.android.backend.BackendException
import com.wireguard.android.backend.Statistics
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.util.Collections

/** Connecting, cancelling and Always-on, with a fake WireGuard backend. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class VpnControllerTest {

    private val app get() = ApplicationProvider.getApplicationContext<AkaVpnApp>()

    private val config = """
        [Interface]
        PrivateKey = AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAEA=
        Address = 10.2.0.2/32
        DNS = 10.2.0.1

        [Peer]
        PublicKey = AQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAEA=
        AllowedIPs = 0.0.0.0/0, ::/0
        Endpoint = 192.0.2.1:51820
    """.trimIndent()

    private class FakeBackend(val onUp: (Int) -> Unit = {}) : Backend {
        val ups: MutableList<Config> = Collections.synchronizedList(mutableListOf())
        @Volatile var attempts = 0
        @Volatile var running: Tunnel? = null

        override fun getRunningTunnelNames(): Set<String> = setOfNotNull(running?.name)
        override fun getState(tunnel: Tunnel) = if (running === tunnel) Tunnel.State.UP else Tunnel.State.DOWN
        override fun getStatistics(tunnel: Tunnel): Statistics = throw IllegalStateException("no reply yet")
        override fun getVersion() = "fake"
        override fun isAlwaysOn() = false
        override fun isLockdownEnabled() = false
        override fun setState(tunnel: Tunnel, state: Tunnel.State, config: Config?): Tunnel.State {
            if (state == Tunnel.State.UP) {
                onUp(++attempts)
                ups += config!!
                running = tunnel
            } else if (running != null) {
                running = null
                tunnel.onStateChange(Tunnel.State.DOWN)
            }
            return state
        }
    }

    @Before
    fun start() {
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        // The phone has been on for a while: no waiting for a previous tunnel to close.
        ShadowSystemClock.advanceBy(Duration.ofMinutes(1))
    }

    private fun controller(b: Backend) = VpnController(app, app.store, app.settings, loadConfig = { config }, retryMs = 20, createBackend = { b })

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (!check()) {
            assertTrue("timed out: $what", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    @Test
    fun uninstalledSplitTunnelAppsAreLeftOut() {
        shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = "com.example.bank"
            applicationInfo = ApplicationInfo().apply { packageName = "com.example.bank" }
        })
        app.settings.excludedApps = setOf("com.example.bank", "com.example.uninstalled")
        val b = FakeBackend()
        val vpn = controller(b)
        vpn.connect("a")
        waitFor("tunnel") { b.ups.size == 1 }
        assertEquals(setOf("com.example.bank"), b.ups[0].`interface`.excludedApplications)
        vpn.disconnect()
        waitFor("off") { vpn.state.value.phase == Phase.DISCONNECTED }
    }

    @Test
    fun alwaysOnKeepsTryingWithoutANetworkAndWithoutAReply() {
        val b = FakeBackend { attempt -> if (attempt <= 3) throw BackendException(BackendException.Reason.DNS_RESOLUTION_FAILURE, "host") }
        val vpn = controller(b)
        vpn.connect("a", keepTrying = true)
        assertTrue(vpn.state.value.starting)
        waitFor("fourth attempt") { b.ups.size == 1 }
        assertEquals(4, b.attempts)
        waitFor("waiting for the server") { !vpn.state.value.starting }
        // Long after an ordinary connection would have been turned off.
        ShadowSystemClock.advanceBy(Duration.ofSeconds(60))
        waitFor("still waiting") { vpn.state.value.waitingSeconds >= 60 }
        assertEquals(Phase.CONNECTING, vpn.state.value.phase)
        assertNotNull(b.running)
        vpn.disconnect()
        waitFor("off") { vpn.state.value == VpnUiState() }
        assertNull(b.running)
    }

    @Test
    fun ordinaryConnectionReportsTheProblem() {
        val vpn = controller(FakeBackend { throw BackendException(BackendException.Reason.DNS_RESOLUTION_FAILURE, "host") })
        vpn.connect("a")
        waitFor("error") { vpn.state.value.error != null }
        assertEquals(Phase.DISCONNECTED, vpn.state.value.phase)
        assertTrue(vpn.state.value.error!!.contains("address"))
    }

    @Test
    fun silentServerTimesOut() {
        val b = FakeBackend()
        val vpn = controller(b)
        vpn.connect("a")
        waitFor("tunnel") { !vpn.state.value.starting }
        ShadowSystemClock.advanceBy(Duration.ofSeconds(21))
        waitFor("error") { vpn.state.value.error != null }
        assertNull(b.running)
    }

    @Test
    fun cancelDoesNotWaitForASlowLookup() {
        val b = FakeBackend { Thread.sleep(60_000) }
        val vpn = controller(b)
        vpn.connect("a")
        waitFor("lookup") { b.attempts == 1 }
        vpn.disconnect()
        waitFor("off") { vpn.state.value.phase == Phase.DISCONNECTED }
        assertNull(vpn.state.value.error)
    }

    /** Used to end as "The VPN couldn't start: … was cancelled" while the new server was connecting. */
    @Test
    fun switchingServersQuicklyShowsNoError() {
        val b = FakeBackend()
        val vpn = controller(b)
        vpn.connect("a")
        waitFor("tunnel") { b.ups.size == 1 }
        val seen = Collections.synchronizedList(mutableListOf<VpnUiState>())
        vpn.connect("b") // waits for Android to release the first tunnel
        waitFor("first closed") { b.running == null }
        Thread.sleep(50)
        vpn.connect("c")
        repeat(100) { seen += vpn.state.value; Thread.sleep(5) }
        assertTrue(seen.toString(), seen.all { it.error == null && it.phase == Phase.CONNECTING && it.profileId == "c" })
        vpn.disconnect()
        waitFor("off") { vpn.state.value == VpnUiState() }
    }
}
