package com.akavpn.app.ui

import android.Manifest
import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.content.res.ColorStateList
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isNotEmpty
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.akavpn.app.R
import com.akavpn.app.data.Accent
import com.akavpn.app.data.AppSettings
import com.akavpn.app.data.DnsChoice
import com.akavpn.app.data.SurfaceStyle
import com.akavpn.app.data.ThemeMode
import com.akavpn.app.system.ConnectionNotifier
import com.akavpn.app.system.VpnTileService
import com.akavpn.app.system.VpnWidget
import com.akavpn.app.system.WifiAutoConnect
import com.akavpn.app.update.UpdateState
import com.akavpn.app.vpn.Phase
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings, laid out as sections of cards: Appearance, Connection, Notifications, Privacy, Updates, About. */
class SettingsActivity : BaseActivity() {

    private lateinit var content: LinearLayout
    private var notificationSwitch: MaterialSwitch? = null
    private var wifiSwitch: MaterialSwitch? = null
    private var lockSwitch: MaterialSwitch? = null
    private var trustedSubtitle: TextView? = null
    private var splitSubtitle: TextView? = null
    private var updateSubtitle: TextView? = null
    private lateinit var updateDialogs: UpdateDialogs

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        settings.showNotification = granted
        notificationSwitch?.let { sync(it, granted) }
        if (!granted) Toast.makeText(this, R.string.notif_permission_denied, Toast.LENGTH_LONG).show()
        ConnectionNotifier.update(app)
    }

    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        setWifiAuto(result.resultCode == RESULT_OK)
    }

    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) showTrusted()
        else Toast.makeText(this, R.string.trusted_denied, Toast.LENGTH_LONG).show()
    }

    private val backgroundLocation = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        content = findViewById(R.id.settingsContent)
        findViewById<View>(R.id.backButton).setOnClickListener { finish() }
        val topBar = findViewById<View>(R.id.topBar)
        val scroll = findViewById<View>(R.id.settingsScroll)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            topBar.updatePadding(top = bars.top)
            v.updatePadding(left = bars.left, right = bars.right)
            scroll.updatePadding(bottom = bars.bottom + dp(24))
            insets
        }
        updateDialogs = UpdateDialogs(this, app.updates)
        build()
        applySurfaces(findViewById(R.id.root))
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.updates.state.collect { state ->
                    updateSubtitle?.text = updateRowText(state)
                    updateDialogs.render(state)
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // The collector stops too; it shows the dialog again on return.
        updateDialogs.close()
    }

    override fun onResume() {
        super.onResume()
        splitSubtitle?.text = splitSummary()
        // The permission may have been revoked from Android settings meanwhile.
        if (settings.showNotification && !ConnectionNotifier.canPost(this)) settings.showNotification = false
        notificationSwitch?.let { sync(it, settings.showNotification) }
        // Back from Android's "Install unknown apps" switch.
        app.updates.onResume()
    }

    private fun build() {
        // ---- About header card
        val about = inflate(R.layout.item_settings_about, content)
        about.findViewById<TextView>(R.id.aboutVersion).text = getString(R.string.about_dev_line, Dialogs.versionName(this))
        about.setOnClickListener { Dialogs.about(this) }
        content.addView(about, marginBottom(about, 20))

        // ---- Appearance
        section(R.drawable.ic_palette, R.string.sec_appearance) {
            choice(
                R.drawable.ic_moon, getString(R.string.set_theme), getString(R.string.set_theme_sub),
                ThemeMode.entries.map { it to getString(if (it == ThemeMode.DARK) R.string.theme_dark else R.string.theme_amoled) },
                settings.theme,
            ) { settings.theme = it; recreate() }

            choice(
                R.drawable.ic_sparkle, getString(R.string.set_style), styleSubtitle(settings.surface),
                listOf(
                    SurfaceStyle.CARBON to getString(R.string.style_carbon),
                    SurfaceStyle.FLAT to getString(R.string.style_flat),
                    SurfaceStyle.GLASS to getString(R.string.style_glass),
                ),
                settings.surface,
            ) { settings.surface = it; recreate() }

            choice(
                R.drawable.ic_palette, getString(R.string.set_color), null,
                Accent.entries.map { it to getString(accentName(it)) },
                settings.accent,
                dotColor = { Surfaces.accentColor(this@SettingsActivity, it) },
            ) { settings.accent = it; recreate() }

            choice(
                R.drawable.ic_text_size, getString(R.string.set_font_size), null,
                AppSettings.FONT_SCALES.map { it to "${(it * 100).toInt()}%" },
                settings.fontScale,
            ) { settings.fontScale = it; recreate() }

            choice(
                R.drawable.ic_globe, getString(R.string.set_language), null,
                listOf("" to getString(R.string.language_system), "en" to "English", "bn" to "বাংলা"),
                settings.language,
            ) {
                settings.language = it
                ConnectionNotifier.update(app)
                VpnWidget.update(app)
                recreate()
            }

            it.addView(inflate(R.layout.item_sample, it))
        }

        // ---- Connection
        section(R.drawable.ic_shield_check, R.string.sec_connection) {
            toggle(R.drawable.ic_bolt, getString(R.string.set_auto_connect), getString(R.string.set_auto_connect_sub), settings.autoConnect) { on ->
                settings.autoConnect = on
            }
            wifiSwitch = toggleSwitch(R.drawable.ic_wifi, getString(R.string.set_wifi_auto), getString(R.string.set_wifi_auto_sub), settings.wifiAutoConnect) { on ->
                onWifiToggle(on)
            }
            trustedSubtitle = link(R.drawable.ic_check_circle, getString(R.string.trusted_title), trustedSummary()) { showTrusted() }
            link(R.drawable.ic_shield_check, getString(R.string.set_always_on), getString(R.string.set_always_on_sub)) {
                Dialogs.killSwitch(this@SettingsActivity)
            }
            splitSubtitle = link(R.drawable.ic_split, getString(R.string.split_title), splitSummary()) {
                startActivity(Intent(this@SettingsActivity, SplitTunnelActivity::class.java))
            }
            choice(
                R.drawable.ic_dns, getString(R.string.dns_title), getString(R.string.dns_body),
                DnsChoice.entries.map { it to getString(dnsShort(it)) },
                settings.dns,
            ) {
                settings.dns = it
                Dialogs.applyNow(this@SettingsActivity)
            }
            link(R.drawable.ic_tile, getString(R.string.set_tile), getString(R.string.set_tile_sub)) { addTile() }
            link(R.drawable.ic_widget, getString(R.string.set_widget), getString(R.string.widget_desc)) { addWidget() }
            link(R.drawable.ic_chart, getString(R.string.usage_title), getString(R.string.set_usage_sub)) {
                startActivity(Intent(this@SettingsActivity, UsageActivity::class.java))
            }
        }

        // ---- Notifications
        section(R.drawable.ic_bell, R.string.sec_notifications) {
            notificationSwitch = toggleSwitch(
                R.drawable.ic_bell, getString(R.string.set_notification), getString(R.string.set_notification_sub), settings.showNotification,
            ) { on -> onNotificationToggle(on) }
            toggle(R.drawable.ic_vibration, getString(R.string.set_haptics), getString(R.string.set_haptics_sub), settings.haptics) { on ->
                settings.haptics = on
            }
        }

        // ---- Privacy & data
        section(R.drawable.ic_lock, R.string.sec_privacy) {
            lockSwitch = toggleSwitch(R.drawable.ic_lock, getString(R.string.set_app_lock), getString(R.string.set_app_lock_sub), settings.appLock) { on ->
                onLockToggle(on)
            }
            info(R.drawable.ic_shield, getString(R.string.privacy_title), getString(R.string.privacy_note))
            link(R.drawable.ic_globe, getString(R.string.leaktest_title), getString(R.string.open_leak_test)) {
                Dialogs.openUrl(this@SettingsActivity, MainActivity.LEAK_TEST_URL)
            }
            link(R.drawable.ic_delete, getString(R.string.set_delete_all), getString(R.string.set_delete_all_sub)) { confirmDeleteAll() }
        }

        // ---- Updates
        section(R.drawable.ic_system_update, R.string.settings_updates) {
            updateSubtitle = link(R.drawable.ic_system_update, getString(R.string.update_check), updateRowText(app.updates.state.value)) {
                when (app.updates.state.value) {
                    is UpdateState.Downloading, is UpdateState.ReadyToInstall -> updateDialogs.reveal()
                    else -> app.updates.check()
                }
            }
            toggle(R.drawable.ic_event, getString(R.string.update_auto), getString(R.string.update_auto_sub), settings.autoUpdateCheck) { on ->
                settings.autoUpdateCheck = on
            }
            link(R.drawable.ic_history, getString(R.string.update_history), getString(R.string.update_history_body)) {
                UpdateDialogs.history(this@SettingsActivity, app.updates)
            }
            link(R.drawable.ic_share, getString(R.string.send_app), getString(R.string.send_app_sub)) {
                UpdateDialogs.sendApp(this@SettingsActivity, app.updates)
            }
        }

        // ---- About
        section(R.drawable.ic_info, R.string.sec_about) {
            link(R.drawable.ic_info, getString(R.string.set_version), "AKAvpn ${Dialogs.versionName(this@SettingsActivity)}") {
                Dialogs.about(this@SettingsActivity)
            }
            link(R.drawable.ic_help, getString(R.string.set_help), getString(R.string.set_help_sub)) {
                startActivity(
                    Intent(this@SettingsActivity, MainActivity::class.java)
                        .putExtra(MainActivity.EXTRA_PAGE, MainActivity.PAGE_HELP)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            }
            link(R.drawable.ic_file_add, getString(R.string.set_licenses), getString(R.string.set_licenses_sub)) {
                Dialogs.licenses(this@SettingsActivity)
            }
        }
    }

    // ------------------------------------------------------------------ actions

    private fun onNotificationToggle(on: Boolean) {
        if (on && !ConnectionNotifier.canPost(this) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        settings.showNotification = on
        ConnectionNotifier.update(app)
    }

    private fun hasPermission(name: String) = ContextCompat.checkSelfPermission(this, name) == PackageManager.PERMISSION_GRANTED

    private fun onWifiToggle(on: Boolean) {
        // Android's VPN permission can't be asked for later, in the background.
        val question = if (on) VpnService.prepare(this) else null
        if (question != null) vpnPermission.launch(question) else setWifiAuto(on)
    }

    private fun setWifiAuto(on: Boolean) {
        settings.wifiAutoConnect = on
        WifiAutoConnect.ignoreCurrent(app)
        wifiSwitch?.let { sync(it, on) }
        WifiAutoConnect.sync(app)
    }

    private fun trustedSummary(): String {
        val names = settings.trustedWifi
        return if (names.isEmpty()) getString(R.string.trusted_none) else names.sorted().joinToString(", ")
    }

    /** Untick to remove; the current Wi-Fi can be added. Android shows a Wi-Fi's name only to apps with location permission. */
    private fun showTrusted() {
        if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.trusted_title)
                .setMessage(R.string.trusted_why)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.continue_button) { _, _ ->
                    locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }
                .show()
            return
        }
        val current = WifiAutoConnect.ssid(this)
        val names = (settings.trustedWifi + listOfNotNull(current)).sorted()
        val b = MaterialAlertDialogBuilder(this).setTitle(R.string.trusted_title).setNegativeButton(R.string.cancel, null)
        if (names.isEmpty()) {
            b.setMessage(R.string.trusted_no_wifi)
        } else {
            val picked = settings.trustedWifi.toMutableSet()
            b.setMultiChoiceItems(
                names.map { if (it == current) getString(R.string.trusted_current, it) else it }.toTypedArray(),
                names.map { it in picked }.toBooleanArray(),
            ) { _, i, on -> if (on) picked += names[i] else picked -= names[i] }
            b.setPositiveButton(R.string.ok) { _, _ ->
                settings.trustedWifi = picked
                trustedSubtitle?.text = trustedSummary()
                if (picked.isNotEmpty()) askBackgroundLocation()
            }
        }
        b.show()
    }

    /** Networks are joined while the app is closed; without "all the time" every Wi-Fi would look unknown then. */
    private fun askBackgroundLocation() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || hasPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.trusted_title)
            .setMessage(R.string.trusted_background)
            .setNegativeButton(R.string.update_later, null)
            .setPositiveButton(R.string.continue_button) { _, _ -> backgroundLocation.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }
            .show()
    }

    private fun onLockToggle(on: Boolean) {
        if (!on) {
            settings.appLock = false
        } else {
            // Stays off until the fingerprint or PIN worked once.
            lockSwitch?.let { sync(it, false) }
            if (!AppLock.available(this)) {
                Dialogs.message(this, getString(R.string.set_app_lock), getString(R.string.lock_unavailable))
                return
            }
            AppLock.ask(this) {
                app.lock.unlock()
                settings.appLock = true
                lockSwitch?.let { sync(it, true) }
            }
        }
    }

    private fun addWidget() {
        val manager = AppWidgetManager.getInstance(this)
        if (manager == null || !manager.isRequestPinAppWidgetSupported ||
            !manager.requestPinAppWidget(ComponentName(this, VpnWidget::class.java), null, null)
        ) {
            Dialogs.message(this, getString(R.string.set_widget), getString(R.string.widget_manual))
        }
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val sbm = getSystemService(StatusBarManager::class.java)
            sbm?.requestAddTileService(
                ComponentName(this, VpnTileService::class.java),
                getString(R.string.app_name),
                Icon.createWithResource(this, R.drawable.ic_shield_check),
                ContextCompat.getMainExecutor(this),
            ) { }
            if (sbm != null) return
        }
        Dialogs.message(this, getString(R.string.set_tile), getString(R.string.tile_manual))
    }

    private fun confirmDeleteAll() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_all_title)
            .setMessage(R.string.delete_all_body)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                lifecycleScope.launch {
                    if (app.vpn.state.value.phase != Phase.DISCONNECTED) app.vpn.disconnect()
                    withContext(Dispatchers.IO) { app.store.list().forEach { app.store.delete(it.id) } }
                    Toast.makeText(this@SettingsActivity, R.string.deleted_all, Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    // ------------------------------------------------------------------ labels

    private fun updateRowText(state: UpdateState): String = when (state) {
        is UpdateState.Available -> getString(R.string.update_row_available, state.release.version)
        is UpdateState.Downloading -> getString(R.string.update_row_downloading, state.release.version, (state.fraction * 100).toInt())
        is UpdateState.ReadyToInstall -> getString(R.string.update_row_ready, state.release.version)
        else -> getString(R.string.update_you_have, app.updates.currentVersion)
    }

    private fun splitSummary(): String {
        return if (settings.splitActive) Dialogs.splitSummary(this) else getString(R.string.set_split_sub_none)
    }

    private fun styleSubtitle(s: SurfaceStyle) = getString(
        when (s) {
            SurfaceStyle.CARBON -> R.string.style_carbon_sub
            SurfaceStyle.FLAT -> R.string.style_flat_sub
            SurfaceStyle.GLASS -> R.string.style_glass_sub
        },
    )

    private fun accentName(a: Accent) = when (a) {
        Accent.RED -> R.string.accent_red
        Accent.BLUE -> R.string.accent_blue
        Accent.OCEAN -> R.string.accent_ocean
        Accent.EMERALD -> R.string.accent_emerald
        Accent.AMBER -> R.string.accent_amber
        Accent.VIOLET -> R.string.accent_violet
        Accent.ROSE -> R.string.accent_rose
    }

    private fun dnsShort(d: DnsChoice) = when (d) {
        DnsChoice.PROFILE -> R.string.dns_profile
        DnsChoice.CLOUDFLARE -> R.string.dns_cloudflare
        DnsChoice.QUAD9 -> R.string.dns_quad9
        DnsChoice.GOOGLE -> R.string.dns_google
        DnsChoice.ADGUARD -> R.string.dns_adguard
    }

    // ------------------------------------------------------------------ builders

    private fun inflate(layout: Int, parent: ViewGroup): View = LayoutInflater.from(this).inflate(layout, parent, false)

    private fun marginBottom(v: View, dpValue: Int): ViewGroup.LayoutParams =
        (v.layoutParams as ViewGroup.MarginLayoutParams).apply { bottomMargin = dp(dpValue) }

    private fun section(@DrawableRes icon: Int, title: Int, fill: (LinearLayout) -> Unit) {
        val header = inflate(R.layout.item_section_title, content)
        header.findViewById<ImageView>(R.id.sectionIcon).setImageResource(icon)
        header.findViewById<TextView>(R.id.sectionTitle).setText(title)
        content.addView(header)
        val card = inflate(R.layout.item_settings_card, content)
        val inner = card.findViewById<LinearLayout>(R.id.cardContent)
        currentCard = inner
        fill(inner)
        content.addView(card)
    }

    private var currentCard: LinearLayout? = null

    /** Adds a setting row to the current card and returns it. */
    private fun row(@DrawableRes icon: Int, title: String, subtitle: String?): View {
        val card = currentCard!!
        val v = inflate(R.layout.item_setting, card)
        v.findViewById<View>(R.id.settingDivider).isVisible = card.isNotEmpty()
        v.findViewById<ImageView>(R.id.settingIcon).setImageResource(icon)
        v.findViewById<TextView>(R.id.settingTitle).text = title
        v.findViewById<TextView>(R.id.settingSubtitle).apply {
            text = subtitle
            isVisible = !subtitle.isNullOrEmpty()
        }
        card.addView(v)
        return v
    }

    private fun info(@DrawableRes icon: Int, title: String, subtitle: String) {
        row(icon, title, subtitle)
    }

    /** A tappable row with a chevron. Returns its subtitle so it can be refreshed. */
    private fun link(@DrawableRes icon: Int, title: String, subtitle: String, onClick: () -> Unit): TextView {
        val v = row(icon, title, subtitle)
        v.findViewById<View>(R.id.settingChevron).isVisible = true
        v.findViewById<View>(R.id.settingRow).apply {
            setBackgroundResource(rippleBackground())
            setOnClickListener { onClick() }
        }
        return v.findViewById(R.id.settingSubtitle)
    }

    private fun toggle(@DrawableRes icon: Int, title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        toggleSwitch(icon, title, subtitle, checked, onChange)
    }

    private fun toggleSwitch(@DrawableRes icon: Int, title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit): MaterialSwitch {
        val v = row(icon, title, subtitle)
        val sw = v.findViewById<MaterialSwitch>(R.id.settingSwitch)
        sw.isVisible = true
        sw.isChecked = checked
        sw.contentDescription = title
        // Also reached by TalkBack and keyboards, which never "press" the switch.
        sw.setOnCheckedChangeListener { _, isChecked -> if (!syncing) onChange(isChecked) }
        v.findViewById<View>(R.id.settingRow).apply {
            setBackgroundResource(rippleBackground())
            setOnClickListener { sw.toggle() }
        }
        return sw
    }

    private var syncing = false

    /** Moves a switch to match the saved setting, without counting as a tap. */
    private fun sync(sw: MaterialSwitch, on: Boolean) {
        syncing = true
        sw.isChecked = on
        syncing = false
    }

    private fun <T> choice(
        @DrawableRes icon: Int,
        title: String,
        subtitle: String?,
        options: List<Pair<T, String>>,
        selected: T,
        dotColor: ((T) -> Int)? = null,
        onPick: (T) -> Unit,
    ) {
        val v = row(icon, title, subtitle)
        val group = v.findViewById<ChipGroup>(R.id.settingChips)
        group.isVisible = true
        var current = selected
        for ((value, label) in options) {
            val chip = inflate(R.layout.item_choice_chip, group) as Chip
            chip.id = View.generateViewId()
            chip.text = if (dotColor != null && value == selected) "✓ $label" else label
            if (dotColor != null) {
                chip.chipIcon = ContextCompat.getDrawable(this, R.drawable.dot_color)?.mutate()
                chip.chipIconTint = ColorStateList.valueOf(dotColor(value))
                chip.isChipIconVisible = true
                chip.isCheckedIconVisible = false
            }
            group.addView(chip)
            chip.isChecked = value == selected
            chip.setOnClickListener {
                if (value != current) {
                    current = value
                    onPick(value)
                } else {
                    chip.isChecked = true
                }
            }
        }
    }

    private fun rippleBackground(): Int {
        val tv = android.util.TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
        return tv.resourceId
    }
}
