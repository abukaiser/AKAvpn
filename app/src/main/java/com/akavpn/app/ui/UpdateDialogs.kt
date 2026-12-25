package com.akavpn.app.ui

import android.app.Activity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.akavpn.app.R
import com.akavpn.app.update.UpdateLogic
import com.akavpn.app.update.UpdateManager
import com.akavpn.app.update.UpdateState
import com.akavpn.app.update.VersionNotes
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/**
 * Shows [UpdateManager]'s state as a dialog in [activity] (Settings, or Home for an automatic check). Call [render] with every
 * state; a new kind of state replaces the dialog, a download's progress updates it in place.
 * "Hide" or "Later" closes it while a download (or a finished one) is kept; tapping
 * Check for updates again shows it.
 */
class UpdateDialogs(private val activity: Activity, private val updates: UpdateManager) {

    private var dialog: AlertDialog? = null
    private var shownKind: Class<*>? = null
    private var shownState: UpdateState? = null
    private var message: TextView? = null
    private var progress: LinearProgressIndicator? = null

    /** Set when the user hides a running download or a finished one, until the state changes kind. */
    private var hiddenKind: Class<*>? = null

    /** Shows the dialog again after the user hid it (Check for updates was tapped). */
    fun reveal() {
        hiddenKind = null
        shownKind = null
        render(updates.state.value)
    }

    fun render(state: UpdateState) {
        if (state is UpdateState.Idle) {
            hiddenKind = null
            close()
            return
        }
        if (hiddenKind != null && hiddenKind != state.javaClass) hiddenKind = null
        if (hiddenKind == state.javaClass) return
        if (state is UpdateState.Downloading && shownKind == UpdateState.Downloading::class.java && dialog?.isShowing == true) {
            showProgress(state)
            shownState = state
            return
        }
        if (state == shownState && dialog?.isShowing == true) return
        close()
        dialog = build(state).show()
        shownKind = state.javaClass
        shownState = state
    }

    /** Closes the dialog without changing the update (e.g. when the screen goes away). */
    fun close() {
        dialog?.setOnCancelListener(null)
        dialog?.dismiss()
        dialog = null
        shownKind = null
        shownState = null
    }

    private fun hide(state: UpdateState) {
        hiddenKind = state.javaClass
        close()
    }

    private fun build(state: UpdateState): MaterialAlertDialogBuilder {
        val b = MaterialAlertDialogBuilder(activity)
        when (state) {
            UpdateState.Idle -> Unit
            UpdateState.Checking -> {
                b.setTitle(R.string.update_check)
                b.setView(body(activity.getString(R.string.update_checking), indeterminate = true))
                b.setNegativeButton(R.string.update_cancel) { _, _ -> updates.cancelCheck() }
                b.setOnCancelListener { updates.cancelCheck() }
            }
            is UpdateState.UpToDate -> {
                b.setTitle(R.string.update_up_to_date_title)
                b.setMessage(activity.getString(R.string.update_up_to_date_body, updates.currentVersion))
                b.setPositiveButton(R.string.update_ok) { _, _ -> updates.dismiss() }
                b.setOnCancelListener { updates.dismiss() }
            }
            is UpdateState.Available -> {
                val r = state.release
                val text = buildString {
                    append(activity.getString(R.string.update_you_have, updates.currentVersion))
                    if (r.notes.isNotEmpty()) {
                        append("\n\n").append(activity.getString(R.string.update_whats_new)).append('\n')
                        r.notes.forEach { append("• ").append(it).append('\n') }
                    }
                    append('\n')
                    if (r.apk != null) append(activity.getString(R.string.update_size, UpdateLogic.formatSize(r.apk.sizeBytes)))
                    else append(activity.getString(R.string.update_no_apk))
                }
                b.setTitle(activity.getString(R.string.update_available_title, r.version))
                b.setMessage(text.trim())
                b.setPositiveButton(
                    if (r.apk != null) activity.getString(R.string.update_action_update, r.version)
                    else activity.getString(R.string.update_action_open_github),
                ) { _, _ -> updates.download(r) }
                b.setNegativeButton(R.string.update_later) { _, _ -> updates.dismiss() }
                b.setOnCancelListener { updates.dismiss() }
            }
            is UpdateState.Downloading -> {
                b.setTitle(activity.getString(R.string.update_downloading_title, state.release.version))
                b.setView(body("", indeterminate = false))
                showProgress(state)
                b.setNegativeButton(R.string.update_cancel) { _, _ -> updates.cancelDownload() }
                b.setNeutralButton(R.string.update_hide) { _, _ -> hide(state) }
                b.setOnCancelListener { hide(state) }
            }
            is UpdateState.ReadyToInstall -> {
                b.setTitle(activity.getString(R.string.update_ready_title, state.release.version))
                b.setMessage(if (state.needsPermission) R.string.update_ready_permission else R.string.update_ready_body)
                b.setPositiveButton(if (state.needsPermission) R.string.update_allow else R.string.update_install) { _, _ ->
                    // The dialog closes on a tap; show it again for the next step.
                    shownState = null
                    updates.install()
                    render(updates.state.value)
                }
                b.setNegativeButton(R.string.update_later) { _, _ -> hide(state) }
                b.setOnCancelListener { hide(state) }
            }
            is UpdateState.Failed -> {
                b.setTitle(R.string.update_failed_title)
                b.setMessage(activity.getString(state.message, state.arg))
                b.setPositiveButton(R.string.update_try_again) { _, _ ->
                    if (state.release != null) updates.download(state.release) else updates.check()
                }
                b.setNegativeButton(R.string.update_close) { _, _ -> updates.dismiss() }
                b.setOnCancelListener { updates.dismiss() }
            }
        }
        return b
    }

