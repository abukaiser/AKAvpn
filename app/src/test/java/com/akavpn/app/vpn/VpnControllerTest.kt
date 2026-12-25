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

    private class FakeStats(val rx: Long, val tx: Long)

    private class FakeBackend(val onUp: (Int) -> Unit = {}) : Backend {
        val ups: MutableList<Config> = Collections.synchronizedList(mutableListOf())
        @Volatile var attempts = 0
        @Volatile var running: Tunnel? = null

        override fun getRunningTunnelNames(): Set<String> = setOfNotNull(running?.name)
        override fun getState(tunnel: Tunnel) = if (running === tunnel) Tunnel.State.UP else Tunnel.State.DOWN
        /** What the server's reply looks like; null: no reply yet. */
        @Volatile var stats: FakeStats? = null
        @Volatile var alwaysOn = false
        @Volatile var lockdown = false

        override fun getStatistics(tunnel: Tunnel): Statistics {
            val s = stats ?: throw IllegalStateException("no reply yet")
            // Statistics can only be filled by the library itself.
            val result = Statistics::class.java.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
            Statistics::class.java.declaredMethods.first { it.name == "add" }.apply { isAccessible = true }
                .invoke(result, ups.last().peers.single().publicKey, s.rx, s.tx, System.currentTimeMillis())
            return result
        }
        override fun getVersion() = "fake"
        override fun isAlwaysOn() = alwaysOn
        override fun isLockdownEnabled() = lockdown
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
    fun onlyChosenAppsUseTheVpn() {
        shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = "com.example.browser"
            applicationInfo = ApplicationInfo().apply { packageName = "com.example.browser" }
        })
        app.settings.splitMode = com.akavpn.app.data.SplitMode.ONLY
        app.settings.onlyApps = setOf("com.example.browser", "com.example.uninstalled")
        app.settings.excludedApps = setOf("com.example.browser")
        val b = FakeBackend()
        val vpn = controller(b)
        vpn.connect("a")
        waitFor("tunnel") { b.ups.size == 1 }
        assertEquals(setOf("com.example.browser"), b.ups[0].`interface`.includedApplications)
        assertEquals(emptySet<String>(), b.ups[0].`interface`.excludedApplications)
        vpn.disconnect()
        waitFor("off") { vpn.state.value.phase == Phase.DISCONNECTED }
    }

    @Test
    fun countsDataAndShowsTheKillSwitch() {
        app.getSharedPreferences("usage", Context.MODE_PRIVATE).edit().clear().commit()
        val b = FakeBackend().apply { stats = FakeStats(1_000, 200); alwaysOn = true }
        val vpn = controller(b)
        vpn.connect("a")
        waitFor("connected") { vpn.state.value.phase == Phase.CONNECTED }
        assertEquals(KillSwitch.ALWAYS_ON_ONLY, vpn.state.value.killSwitch)
        b.stats = FakeStats(5_000, 300)
        b.lockdown = true
        waitFor("second reading") { vpn.state.value.rxBytes == 5_000L }
        waitFor("kill switch") { vpn.state.value.killSwitch == KillSwitch.ON }
        assertTrue(vpn.speeds.value.size >= 2)
        vpn.disconnect()
        waitFor("off") { vpn.state.value == VpnUiState() }
        // Totals, not the sum of every reading.
        val today = com.akavpn.app.data.UsageStore(app).last(1).single()
        assertEquals(5_000L, today.rx)
        assertEquals(300L, today.tx)
    }

    @Test
    fun pauseTurnsTheVpnOffAndResumeTurnsItOnAgain() {
        app.getSharedPreferences("profiles", Context.MODE_PRIVATE).edit().putString("selected", "a")
            .putString("list", """[{"id":"a","name":"a","server":"192.0.2.1","ipv6":false,"importedAt":1}]""").commit()
        org.robolectric.shadows.ShadowVpnService.setPrepareResult(null) // Permission already given.
        val alarms = shadowOf(app.getSystemService(android.app.AlarmManager::class.java))
        val b = FakeBackend()
        val vpn = controller(b)
        assertEquals(false, vpn.resume())
        vpn.connect("a")
        waitFor("tunnel") { b.ups.size == 1 }
        vpn.pause(5)
        waitFor("paused") { vpn.state.value.phase == Phase.DISCONNECTED && vpn.state.value.pausedUntilEpochMillis > 0 }
        assertNull(b.running)
        assertEquals(1, alarms.scheduledAlarms.size)
        // The app was closed meanwhile: still known to be paused.
        assertTrue(controller(b).state.value.pausedUntilEpochMillis > 0)
        vpn.resumeIfDue()
        assertEquals("not due yet", 1, b.ups.size)
        ShadowSystemClock.advanceBy(Duration.ofMinutes(1))
        assertEquals(true, vpn.resume())
        waitFor("tunnel again") { b.ups.size == 2 }
        assertEquals(0L, app.settings.pausedUntil)
        assertEquals(0, alarms.scheduledAlarms.size)

        // "Stay disconnected" ends the pause for good.
        vpn.pause(5)
        waitFor("paused again") { vpn.state.value.phase == Phase.DISCONNECTED }
        vpn.disconnect()
        waitFor("off") { vpn.state.value == VpnUiState() }
        assertEquals(false, vpn.resume())
        assertEquals(0, alarms.scheduledAlarms.size)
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
