package com.akavpn.app.system

import android.app.job.JobParameters
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.akavpn.app.AkaVpnApp
import com.akavpn.app.vpn.Phase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Android may stop the app as soon as a receiver or job says it is done, so that waits for the tunnel to start (or fail). */
private suspend fun waitForStart(app: AkaVpnApp) {
    withTimeoutOrNull(9_000) { app.vpn.state.first { !(it.phase == Phase.CONNECTING && it.starting) } }
}

private fun BroadcastReceiver.waitForTunnel(app: AkaVpnApp) {
    val result = goAsync() ?: return
    CoroutineScope(Dispatchers.Default).launch {
        try {
            waitForStart(app)
        } finally {
            result.finish()
        }
    }
}

/** A pause is over, or Resume was tapped in the notification. Not exported: only our own PendingIntents can send it. */
class ResumeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as AkaVpnApp
        if (app.vpn.resume()) waitForTunnel(app)
    }
}

/** The phone joined a Wi-Fi network with internet. */
class WifiReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as AkaVpnApp
        if (WifiAutoConnect.onWifi(app)) waitForTunnel(app)
    }
}

/** Every 15 minutes with "Connect on unknown Wi-Fi": catches a network change that nothing else reported. */
class WifiJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as AkaVpnApp
        WifiAutoConnect.waitForNext(app)
        if (!WifiAutoConnect.onWifi(app)) return false
        CoroutineScope(Dispatchers.Default).launch {
            waitForStart(app)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false
}

/** After a restart or an update: Android has forgotten the pause's alarm. The Wi-Fi watch restarts with the app itself. */
class StartupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as AkaVpnApp
        if (app.vpn.resume()) waitForTunnel(app)
    }
}
