package com.akavpn.app.system

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.akavpn.app.AkaVpnApp
import com.akavpn.app.R
import com.akavpn.app.ui.MainActivity
import com.akavpn.app.vpn.Phase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Quick Settings tile: tap to connect or disconnect without opening the app. */
class VpnTileService : TileService() {

    private val app get() = application as AkaVpnApp
    private var watch: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        watch?.cancel()
        watch = CoroutineScope(Dispatchers.Main).launch { app.vpn.state.collect { refresh() } }
    }

    override fun onStopListening() {
        watch?.cancel()
        watch = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val s = app.vpn.state.value
        if (s.phase != Phase.DISCONNECTED) {
            // Someone holding a locked phone must not be able to switch the protection off.
            if (isLocked && isSecure) unlockAndRun { app.vpn.disconnect() } else app.vpn.disconnect()
            return
        }
        val id = app.store.selectedId
        if (id == null || VpnService.prepare(this) != null) {
            // No profile yet, or Android still needs to ask for VPN permission: open the app.
            openApp()
        } else {
            app.vpn.connect(id)
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val s = app.vpn.state.value
        tile.state = if (s.phase == Phase.DISCONNECTED) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        tile.label = getString(R.string.app_name)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = localized(app.settings).getString(
                when (s.phase) {
                    Phase.CONNECTED -> R.string.tile_on
                    Phase.CONNECTING -> R.string.tile_connecting
                    Phase.DISCONNECTING -> R.string.tile_disconnecting
                    Phase.DISCONNECTED -> if (s.pausedUntilEpochMillis > 0) R.string.paused else R.string.tile_off
                },
            )
        }
        tile.updateTile()
    }
}
