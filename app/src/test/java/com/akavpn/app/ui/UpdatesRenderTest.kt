package com.akavpn.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.akavpn.app.AkaVpnApp
import com.akavpn.app.R
import com.akavpn.app.update.AppUpdater
import com.akavpn.app.update.ReleaseAsset
import com.akavpn.app.update.ReleaseInfo
import com.akavpn.app.update.UpdateManager
import com.akavpn.app.update.UpdateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** Settings › Updates and the update dialogs (no network: states are set directly). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class UpdatesRenderTest {

    private val app get() = ApplicationProvider.getApplicationContext<AkaVpnApp>()

    private val release = ReleaseInfo(
        version = "1.9.99",
        notes = listOf("Check for updates in Settings.", "Version history."),
        apk = ReleaseAsset("AKAvpn-1.9.99.apk", "https://example.invalid/a.apk", 9_400_000, "universal"),
        pageUrl = "https://github.com/abukaiser/AKAvpn-releases/releases",
    )

    private fun settle() = repeat(10) {
        Thread.sleep(10)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun texts(v: View, out: MutableList<String> = mutableListOf()): List<String> {
        if (v is TextView) out += v.text.toString()
        if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out)
        return out
    }

    private fun snap(root: View, name: String) {
        val bmp = Bitmap.createBitmap(root.width.coerceAtLeast(1), root.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun latestDialogText(): String {
        val d = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(d.isShowing)
        return texts(d.window!!.decorView).joinToString("\n")
    }

    @Test
    fun settingsShowUpdatesSection() {
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        settle()
        val all = texts(a.findViewById(R.id.settingsContent))
        assertTrue(all.contains("Updates"))
        assertTrue(all.contains("Check for updates"))
        assertTrue(all.contains("Version history"))
        assertTrue(all.contains("Check automatically"))
        assertTrue(all.contains("Send the App"))
        a.findViewById<androidx.core.widget.NestedScrollView>(R.id.settingsScroll).apply { scrollTo(0, getChildAt(0).height - height - 900) }
        settle()
        snap(a.window.decorView, "13_settings_updates")
        assertTrue(all.any { it.startsWith("You have version ") })
    }

    @Test
    fun dialogsRenderEveryState() {
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        settle()
        val ui = UpdateDialogs(a, app.updates)

        ui.render(UpdateState.Available(release))
        settle()
        val available = latestDialogText()
        assertTrue(available, available.contains("Version 1.9.99 is available"))
        assertTrue(available.contains("• Version history."))
        assertTrue(available.contains("Your VPN profiles and settings are kept."))
        snap(ShadowDialog.getLatestDialog().window!!.decorView, "update-available")

        ui.render(UpdateState.Downloading(release, 0.42f))
        settle()
        val first = ShadowDialog.getLatestDialog()
        ui.render(UpdateState.Downloading(release, 0.43f))
        settle()
        // Progress updates the open dialog instead of opening a new one.
        assertTrue(first === ShadowDialog.getLatestDialog())
        assertTrue(latestDialogText().contains("43% of 9.0 MB"))
        snap(first.window!!.decorView, "update-downloading")

        ui.render(UpdateState.ReadyToInstall(release, File("x.apk"), needsPermission = true))
        settle()
        assertTrue(latestDialogText().contains("Allow from this source"))
        snap(ShadowDialog.getLatestDialog().window!!.decorView, "update-permission")

        ui.render(UpdateState.Failed(R.string.update_err_offline))
        settle()
        assertTrue(latestDialogText().contains("No internet connection"))

        ui.render(UpdateState.Idle)
        settle()
        assertTrue(!ShadowDialog.getLatestDialog().isShowing)
    }

    @Test
    fun sendAppAsksForThePasswordAndStaysOpenWhenItIsWrong() {
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        settle()
        val d = UpdateDialogs.sendApp(a, app.updates)
        settle()
        val send = d.getButton(AlertDialog.BUTTON_POSITIVE)
        assertEquals(false, send.isEnabled)
        d.findViewById<TextView>(R.id.sendPassword)!!.text = "0000"
        send.performClick()
        settle()
        assertTrue(d.isShowing)
        assertTrue(latestDialogText().contains("Wrong password. Try again."))
        assertNull(org.robolectric.Shadows.shadowOf(app).nextStartedActivity)
        snap(d.window!!.decorView, "send-app-wrong")
    }

    @Test
    fun sentFileIsTheInstalledApp() {
        val apk = File.createTempFile("installed", ".apk").apply { writeText("the app") }
        app.applicationInfo.sourceDir = apk.path
        val copy = kotlinx.coroutines.runBlocking { AppUpdater(app).appFile() }
        assertEquals("the app", copy.readText())
        assertEquals("AKAvpn-${app.updates.currentVersion}.apk", copy.name)
        assertTrue(AppUpdater(app).send(copy))
        val chooser = shadowOf(app).nextStartedActivity
        assertEquals(android.content.Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val inner = chooser.getParcelableExtra<android.content.Intent>(android.content.Intent.EXTRA_INTENT)!!
        assertEquals("application/vnd.android.package-archive", inner.type)
    }

    @Test
    fun automaticCheckAsksOnceADayAndStaysQuietOtherwise() {
        val prefs = app.getSharedPreferences("updates", Context.MODE_PRIVATE)
        var checks = 0
        fun manager(result: () -> ReleaseInfo) = UpdateManager(app) { checks++; result() }

        prefs.edit().putLong(AppUpdater.KEY_LAST_AUTO_CHECK, 0).commit()
        manager { release }.apply { autoCheck { false }; settle(); assertEquals(0, checks) }
        // Offline: silent, and tried again next time.
        manager { throw java.net.UnknownHostException() }.apply {
            autoCheck { true }; settle()
            assertEquals(UpdateState.Idle, state.value)
        }
        assertEquals(0L, prefs.getLong(AppUpdater.KEY_LAST_AUTO_CHECK, 0))
        manager { release }.apply {
            autoCheck { true }; settle()
            assertTrue(state.value is UpdateState.Available && offered.value)
        }
        assertEquals(2, checks)
        manager { release }.apply { autoCheck { true }; settle(); assertEquals("not twice a day", 2, checks) }
    }

    @Test
    fun homeAsksAboutAVersionFoundAutomatically() {
        val prefs = app.getSharedPreferences("updates", Context.MODE_PRIVATE)
        prefs.edit().putLong(AppUpdater.KEY_LAST_AUTO_CHECK, 0).commit()
        app.replaceUpdatesForTest(UpdateManager(app) { release })
        Robolectric.buildActivity(MainActivity::class.java).setup()
        settle()
        assertTrue(latestDialogText().contains("Version 1.9.99 is available"))
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        settle()
        assertEquals(false, app.updates.offered.value)
        assertEquals(UpdateState.Idle, app.updates.state.value)
    }

    @Test
    fun versionHistoryListsBundledNotes() {
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        settle()
        UpdateDialogs.history(a, app.updates)
        settle()
        val text = latestDialogText()
        assertTrue(text, text.contains("(this version)"))
        assertTrue(text.contains("Version 1.0"))
        snap(ShadowDialog.getLatestDialog().window!!.decorView, "update-history")
    }

    @Test
    fun noticeOnlyAfterAnUpdate() {
        val prefs = app.getSharedPreferences("updates", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        // First run that records the version: no notice.
        assertNull(UpdateManager(app).updatedTo)
        assertNull(UpdateManager(app).updatedTo)
        // An older version ran last: notice with this version's notes, once.
        prefs.edit().putString("last_run_version", "1.0.5").commit()
        val notes = UpdateManager(app).updatedTo
        assertNotNull(notes)
        assertEquals(app.updates.currentVersion, notes!!.version)
        assertTrue(notes.items.isNotEmpty())
        assertNull(UpdateManager(app).updatedTo)
    }
}
