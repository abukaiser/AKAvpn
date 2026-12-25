package com.akavpn.app.system

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.akavpn.app.AkaVpnApp
import com.akavpn.app.R
import com.akavpn.app.config.CountryFlag
import com.akavpn.app.ui.ToggleActivity
import com.akavpn.app.vpn.Phase
import com.akavpn.app.vpn.VpnUiState

/** Home screen widget: shows whether the VPN is on; a tap connects or disconnects. */
class VpnWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context.applicationContext as AkaVpnApp)

    companion object {
        fun update(app: AkaVpnApp) {
            val manager = AppWidgetManager.getInstance(app) ?: return
            val me = ComponentName(app, VpnWidget::class.java)
            if (manager.getAppWidgetIds(me).isEmpty()) return
            manager.updateAppWidget(me, views(app, app.vpn.state.value))
        }

        fun views(app: AkaVpnApp, s: VpnUiState): RemoteViews {
            val text = app.localized(app.settings)
            val profile = app.store.get((if (s.phase == Phase.DISCONNECTED) null else s.profileId) ?: app.store.selectedId.orEmpty())
            val (status, color, icon) = when {
                s.phase == Phase.CONNECTED -> Triple(R.string.tile_on, R.color.status_on, R.drawable.ic_shield_check)
                s.phase == Phase.CONNECTING -> Triple(R.string.tile_connecting, R.color.status_wait, R.drawable.ic_shield)
                s.phase == Phase.DISCONNECTING -> Triple(R.string.tile_disconnecting, R.color.status_off, R.drawable.ic_shield)
                s.pausedUntilEpochMillis > 0 -> Triple(R.string.paused, R.color.status_wait, R.drawable.ic_pause)
                else -> Triple(R.string.pill_not_protected, R.color.status_off, R.drawable.ic_power)
            }
            return RemoteViews(app.packageName, R.layout.widget_vpn).apply {
                setTextViewText(R.id.widgetStatus, text.getString(status))
                setTextViewText(R.id.widgetServer, profile?.let { CountryFlag.label(it.name, it.server) } ?: text.getString(R.string.import_profile))
                setImageViewResource(R.id.widgetIcon, icon)
                setInt(R.id.widgetIcon, "setColorFilter", app.getColor(color))
                setTextColor(R.id.widgetStatus, app.getColor(color))
                setOnClickPendingIntent(
                    R.id.widgetRoot,
                    PendingIntent.getActivity(
                        app, 3,
                        Intent(app, ToggleActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                )
            }
        }
    }
}
