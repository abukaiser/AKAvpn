package com.akavpn.app.ui

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.akavpn.app.AkaVpnApp
import com.akavpn.app.R
import com.akavpn.app.config.ImportResult
import com.akavpn.app.config.ProfileValidator
import com.akavpn.app.data.Profile
import com.akavpn.app.vpn.Phase
import com.akavpn.app.vpn.VpnUiState
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private val app get() = application as AkaVpnApp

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
    private lateinit var errorCard: View
    private lateinit var errorText: TextView
    private lateinit var statusDot: View
    private lateinit var statusPill: TextView
    private lateinit var statusTitle: TextView
    private lateinit var statusDetail: TextView
    private lateinit var ring: View
    private lateinit var ringFill: View
    private lateinit var ringHalo: View
    private lateinit var ringIcon: ImageView
    private lateinit var connectButton: MaterialButton
    private lateinit var profileName: TextView
    private lateinit var serverChip: TextView
    private lateinit var ipv6Chip: TextView
    private lateinit var statReply: Stat
    private lateinit var statDown: Stat
    private lateinit var statUp: Stat

    // Profiles
    private lateinit var profileList: LinearLayout

    private var profiles: List<Profile> = emptyList()
    private var pendingConnectId: String? = null
    private var pulse: ObjectAnimator? = null
    private var lastPhase: Phase? = null

    private class Stat(root: View, @DrawableRes icon: Int, label: String) {
        val value: TextView = root.findViewById(R.id.statValue)

        init {
            root.findViewById<ImageView>(R.id.statIcon).setImageResource(icon)
            root.findViewById<TextView>(R.id.statLabel).text = label
        }
    }

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importFrom(uri)
    }

    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = pendingConnectId
        pendingConnectId = null
        if (result.resultCode == Activity.RESULT_OK && id != null) {
            app.vpn.connect(id)
        } else {
            showMessage(
                "VPN permission not given",
                "Android asks once for permission before any app can create a VPN. Tap Connect again and choose OK.\n\n" +
                    "If the permission window didn't appear, another VPN app may be set to “Always-on”. Turn that off in Settings › Network & internet › VPN.",
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The app is always dark: light status-bar icons, dark navigation bar.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(ContextCompat.getColor(this, R.color.surface_nav)),
        )
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        bindViews()
        applyInsets()
        setUpNavigation(savedInstanceState?.getInt(KEY_PAGE) ?: R.id.nav_home)
        setUpHelpCards()

        findViewById<View>(R.id.importFirstButton).setOnClickListener { openPicker() }
        findViewById<View>(R.id.importMoreButton).setOnClickListener { openPicker() }
        findViewById<View>(R.id.importLinkButton).setOnClickListener { openPicker() }
        findViewById<View>(R.id.howToButton).setOnClickListener { showHowTo() }
        findViewById<View>(R.id.howToButton2).setOnClickListener { showHowTo() }
        findViewById<View>(R.id.changeProfileButton).setOnClickListener { bottomNav.selectedItemId = R.id.nav_profiles }
        findViewById<View>(R.id.helpButton).setOnClickListener { bottomNav.selectedItemId = R.id.nav_help }
        findViewById<View>(R.id.moreButton).setOnClickListener { showOverflow(it) }
        connectButton.setOnClickListener { onConnectButton() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { app.vpn.state.collect { render(it) } }
                // Refresh "last reply x seconds ago" even when nothing else changes.
                launch {
                    while (true) {
                        delay(1_000)
                        render(app.vpn.state.value)
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_PAGE, bottomNav.selectedItemId)
    }

    override fun onStart() {
        super.onStart()
        reloadProfiles()
    }

    override fun onStop() {
        super.onStop()
        pulse?.cancel()
        pulse = null
        lastPhase = null
    }

    // ------------------------------------------------------------------ setup

    private fun bindViews() {
        pageHome = findViewById(R.id.pageHome)
        pageProfiles = findViewById(R.id.pageProfiles)
        pageHelp = findViewById(R.id.pageHelp)
        bottomNav = findViewById(R.id.bottomNav)

        welcomeCard = findViewById(R.id.welcomeCard)
        heroCard = findViewById(R.id.heroCard)
        profileCard = findViewById(R.id.profileCard)
        sessionCard = findViewById(R.id.sessionCard)
        errorCard = findViewById(R.id.errorCard)
        errorText = findViewById(R.id.errorText)
        statusDot = findViewById(R.id.statusDot)
        statusPill = findViewById(R.id.statusPill)
        statusTitle = findViewById(R.id.statusTitle)
        statusDetail = findViewById(R.id.statusDetail)
        ring = findViewById(R.id.ring)
        ringFill = findViewById(R.id.ringFill)
        ringHalo = findViewById(R.id.ringHalo)
        ringIcon = findViewById(R.id.ringIcon)
        connectButton = findViewById(R.id.connectButton)
        profileName = findViewById(R.id.profileName)
        serverChip = findViewById(R.id.serverChip)
        ipv6Chip = findViewById(R.id.ipv6Chip)
        statReply = Stat(findViewById(R.id.statReply), R.drawable.ic_schedule, getString(R.string.last_reply))
        statDown = Stat(findViewById(R.id.statDown), R.drawable.ic_arrow_down, getString(R.string.downloaded))
        statUp = Stat(findViewById(R.id.statUp), R.drawable.ic_arrow_up, getString(R.string.uploaded))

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
            openUrl("https://account.protonvpn.com/downloads")
        }
        helpCard(R.id.helpKillSwitch, R.drawable.ic_shield_check, R.string.killswitch_title, R.string.killswitch_body, R.string.open_vpn_settings) {
            openVpnSettings()
        }
        helpCard(R.id.helpLeakTest, R.drawable.ic_globe, R.string.leaktest_title, R.string.leaktest_body, R.string.open_leak_test) {
            openUrl("https://ipleak.net")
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

    private fun showOverflow(anchor: View) {
        PopupMenu(this, anchor).apply {
            menuInflater.inflate(R.menu.overflow, menu)
            setOnMenuItemClickListener {
                when (it.itemId) {
                    R.id.menu_import -> openPicker()
                    R.id.menu_vpn_settings -> openVpnSettings()
                    R.id.menu_leak_test -> openUrl("https://ipleak.net")
                    R.id.menu_about -> showMessage(
                        getString(R.string.about),
                        getString(R.string.about_body, packageManager.getPackageInfo(packageName, 0).versionName ?: ""),
                    )
                }
                true
            }
            show()
        }
    }

    private fun openUrl(url: String) = launchSafely(Intent(Intent.ACTION_VIEW, url.toUri()))

    private fun openVpnSettings() = launchSafely(Intent(Settings.ACTION_VPN_SETTINGS))

    private fun launchSafely(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_app_for_link, Toast.LENGTH_SHORT).show()
        }
    }

    // ------------------------------------------------------------------ profiles

    private fun reloadProfiles() {
        lifecycleScope.launch {
            profiles = withContext(Dispatchers.IO) { app.store.list() }
            val selected = withContext(Dispatchers.IO) { app.store.selectedId }
            val empty = profiles.isEmpty()
            welcomeCard.isVisible = empty
            heroCard.isVisible = !empty
            profileCard.isVisible = !empty

            profileList.removeAllViews()
            for (p in profiles) {
                val row = LayoutInflater.from(this@MainActivity).inflate(R.layout.item_profile, profileList, false) as MaterialCardView
                val isSelected = p.id == selected
                row.findViewById<TextView>(R.id.profileName).text = p.name
                row.findViewById<TextView>(R.id.profileServer).text = getString(
                    R.string.profile_subtitle,
                    p.server,
                    getString(if (p.ipv6Supported) R.string.ipv6_carried else R.string.ipv6_blocked),
                )
                row.findViewById<ImageView>(R.id.profileCheck).apply {
                    setImageResource(if (isSelected) R.drawable.ic_check_circle else R.drawable.ic_radio_off)
                    imageTintList = colorList(if (isSelected) R.color.accent else R.color.text_secondary)
                }
                row.isChecked = isSelected
                row.strokeColor = color(if (isSelected) R.color.accent else R.color.surface_chip)
                row.contentDescription = "${p.name}, ${p.server}, " + getString(if (isSelected) R.string.selected_desc else R.string.not_selected_desc)
                row.setOnClickListener { selectProfile(p) }
                row.findViewById<MaterialButton>(R.id.profileDelete).apply {
                    contentDescription = getString(R.string.delete_icon_desc, p.name)
                    setOnClickListener { confirmDelete(p) }
                }
                profileList.addView(row)
            }
            render(app.vpn.state.value)
        }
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

    private fun confirmDelete(p: Profile) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Delete “${p.name}”?")
            .setMessage(
                "This removes the profile and its saved keys from this phone. If it's connected, the VPN will disconnect first.\n\n" +
                    "Your VPN account isn't changed. You can also delete the configuration in your account if you no longer need it.",
            )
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

    private fun openPicker() {
        app.vpn.clearError()
        // .conf files have no standard file type, so allow any file and validate it ourselves.
        pickFile.launch(arrayOf("*/*"))
    }

    private sealed interface ImportOutcome {
        data class Saved(val profile: Profile, val notes: List<String>) : ImportOutcome
        data class Rejected(val title: String, val detail: String) : ImportOutcome
    }

    private fun importFrom(uri: Uri) {
        lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    val bytes = readLimited(uri)
                        ?: return@withContext ImportOutcome.Rejected("Couldn't open the file", "Android couldn't open that file. Try downloading it again.")
                    when (val result = ProfileValidator.validate(bytes)) {
                        is ImportResult.Invalid -> ImportOutcome.Rejected(result.problem.title, result.problem.detail)
                        is ImportResult.Valid -> ImportOutcome.Saved(app.store.add(displayName(uri), result), result.notes)
                    }
                } catch (e: Exception) {
                    ImportOutcome.Rejected(
                        "Couldn't import the file",
                        "The file couldn't be read or saved (${e.message ?: e.javaClass.simpleName}). Try downloading it again.",
                    )
                }
            }
            when (outcome) {
                is ImportOutcome.Rejected -> showMessage("Couldn't import: ${outcome.title}", outcome.detail)
                is ImportOutcome.Saved -> {
                    val notes = if (outcome.notes.isEmpty()) "" else "\n\nGood to know:\n• " + outcome.notes.joinToString("\n• ")
                    showMessage(
                        "Profile imported",
                        "“${outcome.profile.name}” is saved and encrypted on this phone. For safety, delete the downloaded .conf file from your Downloads folder now.$notes",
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

    private fun onConnectButton() {
        val s = app.vpn.state.value
        if (s.phase == Phase.DISCONNECTED) {
            val p = selectedProfile() ?: return
            startVpn(p.id)
        } else {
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

    private fun render(s: VpnUiState) {
        errorCard.isVisible = s.error != null && profiles.isNotEmpty()
        errorText.text = s.error
        if (profiles.isEmpty()) return

        val shown = profiles.firstOrNull { it.id == s.profileId && s.phase != Phase.DISCONNECTED } ?: selectedProfile()
        if (shown != null) {
            profileName.text = shown.name
            serverChip.text = shown.server
            ipv6Chip.setText(if (shown.ipv6Supported) R.string.ipv6_carried else R.string.ipv6_blocked)
            ipv6Chip.setCompoundDrawablesRelativeWithIntrinsicBounds(
                if (shown.ipv6Supported) R.drawable.ic_check_circle else R.drawable.ic_block, 0, 0, 0,
            )
        }

        val now = System.currentTimeMillis()
        val lastReply = if (s.lastHandshakeEpochMillis > 0) {
            DateUtils.getRelativeTimeSpanString(s.lastHandshakeEpochMillis, now, DateUtils.SECOND_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
        } else {
            "—"
        }

        val look = when (s.phase) {
            Phase.DISCONNECTED -> Look(
                R.color.status_off, "Not protected", "Not connected",
                "Your phone is using its normal internet connection.", R.drawable.ic_shield,
            )
            Phase.CONNECTING -> if (s.reconnecting) {
                Look(
                    R.color.status_wait, "Reconnecting", "Connecting…",
                    "The server stopped answering (last reply $lastReply). Still trying. Your traffic stays inside the VPN and is blocked until it answers.",
                    R.drawable.ic_shield,
                )
            } else {
                Look(
                    R.color.status_wait, "Waiting for server · ${s.waitingSeconds}s", "Connecting…",
                    "Waiting for the server to answer. Nothing leaves your phone outside the VPN meanwhile.",
                    R.drawable.ic_shield,
                )
            }
            Phase.CONNECTED -> Look(
                R.color.status_on, "Protected", "You're protected",
                "All apps and DNS go through the VPN.", R.drawable.ic_shield_check,
            )
            Phase.DISCONNECTING -> Look(R.color.status_off, "Disconnecting", "Disconnecting…", "", R.drawable.ic_shield)
        }

        val c = color(look.color)
        statusDot.background.mutate().setTint(c)
        statusPill.text = look.pill
        statusPill.setTextColor(c)
        statusTitle.text = look.title
        statusDetail.text = look.detail
        statusDetail.isVisible = look.detail.isNotEmpty()
        (ring.background.mutate() as GradientDrawable).setStroke(dp(4), c)
        (ringFill.background.mutate() as GradientDrawable).setColor(withAlpha(c, 0.16f))
        (ringHalo.background.mutate() as GradientDrawable).setColor(withAlpha(c, 0.30f))
        ringIcon.setImageResource(look.icon)
        ringIcon.imageTintList = ColorStateList.valueOf(c)
        updatePulse(s.phase)

        // Primary action: mint "Connect", muted red "Disconnect"/"Cancel".
        if (s.phase == Phase.DISCONNECTED) {
            connectButton.setText(R.string.connect)
            connectButton.backgroundTintList = colorList(R.color.accent)
            connectButton.setTextColor(color(R.color.on_accent))
            connectButton.iconTint = colorList(R.color.on_accent)
            connectButton.isEnabled = shown != null
        } else {
            connectButton.setText(if (s.phase == Phase.CONNECTING && !s.reconnecting) R.string.cancel_connecting else R.string.disconnect)
            connectButton.backgroundTintList = colorList(R.color.danger_bg)
            connectButton.setTextColor(color(R.color.status_error))
            connectButton.iconTint = colorList(R.color.status_error)
            connectButton.isEnabled = s.phase != Phase.DISCONNECTING
        }

        val showSession = s.phase == Phase.CONNECTED || (s.phase == Phase.CONNECTING && s.reconnecting)
        sessionCard.isVisible = showSession
        if (showSession) {
            statReply.value.text = lastReply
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
        ringHalo.alpha = 0f
        ringHalo.scaleX = HALO_MIN
        ringHalo.scaleY = HALO_MIN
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

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun color(@ColorRes id: Int) = ContextCompat.getColor(this, id)
    private fun colorList(@ColorRes id: Int) = ColorStateList.valueOf(color(id))
    private fun withAlpha(color: Int, alpha: Float) = (color and 0x00FFFFFF) or ((alpha * 255).toInt() shl 24)

    private fun showMessage(title: String, message: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun showHowTo() {
        showMessage(getString(R.string.howto_title), getString(R.string.howto_body))
    }

    private companion object {
        const val KEY_PAGE = "page"
        /** Ring is 80dp inside a 104dp frame. */
        const val HALO_MIN = 80f / 104f
    }
}