    private fun body(text: String, indeterminate: Boolean): LinearLayout {
        val pad = (24 * activity.resources.displayMetrics.density).toInt()
        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        message = TextView(activity).apply {
            this.text = text
            // The same text style as a dialog message (the app's font).
            val tv = android.util.TypedValue()
            if (activity.theme.resolveAttribute(com.google.android.material.R.attr.textAppearanceBodyMedium, tv, true)) setTextAppearance(tv.resourceId)
            typeface = androidx.core.content.res.ResourcesCompat.getFont(activity, R.font.lexend)
            val color = android.util.TypedValue()
            if (activity.theme.resolveAttribute(android.R.attr.textColorSecondary, color, true)) {
                setTextColor(androidx.core.content.ContextCompat.getColorStateList(activity, color.resourceId))
            }
        }
        progress = LinearProgressIndicator(activity).apply {
            isIndeterminate = indeterminate
            max = 100
            setPadding(0, pad / 2, 0, 0)
        }
        layout.addView(message, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        layout.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return layout
    }

    private fun showProgress(state: UpdateState.Downloading) {
        val percent = (state.fraction * 100).toInt()
        progress?.isVisible = true
        progress?.setProgressCompat(percent, true)
        val size = state.release.apk?.sizeBytes ?: 0L
        message?.text = if (size > 0) "$percent% of ${UpdateLogic.formatSize(size)}" else "$percent%"
    }

    companion object {
        /** "Send the App": asks for the password every time, then opens Android's Share sheet. */
        fun sendApp(activity: Activity, updates: UpdateManager): AlertDialog {
            val view = activity.layoutInflater.inflate(R.layout.dialog_send_app, null)
            val box = view.findViewById<TextInputLayout>(R.id.sendPasswordBox)
            val field = view.findViewById<TextInputEditText>(R.id.sendPassword)
            val dialog = MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.send_app)
                .setMessage(R.string.send_app_prompt)
                .setView(view)
                .setNegativeButton(R.string.update_cancel, null)
                .setPositiveButton(R.string.send_app_send, null)
                .create()
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
            dialog.show()
            val send = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            fun submit() {
                if (updates.sendApp(field.text.toString())) {
                    dialog.dismiss()
                } else {
                    field.text?.clear()
                    box.error = activity.getString(R.string.send_app_wrong)
                }
            }
            send.isEnabled = false
            field.doAfterTextChanged {
                send.isEnabled = !it.isNullOrBlank()
                if (send.isEnabled) box.error = null
            }
            // Set here, not in the builder, so a wrong password doesn't close the dialog.
            send.setOnClickListener { submit() }
            field.setOnEditorActionListener { _, _, _ ->
                if (send.isEnabled) submit()
                true
            }
            field.requestFocus()
            return dialog
        }

        /** "Version history": what changed in each version, this one marked. */
        fun history(activity: Activity, updates: UpdateManager) {
            val current = UpdateLogic.marketingVersion(updates.currentVersion)
            val text = updates.versionHistory().joinToString("\n\n") { v ->
                val title = if (v.version == current) activity.getString(R.string.update_history_this, updates.currentVersion)
                else activity.getString(R.string.update_history_version, v.version)
                title + "\n" + v.items.joinToString("\n") { "• $it" }
            }
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.update_history)
                .setMessage(text)
                .setPositiveButton(R.string.update_ok, null)
                .show()
        }

        /** "AKAvpn was updated", once after an update. */
        fun updatedNotice(activity: Activity, notes: VersionNotes) {
            val text = buildString {
                append(activity.getString(R.string.update_updated_body, notes.version))
                if (notes.items.isNotEmpty()) {
                    append("\n\n").append(activity.getString(R.string.update_whats_new)).append('\n')
                    notes.items.forEach { append("• ").append(it).append('\n') }
                }
            }
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.update_updated_title)
                .setMessage(text.trim())
                .setPositiveButton(R.string.update_ok, null)
                .show()
        }
    }
}
