package com.akavpn.app

import android.app.Application
import com.akavpn.app.data.AppSettings
import com.akavpn.app.data.ProfileStore
import com.akavpn.app.system.ConnectionNotifier
import com.akavpn.app.vpn.VpnController
import com.wireguard.android.backend.GoBackend

class AkaVpnApp : Application() {
    lateinit var store: ProfileStore
        private set
    lateinit var settings: AppSettings
        private set
    lateinit var vpn: VpnController
        private set

    override fun onCreate() {
        super.onCreate()
        store = ProfileStore(this)
        settings = AppSettings(this)
        vpn = VpnController(this, store, settings)
        // Lets Android's "Always-on VPN" setting start the selected profile.
        GoBackend.setAlwaysOnCallback { vpn.connectSelectedForAlwaysOn() }
        ConnectionNotifier(this).start()
    }
}
