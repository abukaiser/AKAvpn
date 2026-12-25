package com.akavpn.app.update

import android.content.Context
import android.widget.Toast
import com.akavpn.app.R
import com.akavpn.app.system.localized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

/** Where "Check for updates" is. Shown by the update dialog in Settings. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val latest: String) : UpdateState
    data class Available(val release: ReleaseInfo) : UpdateState
    data class Downloading(val release: ReleaseInfo, val fraction: Float) : UpdateState
    /** Downloaded; [needsPermission] while Android's "Install unknown apps" is off for AKAvpn. */
    data class ReadyToInstall(val release: ReleaseInfo, val apk: File, val needsPermission: Boolean) : UpdateState
    /** [message] is a string resource; [arg] fills its %1$d, if any. */
    data class Failed(val message: Int, val arg: Int = 0, val release: ReleaseInfo? = null) : UpdateState
}

/**
 * App-wide state of the in-app update (held by AkaVpnApp), so a download keeps running when
 * Settings is closed, and the "AKAvpn was updated" notice after an update.
 */
class UpdateManager(context: Context, fetchLatest: (suspend () -> ReleaseInfo)? = null) {
    private val appContext = context.applicationContext
    private val updater = AppUpdater(appContext)
    private val fetchLatest = fetchLatest ?: updater::fetchLatest
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state
    private var job: Job? = null

    val currentVersion: String get() = updater.currentVersion

    /** Set once after the app was updated: the notes to show. Checked when the app starts. */
    var updatedTo: VersionNotes? = updater.checkWhetherUpdated()
        private set

    fun dismissUpdatedNotice() {
        updatedTo = null
    }

    fun versionHistory(): List<VersionNotes> = updater.versionHistory()

    private val _offered = MutableStateFlow(false)
    /** The automatic check found a new version: Home asks about it. */
    val offered: StateFlow<Boolean> = _offered
    private var autoJob: Job? = null

    fun dismissOffer() {
        _offered.value = false
    }

    /**
     * Once a day when the app is opened, if [enabled] (Settings › Updates › Check automatically). Says nothing unless
     * there is a new version; without internet it tries again the next time the app is opened.
     */
    fun autoCheck(enabled: () -> Boolean) {
        if (autoJob?.isActive == true || _state.value != UpdateState.Idle || !enabled() || !updater.autoCheckDue()) return
        autoJob = scope.launch {
            try {
                val release = fetchLatest()
                updater.rememberAutoCheck()
                // Not if the user started a check by hand in the meantime.
                if (updater.isNewer(release) && _state.value == UpdateState.Idle) {
                    _state.value = UpdateState.Available(release)
                    _offered.value = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Offline or GitHub unreachable: not worth interrupting anyone for.
            }
        }
    }

    private var sendJob: Job? = null

    /** Settings › Updates › Send the App: the installed app file, through Android's Share sheet. False (nothing sent) when [password] is wrong. */
    fun sendApp(password: String): Boolean {
        if (!UpdateLogic.isSendPassword(password)) return false
        if (sendJob?.isActive == true) return true
        sendJob = scope.launch {
            try {
                if (!updater.send(updater.appFile())) toast(R.string.send_app_no_target)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                toast(R.string.send_app_failed)
            }
        }
        return true
    }

    fun check() {
        // A running download or a finished one waiting for the installer is shown as it is.
        when (_state.value) {
            is UpdateState.Checking, is UpdateState.Downloading, is UpdateState.ReadyToInstall -> return
            else -> Unit
        }
        job?.cancel()
        _state.value = UpdateState.Checking
        job = scope.launch {
            _state.value = try {
                val release = fetchLatest()
                if (updater.isNewer(release)) UpdateState.Available(release) else UpdateState.UpToDate(release.version)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure(e)
            }
        }
    }

    /** Stops a running check. */
    fun cancelCheck() {
        if (_state.value is UpdateState.Checking) {
            job?.cancel()
            _state.value = UpdateState.Idle
        }
    }

    fun download(release: ReleaseInfo) {
        if (release.apk == null) {
            if (!updater.openReleasePage(release.pageUrl)) toast(R.string.update_err_no_browser)
            return
        }
        job?.cancel()
        _state.value = UpdateState.Downloading(release, 0f)
        job = scope.launch {
            try {
                val apk = updater.download(release) { f -> _state.value = UpdateState.Downloading(release, f) }
                _state.value = UpdateState.ReadyToInstall(release, apk, needsPermission = !updater.canInstall())
                install()
            } catch (e: CancellationException) {
                _state.value = UpdateState.Available(release)
                throw e
            } catch (e: Exception) {
                _state.value = failure(e, release)
            }
        }
    }

    fun cancelDownload() {
        if (_state.value is UpdateState.Downloading) job?.cancel()
    }

    /** Opens Android's installer, or first its "Install unknown apps" switch if that is still off. */
    fun install() {
        val s = _state.value as? UpdateState.ReadyToInstall ?: return
        if (!s.apk.exists()) {
            _state.value = UpdateState.Available(s.release)
            return
        }
        if (!updater.canInstall()) {
            _state.value = s.copy(needsPermission = true)
            if (!updater.openInstallPermission()) toast(R.string.update_err_no_installer)
            return
        }
        _state.value = s.copy(needsPermission = false)
        if (!updater.install(s.apk)) toast(R.string.update_err_no_installer)
    }

    /** Back from Android's settings: notice that installing is now allowed. */
    fun onResume() {
        val s = _state.value as? UpdateState.ReadyToInstall ?: return
        if (s.needsPermission && updater.canInstall()) _state.value = s.copy(needsPermission = false)
    }

    /** Closing the dialog keeps a running download, or a finished one, as it is. */
    fun dismiss() {
        when (_state.value) {
            is UpdateState.Checking, is UpdateState.Downloading, is UpdateState.ReadyToInstall -> Unit
            else -> _state.value = UpdateState.Idle
        }
    }

    private fun failure(e: Exception, release: ReleaseInfo? = null): UpdateState.Failed = when (e) {
        is java.net.UnknownHostException, is java.net.ConnectException, is java.net.SocketTimeoutException ->
            UpdateState.Failed(R.string.update_err_offline, release = release)
        is UpdateException -> when (e.reason) {
            UpdateException.Reason.NOT_FOUND -> UpdateState.Failed(R.string.update_err_not_found, release = release)
            UpdateException.Reason.RATE_LIMITED -> UpdateState.Failed(R.string.update_err_rate_limited, release = release)
            UpdateException.Reason.SERVER -> UpdateState.Failed(R.string.update_err_server, e.code, release)
            UpdateException.Reason.NO_APK -> UpdateState.Failed(R.string.update_err_no_apk, release = release)
            UpdateException.Reason.INCOMPLETE -> UpdateState.Failed(R.string.update_err_incomplete, release = release)
            UpdateException.Reason.NOT_AKAVPN -> UpdateState.Failed(R.string.update_err_not_akavpn, release = release)
        }
        else -> UpdateState.Failed(R.string.update_err_other, release = release)
    }

    private fun toast(res: Int) = Toast.makeText(appContext, appContext.localized().getString(res), Toast.LENGTH_LONG).show()
}
