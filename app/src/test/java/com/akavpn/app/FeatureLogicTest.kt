package com.akavpn.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import com.akavpn.app.config.CountryFlag
import com.akavpn.app.config.ImportResult
import com.akavpn.app.config.ProfileValidator
import com.akavpn.app.data.DayUsage
import com.akavpn.app.data.UsageStore
import com.akavpn.app.system.Ping
import com.akavpn.app.system.WifiAutoConnect
import com.akavpn.app.system.localized
import com.akavpn.app.ui.AppLock
import com.akavpn.app.vpn.VpnUiState
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowVpnService
import java.time.LocalDate

/** The rules behind the 1.2 features. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FeatureLogicTest {

    private val app get() = ApplicationProvider.getApplicationContext<AkaVpnApp>()

    @Before
    fun clear() {
        for (name in listOf("settings", "usage", "profiles")) app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun flagsComeFromTheNameThenTheServer() {
        assertEquals("NL", CountryFlag.code("wg-NL-FREE-12", "1.2.3.4"))
        assertEquals("US", CountryFlag.code("phone", "us-free-41.protonvpn.net"))
        assertEquals("JP", CountryFlag.code("My JP server", "nl-free-1.protonvpn.net"))
        assertNull(CountryFlag.code("no idea what is in here", "vpn.example.com"))
        assertNull(CountryFlag.code("phone", "185.159.156.20"))
        assertEquals("\uD83C\uDDEC\uD83C\uDDE7", CountryFlag.of("UK London", "1.2.3.4"))
        assertEquals("phone", CountryFlag.label("phone", "1.2.3.4"))
    }

    @Test
    fun pingOutput() {
        assertEquals(23, Ping.parse("3 packets transmitted, 3 received\nrtt min/avg/max/mdev = 21.1/23.4/27.0/2.1 ms"))
        assertEquals(20, Ping.parse("64 bytes from 1.2.3.4: icmp_seq=1 ttl=55 time=19.6 ms"))
        assertEquals(1, Ping.parse("rtt min/avg/max/mdev = 0.1/0.2/0.3/0.0 ms"))
        assertNull(Ping.parse("3 packets transmitted, 0 received, 100% packet loss"))
        assertNull(Ping.parse("ping: unknown host"))
    }

    @Test
    fun onlyTrustedWifiIsLeftAlone() {
        assertFalse(WifiAutoConnect.shouldProtect("Home", setOf("Home")))
        assertTrue(WifiAutoConnect.shouldProtect("Cafe", setOf("Home")))
        assertTrue(WifiAutoConnect.shouldProtect(null, setOf("Home")))
        assertEquals("Home", WifiAutoConnect.cleanSsid("\"Home\""))
        assertNull(WifiAutoConnect.cleanSsid("<unknown ssid>"))
        assertNull(WifiAutoConnect.cleanSsid(null))
    }

    private fun joinWifi(id: Int) {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val shadow = shadowOf(cm)
        shadow.clearAllNetworks()
        if (id == 0) return
        val network = ShadowNetwork.newInstance(id)
        shadow.addNetwork(network, null)
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        shadow.setNetworkCapabilities(network, caps)
    }

    @Test
    fun eachWifiNetworkConnectsOnlyOnce() {
        ShadowVpnService.setPrepareResult(null)
        app.getSharedPreferences("profiles", Context.MODE_PRIVATE).edit().putString("selected", "a")
            .putString("list", """[{"id":"a","name":"a","server":"192.0.2.1","ipv6":false,"importedAt":1}]""").commit()
        fun off() = app.vpn.showStateForPreview(VpnUiState())
        off()
        joinWifi(5)
        assertFalse("switched off in Settings", WifiAutoConnect.onWifi(app))
        app.settings.wifiAutoConnect = true
        assertTrue(WifiAutoConnect.onWifi(app))
        app.vpn.disconnect()
        off()
        // Turned off by hand on this Wi-Fi: stays off, however often Android reports it.
        assertFalse(WifiAutoConnect.onWifi(app))
        joinWifi(6)
        app.vpn.showStateForPreview(VpnUiState(pausedUntilEpochMillis = 5))
        assertFalse("paused", WifiAutoConnect.onWifi(app))
        off()
        joinWifi(0)
        assertFalse("no Wi-Fi", WifiAutoConnect.onWifi(app))
        joinWifi(7)
        WifiAutoConnect.ignoreCurrent(app)
        assertFalse("already on it when switched on", WifiAutoConnect.onWifi(app))
        joinWifi(8)
        assertTrue(WifiAutoConnect.onWifi(app))
        app.vpn.disconnect()
    }

    /** What the scanner reads from a WireGuard QR code is imported like a file. */
    @Test
    fun qrCodeOfAProfileCanBeImported() {
        val config = "[Interface]\nPrivateKey = AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAEA=\nAddress = 10.2.0.2/32\nDNS = 10.2.0.1\n\n" +
            "[Peer]\nPublicKey = AQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAEA=\nAllowedIPs = 0.0.0.0/0\nEndpoint = 192.0.2.1:51820\n"
        val m = QRCodeWriter().encode(config, BarcodeFormat.QR_CODE, 400, 400)
        val pixels = IntArray(400 * 400) { if (m.get(it % 400, it / 400)) 0xFF000000.toInt() else -1 }
        val text = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(400, 400, pixels)))).text
        assertEquals(config, text)
        assertTrue(ProfileValidator.validate(text).toString(), ProfileValidator.validate(text) is ImportResult.Valid)
    }

    @Test
    fun usageIsKeptPerDayAndOldDaysAreErased() {
        var day = LocalDate.of(2026, 1, 1)
        val u = UsageStore(app) { day }
        u.add(100, 10)
        u.flush()
        u.add(50, 5)
        day = day.plusDays(1)
        u.add(7, 3)
        assertEquals(listOf(DayUsage(LocalDate.of(2026, 1, 1), 150, 15), DayUsage(day, 7, 3)), u.last(2))
        day = day.plusDays(UsageStore.KEEP_DAYS.toLong())
        u.add(1, 1)
        u.flush()
        assertEquals(2, app.getSharedPreferences("usage", Context.MODE_PRIVATE).all.size)
        u.clear()
        assertEquals(0L, u.last(30).sumOf { it.total })
    }

    @Test
    fun renameKeepsNamesUnique() {
        val list = JSONArray()
        for (id in listOf("a", "b")) list.put(JSONObject().put("id", id).put("name", id).put("server", "1.2.3.4").put("ipv6", false).put("importedAt", 1L))
        app.getSharedPreferences("profiles", Context.MODE_PRIVATE).edit().putString("list", list.toString()).commit()
        app.store.rename("a", " b ")
        assertEquals(listOf("b (2)", "b"), app.store.list().map { it.name })
        app.store.rename("b", "b")
        assertEquals("b", app.store.get("b")!!.name)
    }

    @Test
    fun appLocksAfterItWasLeftForAWhile() {
        var now = 1_000L
        val lock = AppLock(app.settings) { now }
        lock.onVisible()
        assertFalse(lock.isLocked)
        app.settings.appLock = true
        assertTrue(lock.isLocked)
        lock.unlock()
        // Another screen of the app opens before this one is hidden.
        lock.onVisible()
        lock.onHidden()
        now += 60_000
        assertFalse(lock.isLocked)
        // Out and back quickly, for example to pick a file.
        lock.onHidden()
        now += 10_000
        lock.onVisible()
        assertFalse(lock.isLocked)
        lock.onHidden()
        now += AppLock.GRACE_MS + 1
        lock.onVisible()
        assertTrue(lock.isLocked)
    }

    @Test
    fun chosenLanguageIsUsedOutsideTheScreens() {
        assertEquals("Protected", app.localized().getString(R.string.tile_on))
        app.settings.language = "bn"
        assertEquals("সুরক্ষিত", app.localized().getString(R.string.tile_on))
    }
}
