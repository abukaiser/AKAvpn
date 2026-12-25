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
import com.akavpn.app.config.CountryFlag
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

    private data class Shown(val phase: Phase, val profileId: String?, val reconnecting: Boolean, val pausedUntil: Long)

    fun start() {
        MainScope().launch {
            app.vpn.state
                .map { Shown(it.phase, it.profileId, it.reconnecting, it.pausedUntilEpochMillis) }
                .distinctUntilChanged()
                .collect {
                    update(app, app.vpn.state.value)
                    VpnWidget.update(app)
                }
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
            if (!app.settings.showNotification || (s.phase == Phase.DISCONNECTED && s.pausedUntilEpochMillis == 0L) || !canPost(app)) {
                nm.cancel(ID)
                return
            }
            val text = app.localized(app.settings)
            ensureChannel(text)
            val paused = s.phase == Phase.DISCONNECTED
            val profile = if (paused) text.getString(R.string.paused_until, clock(app, s.pausedUntilEpochMillis))
            else s.profileId?.let { app.store.get(it) }?.let { CountryFlag.label(it.name, it.server) } ?: text.getString(R.string.app_name)
            val title = when {
                paused -> text.getString(R.string.paused)
                s.phase == Phase.CONNECTED -> text.getString(R.string.notif_protected)
                s.phase == Phase.DISCONNECTING -> text.getString(R.string.notif_disconnecting)
                s.reconnecting -> text.getString(R.string.notif_reconnecting)
                else -> text.getString(R.string.notif_connecting)
            }
            val open = PendingIntent.getActivity(
                app, 0, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val resume = PendingIntent.getBroadcast(
                app, 4, Intent(app, ResumeReceiver::class.java),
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
                    if (paused) NotificationCompat.Action.Builder(R.drawable.ic_play, text.getString(R.string.resume_now), resume).build()
                    else NotificationCompat.Action.Builder(R.drawable.ic_power, text.getString(R.string.disconnect), disconnect)
                        .setAuthenticationRequired(true)
                        .build(),
                )
                .build()
            nm.notify(ID, n)
        }

        fun clock(context: Context, millis: Long): String = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(millis))

        private fun ensureChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            // Creating it again only updates its name, after the language was changed.
            run {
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
