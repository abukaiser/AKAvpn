package com.akavpn.app.ui

import android.app.Activity
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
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
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.radiobutton.MaterialRadioButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private val app get() = application as AkaVpnApp

    private lateinit var emptyGroup: View
    private lateinit var mainGroup: View
    private lateinit var profileName: TextView
    private lateinit var profileDetails: TextView
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var statusDetail: TextView
    private lateinit var connectButton: MaterialButton
    private lateinit var errorText: TextView
    private lateinit var profileList: LinearLayout

    private var profiles: List<Profile> = emptyList()
    private var pendingConnectId: String? = null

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
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            insets
        }

        emptyGroup = findViewById(R.id.emptyGroup)
        mainGroup = findViewById(R.id.mainGroup)
        profileName = findViewById(R.id.profileName)
        profileDetails = findViewById(R.id.profileDetails)
        statusDot = findViewById(R.id.statusDot)
        statusText = findViewById(R.id.statusText)
        statusDetail = findViewById(R.id.statusDetail)
        connectButton = findViewById(R.id.connectButton)
        errorText = findViewById(R.id.errorText)
        profileList = findViewById(R.id.profileList)

        findViewById<View>(R.id.importFirstButton).setOnClickListener { openPicker() }
        findViewById<View>(R.id.importMoreButton).setOnClickListener { openPicker() }
        findViewById<View>(R.id.howToButton).setOnClickListener { showHowTo() }
        findViewById<View>(R.id.howToButton2).setOnClickListener { showHowTo() }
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

    override fun onStart() {
        super.onStart()
        reloadProfiles()
    }

    // ------------------------------------------------------------------ profiles

    private fun reloadProfiles() {
        lifecycleScope.launch {
            profiles = withContext(Dispatchers.IO) { app.store.list() }
            val selected = withContext(Dispatchers.IO) { app.store.selectedId }
            emptyGroup.visibility = if (profiles.isEmpty()) View.VISIBLE else View.GONE
            mainGroup.visibility = if (profiles.isEmpty()) View.GONE else View.VISIBLE

            profileList.removeAllViews()
            for (p in profiles) {
                val row = LayoutInflater.from(this@MainActivity).inflate(R.layout.item_profile, profileList, false)
                val radio = row.findViewById<MaterialRadioButton>(R.id.profileRadio)
                radio.text = getString(R.string.profile_row, p.name, p.server)
                radio.isChecked = p.id == selected
                radio.setOnClickListener { selectProfile(p) }
                val del = row.findViewById<MaterialButton>(R.id.profileDelete)
                del.contentDescription = getString(R.string.delete_icon_desc, p.name)
                del.setOnClickListener { confirmDelete(p) }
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

    private fun render(s: VpnUiState) {
        if (profiles.isEmpty()) return
        val shown = profiles.firstOrNull { it.id == s.profileId && s.phase != Phase.DISCONNECTED } ?: selectedProfile()
        if (shown != null) {
            profileName.text = shown.name
            profileDetails.text = getString(
                R.string.profile_details,
                shown.server,
                if (shown.ipv6Supported) "carried through the VPN" else "blocked (server is IPv4-only)",
            )
        }

        val now = System.currentTimeMillis()
        val lastReply = if (s.lastHandshakeEpochMillis > 0) {
            DateUtils.getRelativeTimeSpanString(s.lastHandshakeEpochMillis, now, DateUtils.SECOND_IN_MILLIS).toString()
        } else {
            "never"
        }

        val (color, title, detail) = when (s.phase) {
            Phase.DISCONNECTED -> Triple(
                R.color.status_off, "Not connected",
                "Your phone is using its normal internet connection.",
            )
            Phase.CONNECTING -> if (s.reconnecting) {
                Triple(
                    R.color.status_wait, "Connecting…",
                    "The server stopped answering (last reply: $lastReply). Still trying. Your traffic stays inside the VPN and is blocked until the server answers.",
                )
            } else {
                Triple(
                    R.color.status_wait, "Connecting…",
                    "Waiting for the server to answer (${s.waitingSeconds}s). Nothing leaves your phone outside the VPN meanwhile.",
                )
            }
            Phase.CONNECTED -> Triple(
                R.color.status_on, "Connected",
                "Last reply from server: $lastReply\n" +
                    "This session: received ${Formatter.formatShortFileSize(this, s.rxBytes)}, sent ${Formatter.formatShortFileSize(this, s.txBytes)}\n" +
                    "All apps and DNS go through the VPN.",
            )
            Phase.DISCONNECTING -> Triple(R.color.status_off, "Disconnecting…", "")
        }
        statusDot.background.mutate().setTint(ContextCompat.getColor(this, color))
        statusText.text = title
        statusText.setTextColor(ContextCompat.getColor(this, color))
        statusDetail.text = detail

        connectButton.text = getString(if (s.phase == Phase.DISCONNECTED) R.string.connect else R.string.disconnect)
        connectButton.isEnabled = s.phase != Phase.DISCONNECTING && (s.phase != Phase.DISCONNECTED || shown != null)

        if (s.error != null) {
            errorText.text = s.error
            errorText.visibility = View.VISIBLE
        } else {
            errorText.visibility = View.GONE
        }
    }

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
}
