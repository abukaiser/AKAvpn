package com.akavpn.app.ui

import android.os.Bundle
import android.view.View
import androidx.activity.addCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.akavpn.app.R

/** Covers the app until the fingerprint or screen lock is given. */
class LockActivity : BaseActivity() {

    override val needsUnlock = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lock)
        val root = findViewById<View>(R.id.root)
        applySurfaces(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        onBackPressedDispatcher.addCallback(this) { moveTaskToBack(true) }
        findViewById<View>(R.id.unlockButton).setOnClickListener { ask() }
        if (savedInstanceState == null) ask()
    }

    override fun onStart() {
        super.onStart()
        // The phone's screen lock was removed (which needs the PIN): there is nothing left to ask for.
        if (!AppLock.available(this)) {
            settings.appLock = false
            finish()
        } else if (!app.lock.isLocked) {
            finish()
        }
    }

    private fun ask() {
        if (!AppLock.available(this)) return
        AppLock.ask(this) {
            app.lock.unlock()
            finish()
        }
    }
}
