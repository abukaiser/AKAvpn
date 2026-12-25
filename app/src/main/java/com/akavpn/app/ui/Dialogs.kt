package com.akavpn.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.core.net.toUri
import com.akavpn.app.AkaVpnApp
import com.akavpn.app.R
import com.akavpn.app.data.DnsChoice
import com.akavpn.app.data.SplitMode
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Dialogs and links shared by the ⋮ menu, Home and Settings. */
object Dialogs {

    fun message(activity: Activity, title: CharSequence, message: CharSequence) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    fun killSwitch(activity: Activity) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.killswitch_title)
            .setMessage(R.string.killswitch_dialog_body)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.open_vpn_settings) { _, _ -> openVpnSettings(activity) }
            .show()
    }

    fun about(activity: Activity) {
        message(activity, activity.getString(R.string.about), activity.getString(R.string.about_body, versionName(activity)))
    }

    fun licenses(activity: Activity) {
        message(activity, activity.getString(R.string.set_licenses), activity.getString(R.string.licenses_body))
    }

    fun dnsLabel(activity: Activity, dns: DnsChoice): String = activity.getString(
        when (dns) {
            DnsChoice.PROFILE -> R.string.dns_profile_long
            DnsChoice.CLOUDFLARE -> R.string.dns_cloudflare_long
            DnsChoice.QUAD9 -> R.string.dns_quad9_long
            DnsChoice.GOOGLE -> R.string.dns_google_long
            DnsChoice.ADGUARD -> R.string.dns_adguard_long
        },
    )

    fun splitSummary(activity: Activity): String {
        val s = (activity.application as AkaVpnApp).settings
        val only = s.splitMode == SplitMode.ONLY
        val n = if (only) s.onlyApps.size else s.excludedApps.size
        return if (n == 0) activity.getString(R.string.split_none)
        else activity.resources.getQuantityString(if (only) R.plurals.split_only_count else R.plurals.split_count, n, n)
    }

    /** Single-choice DNS picker. Reconnects when a session is active so the change applies now. */
    fun dns(activity: Activity, onChanged: () -> Unit) {
        val app = activity.application as AkaVpnApp
        val choices = DnsChoice.entries
        var picked = choices.indexOf(app.settings.dns)
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.dns_title)
            .setSingleChoiceItems(choices.map { dnsLabel(activity, it) }.toTypedArray(), picked) { _, which -> picked = which }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val choice = choices[picked]
                if (choice != app.settings.dns) {
                    app.settings.dns = choice
                    applyNow(activity)
                    onChanged()
                }
            }
            .show()
    }

    /** Reconnects an active session so changed connection settings take effect. */
    fun applyNow(activity: Activity) {
        val app = activity.application as AkaVpnApp
        if (app.vpn.state.value.phase != com.akavpn.app.vpn.Phase.DISCONNECTED) {
            app.vpn.reconnectIfActive()
            Toast.makeText(activity, R.string.applies_on_reconnect, Toast.LENGTH_SHORT).show()
        }
    }

    fun versionName(activity: Activity): String =
        activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: ""

    fun openUrl(activity: Activity, url: String) = launchSafely(activity, Intent(Intent.ACTION_VIEW, url.toUri()))

    fun openVpnSettings(activity: Activity) = launchSafely(activity, Intent(Settings.ACTION_VPN_SETTINGS))

    fun launchSafely(activity: Activity, intent: Intent) {
        try {
            activity.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(activity, R.string.no_app_for_link, Toast.LENGTH_SHORT).show()
        }
    }
}
