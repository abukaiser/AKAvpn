package com.akavpn.app.ui

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.akavpn.app.AkaVpnApp
import com.akavpn.app.R
import com.akavpn.app.data.AppSettings
import android.graphics.Color
import java.util.Locale

/** Applies Appearance settings (accent, text size, surfaces) to every screen. */
abstract class BaseActivity : AppCompatActivity() {

    protected val app get() = application as AkaVpnApp
    protected val settings: AppSettings get() = app.settings
    private var appliedLook: String? = null

    private fun lookKey(s: AppSettings) = "${s.theme}|${s.surface}|${s.accent}|${s.fontScale}|${s.language}"

    override fun attachBaseContext(newBase: Context) {
        val s = AppSettings(newBase)
        if (s.fontScale != 1f || s.language.isNotEmpty()) {
            // Only what differs, so rotation and the rest keep following the phone.
            val cfg = Configuration()
            cfg.fontScale = newBase.resources.configuration.fontScale * s.fontScale
            if (s.language.isNotEmpty()) cfg.setLocale(Locale.forLanguageTag(s.language))
            applyOverrideConfiguration(cfg)
        }
        super.attachBaseContext(newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Surfaces.accentOverlay(settings.accent), true)
        appliedLook = lookKey(settings)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(ContextCompat.getColor(this, R.color.surface_nav)),
        )
        super.onCreate(savedInstanceState)
    }

    /** False only for the lock screen itself. */
    protected open val needsUnlock = true

    override fun onStart() {
        super.onStart()
        val locked = needsUnlock && app.lock.isLocked
        // The content, not the window: Android makes the window visible again by itself.
        findViewById<View>(android.R.id.content).visibility = if (locked) View.INVISIBLE else View.VISIBLE
        if (locked) startActivity(Intent(this, LockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    override fun onResume() {
        super.onResume()
        // With the app lock on, Recents and screenshots don't show the app either.
        if (settings.appLock) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        // Appearance changed on another screen: rebuild this one with the new look.
        if (appliedLook != lookKey(settings)) recreate()
    }

    /** Call after setContentView. */
    protected fun applySurfaces(root: View) {
        Surfaces.apply(root, settings)
        window.decorView.setBackgroundColor(Surfaces.pageColor(this, settings))
    }

    protected fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
