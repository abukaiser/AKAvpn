package com.akavpn.app.system

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.net.wifi.WifiManager
import android.provider.Settings
import android.util.Log
import com.akavpn.app.AkaVpnApp
import com.akavpn.app.vpn.Phase

/**
 * Connects when the phone joins a Wi-Fi network that isn't trusted. Waits until the network really has internet: a
 * hotel's sign-in page must not be blocked.
 *
 * Android has no lasting "tell me about Wi-Fi" for an app that isn't running, so three things work together:
 * - a callback while the app's process is alive (always, while the VPN is on);
 * - [WifiReceiver], which wakes the app for the next network. Android uses it once and then forgets it, and would call it
 *   at once for a network that is already there, so it is only set while there is no Wi-Fi;
 * - [WifiJob], every 15 minutes, for when the process was stopped before the Wi-Fi was left.
 */
object WifiAutoConnect {

    private const val JOB_ID = 1
    private var callback: ConnectivityManager.NetworkCallback? = null

    private fun request() = NetworkRequest.Builder()
        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        .addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        .build()

    private fun intent(context: Context) = PendingIntent.getBroadcast(
        context, 0, Intent(context, WifiReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Starts or stops watching, as set in Settings. Called whenever the app's process starts. */
    @Synchronized
    fun sync(app: AkaVpnApp) {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return
        val jobs = app.getSystemService(JobScheduler::class.java) ?: return
        val on = app.settings.wifiAutoConnect
        try {
            if (on && callback == null) {
                val c = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        onWifi(app)
                    }
                    override fun onLost(network: Network) = waitForNext(app)
                }
                cm.registerNetworkCallback(request(), c)
                callback = c
                waitForNext(app)
            } else if (!on) {
                callback?.let(cm::unregisterNetworkCallback)
                callback = null
                cm.unregisterNetworkCallback(intent(app))
            }
        } catch (e: RuntimeException) {
            Log.w("AKAvpn", "Wi-Fi watching not changed", e)
        }
        if (!on) {
            jobs.cancel(JOB_ID)
        } else if (jobs.getPendingJob(JOB_ID) == null) {
            jobs.schedule(JobInfo.Builder(JOB_ID, ComponentName(app, WifiJob::class.java)).setPeriodic(15 * 60_000L).setPersisted(true).build())
        }
    }

    /** Lets Android wake the app for the next Wi-Fi network; see above for why only without Wi-Fi. */
    fun waitForNext(app: AkaVpnApp) {
        if (!app.settings.wifiAutoConnect || currentWifi(app) != null) return
        try {
            app.getSystemService(ConnectivityManager::class.java)?.registerNetworkCallback(request(), intent(app))
        } catch (e: RuntimeException) {
            Log.w("AKAvpn", "Can't wait for the next Wi-Fi", e)
        }
    }

    /** The network the phone is on right now stays as it is; only the next one counts. */
    fun ignoreCurrent(app: AkaVpnApp) {
        app.settings.lastWifiHandled = currentWifi(app)?.let { key(app, it) }.orEmpty()
    }

    private fun key(context: Context, network: Network) =
        "${Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)}:${network.networkHandle}"

    /** True if this started a connection. */
    @Synchronized
    fun onWifi(app: AkaVpnApp): Boolean {
        val s = app.settings
        if (!s.wifiAutoConnect) return false
        val network = currentWifi(app) ?: return false
        val key = key(app, network)
        if (key == s.lastWifiHandled) return false
        s.lastWifiHandled = key
        val state = app.vpn.state.value
        if (state.phase != Phase.DISCONNECTED || state.pausedUntilEpochMillis > 0) return false
        if (!shouldProtect(ssid(app), s.trustedWifi)) return false
        val id = app.store.selectedId ?: return false
        if (VpnService.prepare(app) != null) return false
        app.vpn.connect(id)
        return true
    }

    /** A network whose name Android doesn't tell us is treated as unknown: better protected than not. */
    fun shouldProtect(ssid: String?, trusted: Set<String>): Boolean = ssid == null || ssid !in trusted

    @Suppress("DEPRECATION") // The replacement needs a callback, and the answer is needed at once.
    private fun currentWifi(context: Context): Network? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        return cm.allNetworks.firstOrNull {
            val c = cm.getNetworkCapabilities(it)
            c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
                !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }
    }

    /** The Wi-Fi's name; null without location permission, with location switched off, or without Wi-Fi. */
    @Suppress("DEPRECATION")
    fun ssid(context: Context): String? = cleanSsid(
        context.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo?.ssid,
    )

    fun cleanSsid(raw: String?): String? =
        raw?.takeIf { it.isNotEmpty() && it != "<unknown ssid>" && it != "0x" }?.removeSurrounding("\"")?.takeIf { it.isNotEmpty() }
}
