package com.akavpn.app.ui

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.Activity
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.format.Formatter
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.PopupWindow
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.akavpn.app.R
import com.akavpn.app.config.ImportResult
import com.akavpn.app.config.ProfileValidator
import com.akavpn.app.data.DnsChoice
import com.akavpn.app.data.Profile
import com.akavpn.app.data.SplitMode
import com.akavpn.app.data.ThemeMode
import com.akavpn.app.system.Ping
import com.akavpn.app.system.VpnWidget
import com.akavpn.app.update.UpdateState
import com.akavpn.app.vpn.KillSwitch
import com.akavpn.app.vpn.Phase
import com.akavpn.app.vpn.VpnUiState
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.zxing.client.android.Intents
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class MainActivity : BaseActivity() {

    // Pages
    private lateinit var pageHome: View
    private lateinit var pageProfiles: View
    private lateinit var pageHelp: View
    private lateinit var bottomNav: BottomNavigationView

    // Home
    private lateinit var welcomeCard: View
    private lateinit var heroCard: View
    private lateinit var profileCard: View
    private lateinit var sessionCard: View
    private lateinit var protectionCard: View
    private lateinit var errorCard: View
    private lateinit var errorText: TextView
    private lateinit var statusDot: View
    private lateinit var statusPill: TextView
    private lateinit var statusTitle: TextView
    private lateinit var statusDetail: TextView
    private lateinit var powerButton: View
    private lateinit var ring: View
    private lateinit var ringFill: View
    private lateinit var ringHalo: View
    private lateinit var ringIcon: ImageView
    private lateinit var timerText: TextView
    private lateinit var connectButton: MaterialButton
    private lateinit var pauseButton: MaterialButton
    private lateinit var pingButton: MaterialButton
    private lateinit var speedGraph: SpeedGraphView
    private lateinit var speedReceived: TextView
    private lateinit var speedSent: TextView
    private lateinit var profileName: TextView
    private lateinit var serverChip: TextView
    private lateinit var ipv6Chip: TextView
    private lateinit var statReply: Stat
    private lateinit var statDown: Stat
    private lateinit var statUp: Stat
    private lateinit var rowKillSwitch: Row
    private lateinit var rowSplit: Row
    private lateinit var rowDns: Row

    // Profiles
    private lateinit var profileList: LinearLayout

    private var profiles: List<Profile> = emptyList()
    private var pendingConnectId: String? = null
    private var pendingAutoConnect = false
    private var autoCheckJob: Job? = null
    private lateinit var updateDialogs: UpdateDialogs
    private var pulse: ObjectAnimator? = null
    private var lastPhase: Phase? = null

    private class Stat(root: View, @DrawableRes icon: Int, label: String) {
        val value: TextView = root.findViewById(R.id.statValue)

        init {
            root.findViewById<ImageView>(R.id.statIcon).setImageResource(icon)
            root.findViewById<TextView>(R.id.statLabel).text = label
        }
    }

    private class Row(val root: View, @DrawableRes icon: Int, title: String, onClick: () -> Unit) {
        val value: TextView = root.findViewById(R.id.rowValue)

        init {
            root.findViewById<ImageView>(R.id.rowIcon).setImageResource(icon)
            root.findViewById<TextView>(R.id.rowTitle).text = title
            root.setOnClickListener { onClick() }
        }
    }

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importFrom(uri)
    }

    private val scanner = registerForActivityResult(ScanContract()) { result ->
        if (result.originalIntent?.hasExtra(Intents.Scan.MISSING_CAMERA_PERMISSION) == true) {
            showMessage(getString(R.string.qr_scan), getString(R.string.qr_no_camera))
        }
        result.contents?.let { importText(it, getString(R.string.scanned_profile_name), fromClipboard = false) }
    }

    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = pendingConnectId
        pendingConnectId = null
        if (result.resultCode == Activity.RESULT_OK && id != null) {
            app.vpn.connect(id)
        } else if (result.resultCode != Activity.RESULT_OK) {
            showMessage(
                getString(R.string.perm_title),
                getString(R.string.perm_body),
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingConnectId = savedInstanceState?.getString(KEY_PENDING_CONNECT)
        updateDialogs = UpdateDialogs(this, app.updates)
        setContentView(R.layout.activity_main)
        bindViews()
        applySurfaces(findViewById(R.id.root))
        applyInsets()
        setUpNavigation(savedInstanceState?.getInt(KEY_PAGE) ?: pageFor(intent) ?: R.id.nav_home)
        setUpHelpCards()
        pendingAutoConnect = savedInstanceState == null && settings.autoConnect

        findViewById<View>(R.id.importFirstButton).setOnClickListener { openPicker() }
        findViewById<View>(R.id.importMoreButton).setOnClickListener { openPicker() }
        findViewById<View>(R.id.importLinkButton).setOnClickListener { openPicker() }
        findViewById<View>(R.id.pasteFirstButton).setOnClickListener { importFromClipboard() }
        findViewById<View>(R.id.pasteMoreButton).setOnClickListener { importFromClipboard() }
        findViewById<View>(R.id.howToButton).setOnClickListener { showHowTo() }
        findViewById<View>(R.id.howToButton2).setOnClickListener { showHowTo() }
        findViewById<View>(R.id.changeProfileButton).setOnClickListener { bottomNav.selectedItemId = R.id.nav_profiles }
        findViewById<View>(R.id.chooseServerButton).setOnClickListener { bottomNav.selectedItemId = R.id.nav_profiles }
        findViewById<View>(R.id.helpButton).setOnClickListener { bottomNav.selectedItemId = R.id.nav_help }
        findViewById<View>(R.id.moreButton).setOnClickListener { openOverflow() }
        findViewById<View>(R.id.qrFirstButton).setOnClickListener { scanQr() }
        findViewById<View>(R.id.qrMoreButton).setOnClickListener { scanQr() }
        findViewById<View>(R.id.usageButton).setOnClickListener { startActivity(Intent(this, UsageActivity::class.java)) }
        pingButton.setOnClickListener { testServers() }
        pauseButton.setOnClickListener { onPauseButton() }
        connectButton.setOnClickListener { onConnectButton(it) }
        powerButton.setOnClickListener { onConnectButton(it) }

        // Once after an update: what's new in this version.
        if (savedInstanceState == null) {
            app.updates.updatedTo?.let {
                app.updates.dismissUpdatedNotice()
                UpdateDialogs.updatedNotice(this, it)
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { app.vpn.state.collect { render(it) } }
                // A new version found by the automatic check; one found in Settings is shown there.
                launch {
                    combine(app.updates.state, app.updates.offered) { state, offered -> state to offered }.collect { (state, offered) ->
                        when {
                            !offered -> updateDialogs.close()
                            state is UpdateState.Idle -> app.updates.dismissOffer()
                            else -> updateDialogs.render(state)
                        }
                    }
                }
                // Refresh the timer and "last reply x seconds ago" even when nothing else changes.
                launch {
                    while (true) {
                        delay(1_000)
                        app.vpn.resumeIfDue()
                        render(app.vpn.state.value)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pageFor(intent)?.let { bottomNav.selectedItemId = it }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_PAGE, bottomNav.selectedItemId)
        // Rotating while Android asks for VPN permission must not lose what to connect.
        outState.putString(KEY_PENDING_CONNECT, pendingConnectId)
    }

    override fun onStart() {
        super.onStart()
        reloadProfiles()
    }

    override fun onStop() {
        super.onStop()
        updateDialogs.close()
        pulse?.cancel()
        pulse = null
        lastPhase = null
    }

    override fun onResume() {
        super.onResume()
        // Back from Android's "Install unknown apps" switch.
        app.updates.onResume()
    }

    // ------------------------------------------------------------------ setup

    private fun pageFor(intent: Intent?): Int? = when (intent?.getStringExtra(EXTRA_PAGE)) {
        PAGE_HELP -> R.id.nav_help
        PAGE_PROFILES -> R.id.nav_profiles
        PAGE_HOME -> R.id.nav_home
        else -> null
    }

    private fun bindViews() {
        pageHome = findViewById(R.id.pageHome)
        pageProfiles = findViewById(R.id.pageProfiles)
        pageHelp = findViewById(R.id.pageHelp)
        bottomNav = findViewById(R.id.bottomNav)

        welcomeCard = findViewById(R.id.welcomeCard)
        heroCard = findViewById(R.id.heroCard)
        profileCard = findViewById(R.id.profileCard)
        sessionCard = findViewById(R.id.sessionCard)
        protectionCard = findViewById(R.id.protectionCard)
        errorCard = findViewById(R.id.errorCard)
        errorText = findViewById(R.id.errorText)
        statusDot = findViewById(R.id.statusDot)
        statusPill = findViewById(R.id.statusPill)
        statusTitle = findViewById(R.id.statusTitle)
        statusDetail = findViewById(R.id.statusDetail)
        powerButton = findViewById(R.id.powerButton)
        ring = findViewById(R.id.ring)
        ringFill = findViewById(R.id.ringFill)
        ringHalo = findViewById(R.id.ringHalo)
        ringIcon = findViewById(R.id.ringIcon)
        timerText = findViewById(R.id.timerText)
        connectButton = findViewById(R.id.connectButton)
        pauseButton = findViewById(R.id.pauseButton)
        pingButton = findViewById(R.id.pingButton)
        speedGraph = findViewById(R.id.speedGraph)
        speedReceived = findViewById(R.id.speedReceived)
        speedSent = findViewById(R.id.speedSent)
        profileName = findViewById(R.id.profileName)
        serverChip = findViewById(R.id.serverChip)
        ipv6Chip = findViewById(R.id.ipv6Chip)
        statReply = Stat(findViewById(R.id.statReply), R.drawable.ic_schedule, getString(R.string.last_reply))
        statDown = Stat(findViewById(R.id.statDown), R.drawable.ic_arrow_down, getString(R.string.downloaded))
        statUp = Stat(findViewById(R.id.statUp), R.drawable.ic_arrow_up, getString(R.string.uploaded))
        rowKillSwitch = Row(findViewById(R.id.rowKillSwitch), R.drawable.ic_shield_check, getString(R.string.row_killswitch)) {
            Dialogs.killSwitch(this)
        }
        rowSplit = Row(findViewById(R.id.rowSplit), R.drawable.ic_split, getString(R.string.row_split)) { openSplitTunnel() }
        rowDns = Row(findViewById(R.id.rowDns), R.drawable.ic_dns, getString(R.string.row_dns)) {
            Dialogs.dns(this) { renderProtection() }
        }

        profileList = findViewById(R.id.profileList)
    }

    private fun applyInsets() {
        val topBar = findViewById<View>(R.id.topBar)
        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            topBar.updatePadding(top = bars.top)
            root.updatePadding(left = bars.left, right = bars.right)
            insets // BottomNavigationView pads itself for the navigation bar.
        }
    }

    private fun setUpNavigation(initial: Int) {
        bottomNav.backgroundTintList = ColorStateList.valueOf(
            if (settings.theme == ThemeMode.AMOLED) color(R.color.bg_black) else color(R.color.surface_nav),
        )
        bottomNav.setOnItemSelectedListener { item ->
            pageHome.isVisible = item.itemId == R.id.nav_home
            pageProfiles.isVisible = item.itemId == R.id.nav_profiles
            pageHelp.isVisible = item.itemId == R.id.nav_help
            true
        }
        bottomNav.selectedItemId = initial
    }

    private fun setUpHelpCards() {
        helpCard(R.id.helpHowTo, R.drawable.ic_file_add, R.string.howto_title, R.string.howto_body, R.string.open_proton) {
            Dialogs.openUrl(this, "https://account.protonvpn.com/downloads")
        }
        helpCard(R.id.helpKillSwitch, R.drawable.ic_shield_check, R.string.killswitch_title, R.string.killswitch_body, R.string.open_vpn_settings) {
            Dialogs.openVpnSettings(this)
        }
        helpCard(R.id.helpLeakTest, R.drawable.ic_globe, R.string.leaktest_title, R.string.leaktest_body, R.string.open_leak_test) {
            Dialogs.openUrl(this, LEAK_TEST_URL)
        }
        helpCard(R.id.helpPrivacy, R.drawable.ic_lock, R.string.privacy_title, R.string.privacy_note, null, null)
    }

    private fun helpCard(id: Int, @DrawableRes icon: Int, @StringRes title: Int, @StringRes body: Int, @StringRes action: Int?, onAction: (() -> Unit)?) {
        val card = findViewById<View>(id)
        card.findViewById<ImageView>(R.id.helpIcon).setImageResource(icon)
        card.findViewById<TextView>(R.id.helpTitle).setText(title)
        card.findViewById<TextView>(R.id.helpBody).setText(body)
        val button = card.findViewById<MaterialButton>(R.id.helpAction)
        if (action != null && onAction != null) {
            button.setText(action)
            button.isVisible = true
            button.setOnClickListener { onAction() }
        }
    }

    /** The ⋮ menu with everything a VPN app needs one tap away. */
    @VisibleForTesting
    internal fun openOverflow(): PopupWindow = OverflowMenu(this).show(
        findViewById(R.id.moreButton),
        listOf(
            listOf(
                OverflowMenu.Entry(R.drawable.ic_settings, R.string.menu_settings, highlight = true) { openSettings() },
                OverflowMenu.Entry(R.drawable.ic_list, R.string.menu_profiles) { bottomNav.selectedItemId = R.id.nav_profiles },
            ),
            listOf(
                OverflowMenu.Entry(R.drawable.ic_file_add, R.string.menu_import_file) { openPicker() },
                OverflowMenu.Entry(R.drawable.ic_clipboard, R.string.menu_paste) { importFromClipboard() },
                OverflowMenu.Entry(R.drawable.ic_qr, R.string.qr_scan) { scanQr() },
            ),
            listOf(
                OverflowMenu.Entry(R.drawable.ic_split, R.string.menu_split) { openSplitTunnel() },
                OverflowMenu.Entry(R.drawable.ic_shield_check, R.string.menu_killswitch) { Dialogs.killSwitch(this) },
                OverflowMenu.Entry(R.drawable.ic_dns, R.string.menu_dns) { Dialogs.dns(this) { renderProtection() } },
                OverflowMenu.Entry(R.drawable.ic_chart, R.string.usage_title) { startActivity(Intent(this, UsageActivity::class.java)) },
                OverflowMenu.Entry(R.drawable.ic_globe, R.string.menu_leak) { Dialogs.openUrl(this, LEAK_TEST_URL) },
            ),
            listOf(
                OverflowMenu.Entry(R.drawable.ic_help, R.string.menu_help) { bottomNav.selectedItemId = R.id.nav_help },
                OverflowMenu.Entry(R.drawable.ic_info, R.string.menu_about) { Dialogs.about(this) },
            ),
        ),
    )

    private fun openSettings() = startActivity(Intent(this, SettingsActivity::class.java))

    private fun openSplitTunnel() = startActivity(Intent(this, SplitTunnelActivity::class.java))

    // ------------------------------------------------------------------ profiles

    private fun reloadProfiles() {
        lifecycleScope.launch {
            profiles = withContext(Dispatchers.IO) { app.store.list() }
            val selected = withContext(Dispatchers.IO) { app.store.selectedId }
            val empty = profiles.isEmpty()
            VpnWidget.update(app)
            welcomeCard.isVisible = empty
            pingButton.isVisible = !empty
            heroCard.isVisible = !empty
            profileCard.isVisible = !empty
            protectionCard.isVisible = !empty

            profileList.removeAllViews()
            val accent = themeColor(androidx.appcompat.R.attr.colorPrimary)
            for (p in profiles) {
                val row = LayoutInflater.from(this@MainActivity).inflate(R.layout.item_profile, profileList, false) as MaterialCardView
                val isSelected = p.id == selected
                row.findViewById<TextView>(R.id.profileName).text = p.name
                FlagDrawable.show(row.findViewById(R.id.profileFlag), p)
                row.findViewById<TextView>(R.id.profileServer).text = getString(
                    R.string.profile_subtitle,
                    p.server,
                    getString(if (p.ipv6Supported) R.string.ipv6_carried else R.string.ipv6_blocked),
                ) + pingText(p)
                row.findViewById<ImageView>(R.id.profileCheck).apply {
                    setImageResource(if (isSelected) R.drawable.ic_check_circle else R.drawable.ic_radio_off)
                    imageTintList = ColorStateList.valueOf(if (isSelected) accent else color(R.color.text_secondary))
                }
                row.isChecked = isSelected
                row.strokeColor = if (isSelected) accent else color(R.color.surface_chip_stroke)
                row.contentDescription = "${p.name}, ${p.server}, " + getString(if (isSelected) R.string.selected_desc else R.string.not_selected_desc)
                row.setOnClickListener { selectProfile(p) }
                row.findViewById<MaterialButton>(R.id.profileMore).apply {
                    contentDescription = getString(R.string.profile_options, p.name)
                    setOnClickListener { showProfileMenu(it, p) }
                }
                profileList.addView(row)
            }
            render(app.vpn.state.value)
            maybeAutoConnect()
            autoCheckForUpdates()
        }
    }

    /** Waits until the VPN is on or off: while it connects, nothing gets through and the check would fail. */
    private fun autoCheckForUpdates() {
        if (autoCheckJob?.isActive == true) return
        autoCheckJob = lifecycleScope.launch {
            app.vpn.state.first { it.phase == Phase.CONNECTED || it.phase == Phase.DISCONNECTED }
            app.updates.autoCheck { settings.autoUpdateCheck }
        }
    }

    private fun maybeAutoConnect() {
        if (!pendingAutoConnect) return
        pendingAutoConnect = false
        val p = selectedProfile() ?: return
        // Only when Android already granted VPN permission; never pop a dialog by surprise.
        val s = app.vpn.state.value
        if (s.phase == Phase.DISCONNECTED && s.pausedUntilEpochMillis == 0L && VpnService.prepare(this) == null) app.vpn.connect(p.id)
    }

    private fun selectedProfile(): Profile? {
        val id = app.store.selectedId
        return profiles.firstOrNull { it.id == id }
    }

    private fun selectProfile(p: Profile) {
        app.store.selectedId = p.id
        val s = app.vpn.state.value
        // Switching while connected: move the VPN over to the newly selected profile.
        if (s.phase != Phase.DISCONNECTED && s.profileId != p.id) startVpn(p.id)
        reloadProfiles()
    }

    private fun showProfileMenu(anchor: View, p: Profile) {
        PopupMenu(this, anchor).apply {
            menu.add(R.string.rename).setOnMenuItemClickListener { rename(p); true }
            menu.add(R.string.delete).setOnMenuItemClickListener { confirmDelete(p); true }
            show()
        }
    }

    private fun rename(p: Profile) {
        val view = layoutInflater.inflate(R.layout.dialog_rename, null)
        val field = view.findViewById<EditText>(R.id.renameField)
        field.setText(p.name)
        field.setSelection(field.length())
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.rename)
            .setMessage(R.string.rename_hint)
            .setView(view)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val name = field.text.toString().trim()
                if (name.isEmpty() || name == p.name) return@setPositiveButton
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { app.store.rename(p.id, name) }
                    reloadProfiles()
                }
            }
            .show()
    }

    // ------------------------------------------------------------------ speed test

    /** Last results by server address; null = no answer. Kept while the app runs. */
    private fun pingText(p: Profile): String {
        if (p.server !in pings) return ""
        return "\n" + (pings[p.server]?.let { getString(R.string.ping_ms, it) } ?: getString(R.string.ping_none))
    }

    private fun testServers() {
        if (app.vpn.state.value.phase != Phase.DISCONNECTED) {
            showMessage(getString(R.string.ping_test), getString(R.string.ping_disconnect_first))
            return
        }
        pingButton.isEnabled = false
        pingButton.setText(R.string.ping_testing)
        lifecycleScope.launch {
            try {
                val results = Ping.all(profiles.map { it.server })
                // Connected meanwhile: these times went through the VPN and mean nothing.
                if (app.vpn.state.value.phase != Phase.DISCONNECTED) return@launch
                pings.putAll(results)
                reloadProfiles()
                offerFastest()
            } finally {
                pingButton.isEnabled = true
                pingButton.setText(R.string.ping_test)
            }
        }
    }

    private fun offerFastest() {
        val best = profiles.filter { pings[it.server] != null }.minByOrNull { pings[it.server]!! }
        when {
            best == null -> showMessage(getString(R.string.ping_test), getString(R.string.ping_all_silent))
            profiles.size > 1 && best.id != app.store.selectedId -> MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ping_fastest_title)
                .setMessage(getString(R.string.ping_fastest_body, best.name, pings[best.server]))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ping_use) { _, _ -> selectProfile(best) }
                .show()
        }
    }

    // ------------------------------------------------------------------ pause

    private fun onPauseButton() {
        if (app.vpn.state.value.phase != Phase.CONNECTED) {
            app.vpn.disconnect() // Paused: stay off.
            return
        }
        val choices = listOf(5, 15, 60)
        val lockdown = app.vpn.state.value.killSwitch == KillSwitch.ON
        MaterialAlertDialogBuilder(this)
            .setTitle(if (lockdown) R.string.pause_title_lockdown else R.string.pause_title)
            .setItems(choices.map { getString(R.string.pause_minutes, it) }.toTypedArray()) { _, i ->
                if (app.vpn.state.value.phase == Phase.CONNECTED) app.vpn.pause(choices[i])
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmDelete(p: Profile) {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.delete_profile_title, p.name))
            .setMessage(R.string.delete_profile_body)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                app.vpn.onProfileDeleted(p.id)
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { app.store.delete(p.id) }
                    reloadProfiles()
                }
            }
            .show()
    }

    // ------------------------------------------------------------------ import

    private fun scanQr() {
        app.vpn.clearError()
        scanner.launch(
            ScanOptions()
                .setCaptureActivity(QrScanActivity::class.java)
                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setPrompt(getString(R.string.qr_prompt))
                .setBeepEnabled(false)
                .setOrientationLocked(false),
        )
    }

    private fun openPicker() {
        app.vpn.clearError()
        // .conf files have no standard file type, so allow any file and validate it ourselves.
        pickFile.launch(arrayOf("*/*"))
    }

    private sealed interface ImportOutcome {
        data class Saved(val profile: Profile, val notes: List<String>, @StringRes val message: Int = R.string.import_done_file) : ImportOutcome
        data class Rejected(val title: String, val detail: String) : ImportOutcome
    }

    private fun importFrom(uri: Uri) = runImport {
        val bytes = readLimited(uri)
            ?: return@runImport ImportOutcome.Rejected(getString(R.string.import_open_title), getString(R.string.import_open_body))
        when (val result = ProfileValidator.validate(bytes)) {
            is ImportResult.Invalid -> ImportOutcome.Rejected(result.problem.title, result.problem.detail)
            is ImportResult.Valid -> ImportOutcome.Saved(app.store.add(displayName(uri), result), result.notes)
        }
    }

    /** Imports a WireGuard config copied as text (for example from a provider's web page). */
    private fun importFromClipboard() {
        app.vpn.clearError()
        val clip = getSystemService(ClipboardManager::class.java)?.primaryClip
        val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text?.toString() else null
        if (text.isNullOrBlank()) {
            showMessage(getString(R.string.paste_empty_title), getString(R.string.paste_empty_body))
            return
        }
        importText(text, getString(R.string.pasted_profile_name), fromClipboard = true)
    }

    private fun importText(text: String, name: String, fromClipboard: Boolean) {
        runImport {
            if (text.length > ProfileValidator.MAX_FILE_BYTES) {
                return@runImport ImportOutcome.Rejected(getString(R.string.import_long_title), getString(R.string.import_long_body))
            }
            when (val result = ProfileValidator.validate(text)) {
                is ImportResult.Invalid -> ImportOutcome.Rejected(result.problem.title, result.problem.detail)
                is ImportResult.Valid -> {
                    val saved = app.store.add(name, result)
                    ImportOutcome.Saved(saved, result.notes, if (fromClipboard) (if (clearClipboard()) R.string.import_done_clipboard else R.string.import_done_file) else R.string.import_done_qr)
                }
            }
        }
    }

    /** The copied configuration holds the private key: don't leave it where other apps can paste it. */
    private fun clearClipboard(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        return runCatching { getSystemService(ClipboardManager::class.java).clearPrimaryClip() }.isSuccess
    }

    private fun runImport(work: suspend () -> ImportOutcome) {
        lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    work()
                } catch (e: Exception) {
                    ImportOutcome.Rejected(
                        getString(R.string.import_failed_title),
                        getString(R.string.import_failed_body, e.message ?: e.javaClass.simpleName),
                    )
                }
            }
            when (outcome) {
                is ImportOutcome.Rejected -> showMessage(getString(R.string.import_rejected, outcome.title), outcome.detail)
                is ImportOutcome.Saved -> {
                    val notes = if (outcome.notes.isEmpty()) "" else "\n\n" + getString(R.string.import_notes) + "\n• " + outcome.notes.joinToString("\n• ")
                    showMessage(
                        getString(R.string.import_done_title),
                        getString(outcome.message, outcome.profile.name) + notes,
                    )
                    bottomNav.selectedItemId = R.id.nav_home
                }
            }
            reloadProfiles()
        }
    }

    /** Reads at most MAX_FILE_BYTES + 1 bytes, so a huge file can't exhaust memory. */
    private fun readLimited(uri: Uri): ByteArray? =
        contentResolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(ProfileValidator.MAX_FILE_BYTES + 1)
            var total = 0
            while (total < buf.size) {
                val n = input.read(buf, total, buf.size - total)
                if (n < 0) break
                total += n
            }
            buf.copyOf(total)
        }

    private fun displayName(uri: Uri): String {
        var name: String? = null
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) name = c.getString(0)
        }
        return (name ?: "VPN profile")
            .removeSuffix(".conf").removeSuffix(".CONF")
            .replace(Regex("[\\p{Cntrl}]"), "")
            .take(40)
            .trim()
    }

    // ------------------------------------------------------------------ connect

    private fun onConnectButton(source: View) {
        val s = app.vpn.state.value
        if (settings.haptics) {
            source.performHapticFeedback(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY,
            )
        }
        if (s.phase == Phase.DISCONNECTED) {
            val p = selectedProfile() ?: return
            startVpn(p.id)
        } else if (s.phase != Phase.DISCONNECTING) {
            app.vpn.disconnect()
        }
    }

    private fun startVpn(profileId: String) {
        app.vpn.clearError()
        val permissionIntent = VpnService.prepare(this)
        if (permissionIntent != null) {
            pendingConnectId = profileId
            vpnPermission.launch(permissionIntent)
        } else {
            app.vpn.connect(profileId)
        }
    }

    // ------------------------------------------------------------------ rendering

    private data class Look(
        @ColorRes val color: Int,
        val pill: String,
        val title: String,
        val detail: String,
        @DrawableRes val icon: Int,
    )

    private fun renderProtection() {
        rowSplit.value.text = Dialogs.splitSummary(this)
        rowDns.value.text = Dialogs.dnsLabel(this, settings.dns)
        // Android only tells while the VPN runs; otherwise say what it is for.
        rowKillSwitch.value.setText(
            when (app.vpn.state.value.killSwitch) {
                KillSwitch.ON -> R.string.killswitch_on
                KillSwitch.ALWAYS_ON_ONLY -> R.string.killswitch_partly
                KillSwitch.OFF -> R.string.killswitch_off
                KillSwitch.UNKNOWN -> R.string.row_killswitch_value
            },
        )
    }

    private fun render(s: VpnUiState) {
        errorCard.isVisible = s.error != null && profiles.isNotEmpty()
        errorText.text = s.error
        if (profiles.isEmpty()) return
        renderProtection()

        val shown = profiles.firstOrNull { it.id == s.profileId && s.phase != Phase.DISCONNECTED } ?: selectedProfile()
        if (shown != null) {
            profileName.text = shown.name
            FlagDrawable.show(findViewById(R.id.currentFlag), shown)
            serverChip.text = shown.server
            ipv6Chip.setText(if (shown.ipv6Supported) R.string.ipv6_carried else R.string.ipv6_blocked)
            ipv6Chip.setCompoundDrawablesRelativeWithIntrinsicBounds(
                if (shown.ipv6Supported) R.drawable.ic_check_circle else R.drawable.ic_block, 0, 0, 0,
            )
        }

        val now = System.currentTimeMillis()
        val seconds = ((now - s.lastHandshakeEpochMillis) / 1000).coerceAtLeast(0).toInt()
        val lastReply = when {
            s.lastHandshakeEpochMillis <= 0 -> "—"
            seconds < 60 -> getString(R.string.seconds_ago, seconds)
            else -> getString(R.string.minutes_ago, seconds / 60)
        }

        val dnsNote = if (settings.dns == DnsChoice.PROFILE) "" else " " + getString(R.string.dns_note, "${Dialogs.dnsLabel(this, settings.dns).substringBefore(" ·")}")
        val look = when (s.phase) {
            Phase.DISCONNECTED -> if (s.pausedUntilEpochMillis > 0) {
                Look(
                    R.color.status_wait, getString(R.string.pill_not_protected), getString(R.string.paused),
                    getString(R.string.paused_detail, formatDuration(s.pausedUntilEpochMillis - now)), R.drawable.ic_pause,
                )
            } else {
                Look(
                    R.color.status_off, getString(R.string.pill_not_protected), getString(R.string.title_off),
                    getString(if (s.error != null) R.string.detail_failed else R.string.detail_off), R.drawable.ic_power,
                )
            }
            Phase.CONNECTING -> if (s.reconnecting) {
                Look(
                    R.color.status_wait, getString(R.string.pill_reconnecting), getString(R.string.title_connecting),
                    getString(R.string.detail_reconnecting, lastReply), R.drawable.ic_shield,
                )
            } else if (s.starting) {
                Look(
                    R.color.status_wait, getString(R.string.pill_starting), getString(R.string.title_connecting),
                    getString(R.string.detail_starting), R.drawable.ic_shield,
                )
            } else {
                Look(
                    R.color.status_wait, getString(R.string.pill_waiting, s.waitingSeconds), getString(R.string.title_connecting),
                    getString(R.string.detail_waiting), R.drawable.ic_shield,
                )
            }
            Phase.CONNECTED -> Look(
                R.color.status_on, getString(R.string.pill_protected), getString(R.string.title_on),
                getString(
                    when {
                        !settings.splitActive -> R.string.detail_on
                        settings.splitMode == SplitMode.ONLY -> R.string.detail_on_only
                        else -> R.string.detail_on_split
                    },
                ) + dnsNote,
                R.drawable.ic_shield_check,
            )
            Phase.DISCONNECTING -> Look(R.color.status_off, getString(R.string.pill_disconnecting), getString(R.string.title_disconnecting), "", R.drawable.ic_shield)
        }

        val c = color(look.color)
        statusDot.background.mutate().setTint(c)
        statusPill.text = look.pill
        statusPill.setTextColor(c)
        statusTitle.text = look.title
        statusDetail.text = look.detail
        statusDetail.isVisible = look.detail.isNotEmpty()
        (ring.background.mutate() as GradientDrawable).setStroke(dp(5), c)
        (ringFill.background.mutate() as GradientDrawable).setColor(withAlpha(c, 0.14f))
        (ringHalo.background.mutate() as GradientDrawable).setColor(withAlpha(c, 0.28f))
        ringIcon.setImageResource(look.icon)
        ringIcon.imageTintList = ColorStateList.valueOf(c)
        powerButton.contentDescription = getString(if (s.phase == Phase.DISCONNECTED) R.string.power_desc_connect else R.string.power_desc_disconnect)
        powerButton.isEnabled = s.phase != Phase.DISCONNECTING && shown != null
        updatePulse(s.phase)

        timerText.isVisible = s.connectedSinceEpochMillis > 0 && s.phase != Phase.DISCONNECTED
        if (timerText.isVisible) timerText.text = formatDuration(now - s.connectedSinceEpochMillis)

        // Primary action: accent "Connect"; quiet dark-red "Disconnect"/"Cancel".
        if (s.phase == Phase.DISCONNECTED) {
            connectButton.setText(if (s.pausedUntilEpochMillis > 0) R.string.resume_now else R.string.connect)
            connectButton.backgroundTintList = ColorStateList.valueOf(themeColor(androidx.appcompat.R.attr.colorPrimary))
            connectButton.setTextColor(themeColor(com.google.android.material.R.attr.colorOnPrimary))
            connectButton.iconTint = ColorStateList.valueOf(themeColor(com.google.android.material.R.attr.colorOnPrimary))
            connectButton.strokeWidth = 0
            connectButton.isEnabled = shown != null
        } else {
            connectButton.setText(if (s.phase == Phase.CONNECTING && !s.reconnecting) R.string.cancel_connecting else R.string.disconnect)
            connectButton.backgroundTintList = ColorStateList.valueOf(color(R.color.danger_bg))
            connectButton.setTextColor(color(R.color.status_error))
            connectButton.iconTint = ColorStateList.valueOf(color(R.color.status_error))
            connectButton.strokeColor = ColorStateList.valueOf(color(R.color.danger_stroke))
            connectButton.strokeWidth = dp(1)
            connectButton.isEnabled = s.phase != Phase.DISCONNECTING
        }

        // "Pause" while protected; while paused, a way to stay disconnected.
        val paused = s.pausedUntilEpochMillis > 0 && s.phase == Phase.DISCONNECTED
        pauseButton.isVisible = s.phase == Phase.CONNECTED || paused
        pauseButton.setText(if (paused) R.string.pause_stop else R.string.pause_vpn)
        pauseButton.setIconResource(if (paused) R.drawable.ic_power else R.drawable.ic_pause)

        val showSession = s.phase == Phase.CONNECTED || (s.phase == Phase.CONNECTING && s.reconnecting)
        sessionCard.isVisible = showSession
        if (showSession) {
            statReply.value.text = lastReply
            val speeds = app.vpn.speeds.value
            speedGraph.show(speeds)
            fun speed(bytes: Long) = getString(R.string.speed_value, Formatter.formatShortFileSize(this, bytes))
            speedReceived.text = getString(R.string.legend_received, speed(speeds.lastOrNull()?.rx ?: 0))
            speedSent.text = getString(R.string.legend_sent, speed(speeds.lastOrNull()?.tx ?: 0))
            statDown.value.text = Formatter.formatShortFileSize(this, s.rxBytes)
            statUp.value.text = Formatter.formatShortFileSize(this, s.txBytes)
        }
    }

    /** Soft pulsing halo while connecting; still otherwise. */
    private fun updatePulse(phase: Phase) {
        if (phase == lastPhase) return
        lastPhase = phase
        pulse?.cancel()
        pulse = null
        ringHalo.alpha = if (phase == Phase.CONNECTED) 0.35f else 0f
        ringHalo.scaleX = if (phase == Phase.CONNECTED) 1f else HALO_MIN
        ringHalo.scaleY = ringHalo.scaleX
        if (phase == Phase.CONNECTING) {
            pulse = ObjectAnimator.ofPropertyValuesHolder(
                ringHalo,
                PropertyValuesHolder.ofFloat(View.SCALE_X, HALO_MIN, 1f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, HALO_MIN, 1f),
                PropertyValuesHolder.ofFloat(View.ALPHA, 0.9f, 0f),
            ).apply {
                duration = 1_400
                repeatCount = ValueAnimator.INFINITE
                start()
            }
        }
    }

    private fun color(@ColorRes id: Int) = ContextCompat.getColor(this, id)
    private fun withAlpha(color: Int, alpha: Float) = (color and 0x00FFFFFF) or ((alpha * 255).toInt() shl 24)

    private fun showMessage(title: String, message: String) = Dialogs.message(this, title, message)

    private fun showHowTo() {
        showMessage(getString(R.string.howto_title), getString(R.string.howto_body))
    }

    companion object {
        private val pings = mutableMapOf<String, Int?>()
        const val EXTRA_PAGE = "page"
        const val PAGE_HOME = "home"
        const val PAGE_PROFILES = "profiles"
        const val PAGE_HELP = "help"
        const val LEAK_TEST_URL = "https://ipleak.net"
        private const val KEY_PAGE = "page"
        private const val KEY_PENDING_CONNECT = "pending_connect"
        /** Ring is 152dp inside a 196dp frame. */
        private const val HALO_MIN = 152f / 196f

        fun formatDuration(millis: Long): String {
            val total = (millis / 1000).coerceAtLeast(0)
            return String.format(Locale.ROOT, "%02d:%02d:%02d", total / 3600, (total % 3600) / 60, total % 60)
        }
    }
}
