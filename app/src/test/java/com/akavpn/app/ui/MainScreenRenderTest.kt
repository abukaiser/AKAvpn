package com.akavpn.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.akavpn.app.AkaVpnApp
import com.akavpn.app.R
import com.akavpn.app.vpn.Phase
import com.akavpn.app.vpn.VpnUiState
import com.google.android.material.bottomnavigation.BottomNavigationView
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Launches the real main screen in every state (no phone needed), checks the right parts are
 * shown, and saves a picture of each state to app/build/screenshots/ for design review.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class MainScreenRenderTest {

    private val app get() = ApplicationProvider.getApplicationContext<AkaVpnApp>()

    @Before
    fun clear() {
        app.getSharedPreferences("profiles", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun seedProfiles() {
        val list = JSONArray()
            .put(JSONObject().put("id", "a").put("name", "wg-NL-FREE-12").put("server", "nl-free-12.protonvpn.net").put("ipv6", false).put("importedAt", 1L))
            .put(JSONObject().put("id", "b").put("name", "wg-JP-FREE-3").put("server", "185.159.156.20").put("ipv6", false).put("importedAt", 2L))
            .put(JSONObject().put("id", "c").put("name", "wg-US-FREE-41").put("server", "us-free-41.protonvpn.net").put("ipv6", true).put("importedAt", 3L))
        app.getSharedPreferences("profiles", Context.MODE_PRIVATE).edit()
            .putString("list", list.toString()).putString("selected", "a").commit()
    }

    private fun settle() {
        repeat(20) {
            Thread.sleep(15)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun snap(activity: MainActivity, name: String) {
        settle()
        val root = activity.window.decorView
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun launch(): MainActivity = Robolectric.buildActivity(MainActivity::class.java).setup().get().also { settle() }

    private fun visible(a: MainActivity, id: Int) = a.findViewById<View>(id).visibility == View.VISIBLE

    @Test
    fun firstLaunchShowsImportButton() {
        app.vpn.showStateForPreview(VpnUiState())
        val a = launch()
        assertEquals(true, visible(a, R.id.welcomeCard))
        assertEquals(false, visible(a, R.id.heroCard))
        snap(a, "1_welcome")
    }

    @Test
    fun allConnectionStatesRender() {
        seedProfiles()
        app.vpn.showStateForPreview(VpnUiState())
        val a = launch()
        assertEquals(true, visible(a, R.id.heroCard))
        assertEquals(false, visible(a, R.id.welcomeCard))
        snap(a, "2_disconnected")

        app.vpn.showStateForPreview(VpnUiState(phase = Phase.CONNECTING, profileId = "a", waitingSeconds = 4))
        snap(a, "3_connecting")

        app.vpn.showStateForPreview(
            VpnUiState(
                phase = Phase.CONNECTED, profileId = "a",
                lastHandshakeEpochMillis = System.currentTimeMillis() - 12_000,
                rxBytes = 48_300_000, txBytes = 3_100_000,
            ),
        )
        assertEquals(true, visible(a, R.id.sessionCard))
        snap(a, "4_connected")

        app.vpn.showStateForPreview(
            VpnUiState(error = "The server didn't respond within 20 seconds, so the VPN was turned off.\n\nCommon causes:\n• Your Wi-Fi or mobile network blocks VPNs. Try the other one."),
        )
        assertEquals(true, visible(a, R.id.errorCard))
        snap(a, "5_error")
    }

    @Test
    fun otherTabsRender() {
        seedProfiles()
        app.vpn.showStateForPreview(VpnUiState())
        val a = launch()
        val nav = a.findViewById<BottomNavigationView>(R.id.bottomNav)
        nav.selectedItemId = R.id.nav_profiles
        assertEquals(3, a.findViewById<android.view.ViewGroup>(R.id.profileList).childCount)
        snap(a, "6_profiles")
        nav.selectedItemId = R.id.nav_help
        assertEquals(true, visible(a, R.id.pageHelp))
        snap(a, "7_help")
    }
}
