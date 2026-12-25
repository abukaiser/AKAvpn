package com.akavpn.app.ui

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import com.akavpn.app.AkaVpnApp
import com.akavpn.app.vpn.Phase

/** Invisible: connects or disconnects when the widget is tapped. An activity, because Android may first ask for VPN permission. */
class ToggleActivity : Activity() {

    private val app get() = application as AkaVpnApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return // Waiting for the permission question.
        val id = app.store.selectedId
        when {
            app.vpn.state.value.phase != Phase.DISCONNECTED -> app.vpn.disconnect()
            id == null -> startActivity(Intent(this, MainActivity::class.java))
            else -> {
                val question = VpnService.prepare(this)
                if (question != null) {
                    @Suppress("DEPRECATION")
                    startActivityForResult(question, 1)
                    return
                }
                app.vpn.connect(id)
            }
        }
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (resultCode == RESULT_OK) app.store.selectedId?.let { app.vpn.connect(it) }
        finish()
    }
}
