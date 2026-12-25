package com.akavpn.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.akavpn.app.AkaVpnApp
import com.akavpn.app.R
import com.akavpn.app.update.AppUpdater
import com.akavpn.app.vpn.KillSwitch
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
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        // Keeps the automatic update check offline.
        app.getSharedPreferences("updates", Context.MODE_PRIVATE).edit().putLong(AppUpdater.KEY_LAST_AUTO_CHECK, System.currentTimeMillis()).commit()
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

    private fun snap(activity: android.app.Activity, name: String) {
        settle()
        snapView(activity.window.decorView, name)
    }

    private fun snapView(root: View, name: String) {
        if (root.width == 0) {
            root.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        }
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
                connectedSinceEpochMillis = System.currentTimeMillis() - 761_000,
            ),
        )
        assertEquals(true, visible(a, R.id.timerText))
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

    @Test
    fun overflowMenuShowsVpnActions() {
        seedProfiles()
        app.vpn.showStateForPreview(VpnUiState())
        val a = launch()
        val popup = a.openOverflow()
        settle()
        val list = (popup.contentView as android.view.ViewGroup).getChildAt(0) as android.view.ViewGroup
        val titles = (0 until list.childCount).mapNotNull { list.getChildAt(it).findViewById<android.widget.TextView>(R.id.menuTitle)?.text?.toString() }
        assertEquals(
            listOf("Settings", "Servers & profiles", "Import from file", "Paste from clipboard", "Scan QR code", "Split tunneling", "Kill switch", "DNS", "Data usage", "Leak test", "Help & guides", "About AKAvpn"),
            titles,
        )
        snapView(popup.contentView, "8_menu")
        popup.dismiss()
    }

    @Test
    fun settingsRenderInEveryStyle() {
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        settle()
        val content = a.findViewById<android.view.ViewGroup>(R.id.settingsContent)
        assertEquals(true, content.childCount > 8)
        snap(a, "9_settings")
        val scroll = a.findViewById<androidx.core.widget.NestedScrollView>(R.id.settingsScroll)
        scroll.scrollTo(0, 2200)
        snap(a, "10_settings_more")

        app.settings.surface = com.akavpn.app.data.SurfaceStyle.GLASS
        app.settings.accent = com.akavpn.app.data.Accent.BLUE
        val b = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        snap(b, "11_settings_glass_blue")
    }

    @Test
    fun splitTunnelScreenRenders() {
        for (name in listOf("com.example.bank", "com.example.tv")) {
            shadowOf(app.packageManager).installPackage(android.content.pm.PackageInfo().apply {
                packageName = name
                applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = name }
            })
        }
        app.settings.excludedApps = setOf("com.example.bank", "com.example.tv", "com.example.uninstalled")
        val a = Robolectric.buildActivity(SplitTunnelActivity::class.java).setup().get()
        settle()
        assertEquals("2 apps bypass the VPN", a.findViewById<android.widget.TextView>(R.id.splitSummary).text.toString())
        snap(a, "12_split")
    }

    private fun switchOf(a: SettingsActivity, title: String): com.google.android.material.materialswitch.MaterialSwitch {
        fun find(v: View): View? {
            if (v.id == R.id.settingRow && v.findViewById<android.widget.TextView>(R.id.settingTitle).text == title) return v
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))?.let { return it }
            return null
        }
        return find(a.findViewById(R.id.settingsContent))!!.findViewById(R.id.settingSwitch)
    }

    /** All rows share one switch id: Android used to restore the last switch's position to every switch. */
    @Test
    fun switchesKeepTheirPositionWhenTheScreenIsRebuilt() {
        val c = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        assertEquals(false, switchOf(c.get(), "Auto-connect").isChecked)
        assertEquals(true, switchOf(c.get(), "Haptic feedback").isChecked)
        c.recreate()
        settle()
        assertEquals(false, switchOf(c.get(), "Auto-connect").isChecked)
        assertEquals(true, switchOf(c.get(), "Haptic feedback").isChecked)
        assertEquals(false, app.settings.autoConnect)
    }

    /** TalkBack clicks the switch without pressing it: the setting must be saved too. */
    @Test
    fun accessibilityClickSavesTheSetting() {
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        switchOf(a, "Auto-connect").performClick()
        assertEquals(true, app.settings.autoConnect)
        (switchOf(a, "Auto-connect").parent as View).performClick()
        assertEquals(false, app.settings.autoConnect)
    }

    private fun text(a: android.app.Activity, id: Int) = a.findViewById<android.widget.TextView>(id).text.toString()

    @Test
    fun pausedAndSpeedAndKillSwitchRender() {
        seedProfiles()
        app.vpn.showStateForPreview(VpnUiState())
        val a = launch()
        assertEquals(false, visible(a, R.id.pauseButton))
        app.vpn.showStateForPreview(
            VpnUiState(
                phase = Phase.CONNECTED, profileId = "a", killSwitch = KillSwitch.ON,
                lastHandshakeEpochMillis = System.currentTimeMillis() - 12_000, rxBytes = 48_300_000, txBytes = 3_100_000,
                connectedSinceEpochMillis = System.currentTimeMillis() - 761_000,
            ),
            speeds = List(60) { com.akavpn.app.vpn.Speed((900_000 * (1 + kotlin.math.sin(it / 6.0))).toLong(), 60_000L + it * 3_000) },
        )
        settle()
        assertEquals(true, visible(a, R.id.pauseButton))
        assertEquals("Pause", text(a, R.id.pauseButton))
        a.findViewById<androidx.core.widget.NestedScrollView>(R.id.pageHome)?.scrollTo(0, 1500)
        snap(a, "13_speed")
        a.findViewById<androidx.core.widget.NestedScrollView>(R.id.pageHome)?.scrollTo(0, 0)
        app.vpn.showStateForPreview(VpnUiState(pausedUntilEpochMillis = System.currentTimeMillis() + 290_000))
        settle()
        assertEquals("Resume now", text(a, R.id.connectButton))
        assertEquals("Stay disconnected", text(a, R.id.pauseButton))
        snap(a, "14_paused")
    }

    private fun phoneHasScreenLock(yes: Boolean) = org.robolectric.shadow.api.Shadow
        .extract<org.robolectric.shadows.ShadowBiometricManager>(app.getSystemService(android.hardware.biometrics.BiometricManager::class.java))
        .setCanAuthenticate(yes)

    private fun seedUsage() {
        val e = app.getSharedPreferences("usage", Context.MODE_PRIVATE).edit().clear()
        for (i in 0 until 30) if (i % 5 != 4) e.putString(java.time.LocalDate.now().minusDays(i.toLong()).toString(), "${(i * 37 % 23 + 2) * 61_000_000L},${(i * 13 % 7 + 1) * 24_000_000L}")
        e.commit()
    }

    @Test
    fun usageScreenRenders() {
        seedUsage()
        val a = Robolectric.buildActivity(UsageActivity::class.java).setup().get()
        snap(a, "15_usage_7")
        a.findViewById<View>(R.id.range30).performClick()
        assertEquals("Through the VPN in the last 30 days", text(a, R.id.usageTotalLabel))
        snap(a, "16_usage_30")
    }

    @Test
    fun onlyTheseAppsModeKeepsItsOwnList() {
        for (name in listOf("com.example.bank", "com.example.tv")) {
            shadowOf(app.packageManager).installPackage(android.content.pm.PackageInfo().apply {
                packageName = name
                applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = name }
            })
        }
        app.settings.excludedApps = setOf("com.example.bank")
        val a = Robolectric.buildActivity(SplitTunnelActivity::class.java).setup().get()
        settle()
        assertEquals("1 app bypasses the VPN", text(a, R.id.splitSummary))
        a.findViewById<View>(R.id.modeOnly).performClick()
        settle()
        assertEquals("All apps use the VPN", text(a, R.id.splitSummary))
        assertEquals(setOf("com.example.bank"), app.settings.excludedApps)
        app.settings.onlyApps = setOf("com.example.tv")
        assertEquals(true, app.settings.splitActive)
        snap(a, "17_split_only")
    }

    @Test
    fun lockScreenCoversTheAppWithoutTheRightFinger() {
        seedProfiles()
        phoneHasScreenLock(true)
        app.settings.appLock = true
        val a = launch()
        assertEquals(View.INVISIBLE, a.findViewById<View>(android.R.id.content).visibility)
        assertEquals(LockActivity::class.java.name, shadowOf(a).nextStartedActivity.component!!.className)
        assertEquals(true, a.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0)
        val l = Robolectric.buildActivity(LockActivity::class.java).setup().get()
        assertEquals(false, l.isFinishing)
        snap(l, "18_lock")
    }

    @Test
    fun removingThePhonesScreenLockDoesNotLockYouOut() {
        phoneHasScreenLock(false)
        app.settings.appLock = true
        val l = Robolectric.buildActivity(LockActivity::class.java).setup().get()
        assertEquals(true, l.isFinishing)
        assertEquals(false, app.settings.appLock)
    }

    @Test
    fun banglaRenders() {
        seedProfiles()
        seedUsage()
        app.settings.language = "bn"
        app.settings.fontScale = 1.15f
        app.vpn.showStateForPreview(VpnUiState())
        val a = launch()
        assertEquals("সংযোগ করুন", text(a, R.id.connectButton))
        snap(a, "19_bn_home")
        a.findViewById<BottomNavigationView>(R.id.bottomNav).selectedItemId = R.id.nav_profiles
        snap(a, "20_bn_servers")
        val s = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        s.findViewById<androidx.core.widget.NestedScrollView>(R.id.settingsScroll).scrollTo(0, 2600)
        snap(s, "21_bn_settings")
        snap(Robolectric.buildActivity(UsageActivity::class.java).setup().get(), "22_bn_usage")
    }

    @Test
    fun widgetShowsTheState() {
        seedProfiles()
        for ((state, status) in listOf(
            VpnUiState() to "Not protected",
            VpnUiState(phase = Phase.CONNECTED, profileId = "c") to "Protected",
            VpnUiState(pausedUntilEpochMillis = 5) to "Paused",
        )) {
            val v = com.akavpn.app.system.VpnWidget.views(app, state).apply(app, android.widget.FrameLayout(app))
            assertEquals(status, v.findViewById<android.widget.TextView>(R.id.widgetStatus).text.toString())
            v.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(210, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, 600, 210)
            snapView(v, "23_widget_" + status.replace(' ', '_'))
        }
    }

    @Test
    fun widgetTapConnectsTheSelectedServer() {
        seedProfiles()
        org.robolectric.shadows.ShadowVpnService.setPrepareResult(null)
        app.vpn.showStateForPreview(VpnUiState())
        val a = Robolectric.buildActivity(ToggleActivity::class.java).create().get()
        assertEquals(true, a.isFinishing)
        assertEquals(true, app.vpn.state.value.phase == Phase.CONNECTING || app.vpn.state.value.error != null)
        app.vpn.disconnect()
        settle()
    }

    @Test
    fun timerFormat() {
        assertEquals("01:02:03", MainActivity.formatDuration(3_723_000))
        assertEquals("00:00:00", MainActivity.formatDuration(-5))
    }
}
