package com.akavpn.app.system

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.akavpn.app.AkaVpnApp
import com.akavpn.app.R
import com.akavpn.app.ui.MainActivity
import com.akavpn.app.vpn.Phase
import com.akavpn.app.vpn.VpnUiState
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Optional status notification ("Protected · profile", with a Disconnect button).
 * Off by default; switched on in Settings › Notifications.
 */
class ConnectionNotifier(private val app: AkaVpnApp) {

    private data class Shown(val phase: Phase, val profileId: String?, val reconnecting: Boolean)

    fun start() {
        MainScope().launch {
            app.vpn.state
                .map { Shown(it.phase, it.profileId, it.reconnecting) }
                .distinctUntilChanged()
                .collect { update(app, app.vpn.state.value) }
        }
    }

    companion object {
        private const val CHANNEL = "connection"
        private const val ID = 1

        fun canPost(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        /** Shows, updates or removes the notification for [s]. */
        @SuppressLint("MissingPermission") // checked in canPost()
        fun update(app: AkaVpnApp, s: VpnUiState = app.vpn.state.value) {
            val nm = NotificationManagerCompat.from(app)
            if (!app.settings.showNotification || s.phase == Phase.DISCONNECTED || !canPost(app)) {
                nm.cancel(ID)
                return
            }
            ensureChannel(app)
            val profile = s.profileId?.let { app.store.get(it) }?.name ?: app.getString(R.string.app_name)
            val title = when {
                s.phase == Phase.CONNECTED -> app.getString(R.string.notif_protected)
                s.phase == Phase.DISCONNECTING -> app.getString(R.string.notif_disconnecting)
                s.reconnecting -> app.getString(R.string.notif_reconnecting)
                else -> app.getString(R.string.notif_connecting)
            }
            val open = PendingIntent.getActivity(
                app, 0, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val disconnect = PendingIntent.getBroadcast(
                app, 1, Intent(app, DisconnectReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_shield_check)
                .setContentTitle(title)
                .setContentText(profile)
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(s.connectedSinceEpochMillis > 0)
                .setWhen(s.connectedSinceEpochMillis)
                .setUsesChronometer(s.phase == Phase.CONNECTED && s.connectedSinceEpochMillis > 0)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .addAction(
                    // From the lock screen, Android asks to unlock first (Android 12 and newer).
                    NotificationCompat.Action.Builder(R.drawable.ic_power, app.getString(R.string.disconnect), disconnect)
                        .setAuthenticationRequired(true)
                        .build(),
                )
                .build()
            nm.notify(ID, n)
        }

        private fun ensureChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, context.getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW).apply {
                        description = context.getString(R.string.notif_channel_desc)
                        setShowBadge(false)
                    },
                )
            }
        }
    }
}

/** The notification's Disconnect button. Not exported: only our own PendingIntent can send it. */
class DisconnectReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        (context.applicationContext as AkaVpnApp).vpn.disconnect()
    }
}
