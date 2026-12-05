package com.akavpn.app.ui

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.akavpn.app.AkaVpnApp
import com.akavpn.app.R
import com.akavpn.app.data.AppSettings
import android.graphics.Color

/** Applies Appearance settings (accent, text size, surfaces) to every screen. */
abstract class BaseActivity : AppCompatActivity() {

    protected val app get() = application as AkaVpnApp
    protected val settings: AppSettings get() = app.settings
    private var appliedLook: String? = null

    private fun lookKey(s: AppSettings) = "${s.theme}|${s.surface}|${s.accent}|${s.fontScale}"

    override fun attachBaseContext(newBase: Context) {
        val scale = AppSettings(newBase).fontScale
        if (scale != 1f) {
            val cfg = Configuration(newBase.resources.configuration)
            cfg.fontScale = cfg.fontScale * scale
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

    override fun onResume() {
        super.onResume()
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
