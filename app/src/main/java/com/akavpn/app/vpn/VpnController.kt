package com.akavpn.app.vpn

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.akavpn.app.R
import com.akavpn.app.config.ConfigTweaks
import com.akavpn.app.data.AppSettings
import com.akavpn.app.data.ProfileStore
import com.akavpn.app.data.SplitMode
import com.akavpn.app.data.UsageStore
import com.akavpn.app.system.ResumeReceiver
import com.akavpn.app.system.localized
import com.wireguard.android.backend.Backend
import com.wireguard.android.backend.BackendException
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.BadConfigException
import com.wireguard.config.Config
import com.wireguard.crypto.Key
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeoutException

enum class Phase { DISCONNECTED, CONNECTING, CONNECTED, DISCONNECTING }

enum class KillSwitch { UNKNOWN, OFF, ALWAYS_ON_ONLY, ON }

/** Traffic in bytes per second. */
data class Speed(val rx: Long, val tx: Long)

data class VpnUiState(
    val phase: Phase = Phase.DISCONNECTED,
    val profileId: String? = null,
    /** Seconds spent waiting for the first handshake. */
    val waitingSeconds: Int = 0,
    /** True until Android has created the tunnel. Traffic still uses the normal connection until then. */
    val starting: Boolean = false,
    /** True when we were connected but the server stopped answering. */
    val reconnecting: Boolean = false,
    val lastHandshakeEpochMillis: Long = 0,
    val rxBytes: Long = 0,
    val txBytes: Long = 0,
    /** Wall-clock time of the first handshake of this session, for the connection timer. */
    val connectedSinceEpochMillis: Long = 0,
    /** What Android's kill switch is set to. Android tells only while the VPN runs. */
    val killSwitch: KillSwitch = KillSwitch.UNKNOWN,
    /** Paused by the user (and disconnected): when it connects again. 0 when not paused. */
    val pausedUntilEpochMillis: Long = 0,
    /** Plain-language error to show the user, if the last attempt failed. */
    val error: String? = null,
)

/**
 * Owns the official WireGuard [GoBackend]. Reports "Connected" only after a real WireGuard
 * handshake with the server, never just because the tunnel was created.
 */
class VpnController(
    private val appContext: Context,
    private val store: ProfileStore,
    private val settings: AppSettings,
    private val usage: UsageStore = UsageStore(appContext),
    private val loadConfig: (String) -> String = store::loadConfig,
    private val retryMs: Long = 5_000L,
    createBackend: () -> Backend = { GoBackend(appContext) },
) {

    private val backend: Backend by lazy(createBackend)
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "akavpn-vpn") }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private var job: Job? = null
    /** Guards [job] together with [_state], so a cancelled attempt can't overwrite the state of the one that replaced it. */
    private val lock = Any()

    @Volatile private var expectingDown = false
    @Volatile private var lastDownAt = 0L

    private val _state = MutableStateFlow(VpnUiState(pausedUntilEpochMillis = settings.pausedUntil))
    val state: StateFlow<VpnUiState> = _state.asStateFlow()

    private val _speeds = MutableStateFlow<List<Speed>>(emptyList())
    /** One value per second of this session, newest last, at most [SPEED_SAMPLES]. */
    val speeds: StateFlow<List<Speed>> = _speeds.asStateFlow()

    private fun text(id: Int, vararg args: Any) = appContext.localized(settings).getString(id, *args)

    private val tunnel = object : Tunnel {
        override fun getName() = "akavpn"
        override fun onStateChange(newState: Tunnel.State) {
            if (newState == Tunnel.State.DOWN) {
                lastDownAt = SystemClock.elapsedRealtime()
                if (!expectingDown) {
                    // Android (not the user, via this app) shut the tunnel: e.g. another VPN app
                    // started, or the VPN was turned off from system settings.
                    synchronized(lock) {
                        job?.cancel()
                        _state.value = VpnUiState(
                            error = text(R.string.vpn_err_revoked),
                        )
                    }
                }
            }
        }
    }

    /** Only for UI render tests: shows a state without touching the VPN. */
    @VisibleForTesting
    internal fun showStateForPreview(state: VpnUiState, speeds: List<Speed> = emptyList()) {
        _speeds.value = speeds
        _state.value = state
    }

    fun clearError() {
        val s = _state.value
        if (s.error != null) _state.value = s.copy(error = null)
    }

    /**
     * Must only be called after the user granted VPN permission (see [VpnService.prepare]).
     * With [keepTrying] it never gives up on a missing network or a silent server.
     */
    fun connect(profileId: String, keepTrying: Boolean = false) = synchronized(lock) {
        job?.cancel()
        setPause(0)
        _speeds.value = emptyList()
        _state.value = VpnUiState(phase = Phase.CONNECTING, profileId = profileId, starting = true)
        job = scope.launch { runConnection(profileId, keepTrying) }
    }

    fun disconnect() = synchronized(lock) {
        job?.cancel()
        setPause(0)
        _state.value = _state.value.copy(phase = Phase.DISCONNECTING, error = null, pausedUntilEpochMillis = 0)
        job = scope.launch {
            bringDown()
            publish(VpnUiState())
        }
    }

    /** Turns the VPN off and on again after [minutes]. */
    fun pause(minutes: Int) = synchronized(lock) {
        job?.cancel()
        val until = System.currentTimeMillis() + minutes * 60_000L
        setPause(until)
        _state.value = _state.value.copy(phase = Phase.DISCONNECTING, error = null)
        job = scope.launch {
            bringDown()
            publish(VpnUiState(pausedUntilEpochMillis = until))
            // On time while the app runs; the alarm (which Android may delay a little) covers it being closed.
            delay(minutes * 60_000L)
            resume()
        }
    }

    /** Connects again if the VPN is paused. False when there was nothing to resume. */
    fun resume(): Boolean = synchronized(lock) {
        if (settings.pausedUntil == 0L) return@synchronized false
        val id = store.selectedId
        if (id == null || VpnService.prepare(appContext) != null) {
            setPause(0)
            _state.value = VpnUiState()
            return@synchronized false
        }
        connect(id)
        true
    }

    /** The end of the pause passed without the alarm (yet). */
    fun resumeIfDue() {
        if (settings.pausedUntil in 1..System.currentTimeMillis()) resume()
    }

    private fun setPause(until: Long) {
        if (until == 0L && settings.pausedUntil == 0L) return
        settings.pausedUntil = until
        val alarms = appContext.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(
            appContext, 2, Intent(appContext, ResumeReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (until == 0L) alarms.cancel(intent) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until, intent)
    }

    /** Sets the state, unless this attempt was cancelled (the user disconnected or picked another server). */
    private suspend fun publish(state: VpnUiState) {
        val context = currentCoroutineContext()
        synchronized(lock) { if (context.isActive) _state.value = state }
    }

    /**
     * Called when Android's "Always-on VPN" starts us without the app being open, usually right after
     * the phone restarts. The network is often not ready yet, and nobody is there to tap Connect again,
     * so this keeps trying instead of turning the VPN off.
     */
    fun connectSelectedForAlwaysOn() {
        val id = store.selectedId ?: return
        if (VpnService.prepare(appContext) != null) return
        if (_state.value.phase == Phase.DISCONNECTED) connect(id, keepTrying = true)
    }

    /** Re-applies settings (DNS, split tunnelling) by reconnecting, if a session is active. */
    fun reconnectIfActive() {
        val s = _state.value
        val id = s.profileId ?: return
        if (s.phase == Phase.CONNECTED || s.phase == Phase.CONNECTING) connect(id)
    }

    /** Called when a profile is deleted. */
    fun onProfileDeleted(id: String) {
        if (_state.value.profileId == id && _state.value.phase != Phase.DISCONNECTED) disconnect()
    }

    private fun bringDown() {
        usage.flush()
        expectingDown = true
        try {
            backend.setState(tunnel, Tunnel.State.DOWN, null)
        } catch (e: Exception) {
            Log.w(TAG, "Error while disconnecting", e)
        } finally {
            expectingDown = false
        }
    }

    private suspend fun runConnection(profileId: String, keepTrying: Boolean) {
        val config: Config
        val peerKey: Key
        try {
            // The user's DNS and split-tunnel choices are applied here; the saved profile is unchanged.
            val text = ConfigTweaks.apply(
                loadConfig(profileId),
                settings.dns.servers,
                // Android refuses to start a VPN that excludes an app which has been uninstalled.
                if (settings.splitMode == SplitMode.BYPASS) settings.excludedApps.filterTo(mutableSetOf()) { isInstalled(it) } else emptySet(),
                ownPackage = appContext.packageName,
                onlyApps = if (settings.splitMode == SplitMode.ONLY) settings.onlyApps.filterTo(mutableSetOf()) { isInstalled(it) } else emptySet(),
            )
            config = Config.parse(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
            peerKey = config.peers.single().publicKey
        } catch (e: BadConfigException) {
            fail(text(R.string.vpn_err_bad_profile, "${e.reason.name.lowercase().replace('_', ' ')}: ${e.location.getName()}"))
            return
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't load profile", e)
            fail(text(R.string.vpn_err_locked_profile))
            return
        }

        var held: ServiceConnection? = null
        try {
            // If we were connected (e.g. switching profiles), close the old tunnel fully first,
            // then give Android a moment to release the old VPN interface.
            if (backend.getRunningTunnelNames().isNotEmpty()) bringDown()
            val sinceDown = SystemClock.elapsedRealtime() - lastDownAt
            if (sinceDown < SETTLE_MS) delay(SETTLE_MS - sinceDown)

            while (true) {
                try {
                    if (held == null) {
                        held = holdServiceIfInBackground()
                        if (held != null) withTimeoutOrNull(3_000) { while (!serviceExists()) delay(50) }
                    }
                    // Interruptible: looking up the server can block for 10 seconds, and Cancel shouldn't wait for it.
                    runInterruptible { backend.setState(tunnel, Tunnel.State.UP, config) }
                    break
                } catch (e: BackendException) {
                    if (!keepTrying || e.reason !in RETRY_REASONS) throw e
                    Log.i(TAG, "VPN not started yet (${e.reason}); trying again")
                    delay(retryMs)
                }
            }
        } catch (e: CancellationException) {
            throw e // Whoever cancelled this attempt also closes the tunnel.
        } catch (e: BackendException) {
            bringDown()
            fail(explain(e))
            return
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't start tunnel", e)
            bringDown()
            fail(text(R.string.vpn_err_start, e.message ?: e.javaClass.simpleName))
            return
        } finally {
            release(held)
        }

        // Tunnel exists. Wait for a real WireGuard handshake before saying "Connected".
        val context = currentCoroutineContext()
        val startedAt = SystemClock.elapsedRealtime()
        var everConnected = false
        var lastRx = 0L
        var lastTx = 0L
        var lastPoll = startedAt
        var polls = 0
        var connectedSince = 0L
        while (true) {
            val stats = try {
                backend.getStatistics(tunnel).peer(peerKey)
            } catch (e: Exception) {
                null
            }
            val handshake = stats?.latestHandshakeEpochMillis ?: 0L
            if (stats != null) {
                val rx = (stats.rxBytes - lastRx).coerceAtLeast(0)
                val tx = (stats.txBytes - lastTx).coerceAtLeast(0)
                lastRx = stats.rxBytes
                lastTx = stats.txBytes
                val at = SystemClock.elapsedRealtime()
                val millis = (at - lastPoll).coerceAtLeast(1)
                lastPoll = at
                usage.add(rx, tx)
                if (++polls % FLUSH_EVERY_POLLS == 0) usage.flush()
                val speed = Speed(rx * 1000 / millis, tx * 1000 / millis)
                synchronized(lock) { if (context.isActive) _speeds.value = (_speeds.value + speed).takeLast(SPEED_SAMPLES) }
            }
            val killSwitch = readKillSwitch()
            val now = System.currentTimeMillis()
            val age = if (handshake > 0) now - handshake else Long.MAX_VALUE

            if (handshake > 0 && age < STALE_AFTER_MS) {
                if (!everConnected) connectedSince = now
                everConnected = true
                publish(VpnUiState(
                    phase = Phase.CONNECTED,
                    profileId = profileId,
                    killSwitch = killSwitch,
                    lastHandshakeEpochMillis = handshake,
                    rxBytes = stats?.rxBytes ?: 0,
                    txBytes = stats?.txBytes ?: 0,
                    connectedSinceEpochMillis = connectedSince,
                ))
            } else if (!everConnected) {
                val waited = SystemClock.elapsedRealtime() - startedAt
                if (!keepTrying && waited > HANDSHAKE_TIMEOUT_MS) {
                    bringDown()
                    fail(text(R.string.vpn_err_timeout, (HANDSHAKE_TIMEOUT_MS / 1000).toInt()))
                    return
                }
                publish(VpnUiState(phase = Phase.CONNECTING, profileId = profileId, killSwitch = killSwitch, waitingSeconds = (waited / 1000).toInt()))
            } else {
                // We were connected, but the server has stopped answering. Keep the tunnel up so
                // nothing leaks outside the VPN; WireGuard keeps retrying by itself.
                publish(VpnUiState(
                    phase = Phase.CONNECTING,
                    profileId = profileId,
                    reconnecting = true,
                    killSwitch = killSwitch,
                    lastHandshakeEpochMillis = handshake,
                    rxBytes = stats?.rxBytes ?: 0,
                    txBytes = stats?.txBytes ?: 0,
                    connectedSinceEpochMillis = connectedSince,
                ))
            }
            delay(POLL_MS)
        }
    }

    private fun readKillSwitch(): KillSwitch = try {
        when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> KillSwitch.UNKNOWN
            !backend.isAlwaysOn -> KillSwitch.OFF
            backend.isLockdownEnabled -> KillSwitch.ON
            else -> KillSwitch.ALWAYS_ON_ONLY
        }
    } catch (_: Exception) {
        KillSwitch.UNKNOWN
    }

    private fun serviceIntent() = Intent(appContext, GoBackend.VpnService::class.java)

    /**
     * WireGuard starts its service with startService, which Android refuses while the app is in the background (end of a
     * pause, new Wi-Fi). Binding is allowed there and creates the service too. Returns the binding, or null if not needed.
     */
    private fun holdServiceIfInBackground(): ServiceConnection? {
        try {
            appContext.startService(serviceIntent())
            return null
        } catch (_: IllegalStateException) {
            // In the background.
        }
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) = Unit
            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }
        appContext.bindService(serviceIntent(), connection, Context.BIND_AUTO_CREATE)
        return connection
    }

    private fun serviceExists(): Boolean = try {
        backend.isAlwaysOn
        true
    } catch (_: TimeoutException) {
        false
    } catch (_: Throwable) {
        true // It answered, but Android is older than isAlwaysOn.
    }

    private fun release(connection: ServiceConnection?) {
        if (connection == null) return
        // The running VPN keeps the app in the foreground now, so an ordinary start is allowed: Android then
        // restarts the VPN if it ever has to stop the app.
        if (backend.getRunningTunnelNames().isNotEmpty()) runCatching { appContext.startService(serviceIntent()) }
        runCatching { appContext.unbindService(connection) }
    }

    private suspend fun fail(message: String) = publish(VpnUiState(error = message))

    private fun isInstalled(packageName: String): Boolean = try {
        appContext.packageManager.getApplicationInfo(packageName, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private fun explain(e: BackendException): String = when (e.reason) {
        BackendException.Reason.VPN_NOT_AUTHORIZED ->
            text(R.string.vpn_err_permission)
        BackendException.Reason.DNS_RESOLUTION_FAILURE ->
            text(R.string.vpn_err_dns)
        BackendException.Reason.UNABLE_TO_START_VPN, BackendException.Reason.TUN_CREATION_ERROR ->
            text(R.string.vpn_err_refused)
        BackendException.Reason.GO_ACTIVATION_ERROR_CODE ->
            text(R.string.vpn_err_activation)
        else -> text(R.string.vpn_err_start, e.reason.name.lowercase().replace('_', ' '))
    }

    companion object {
        private const val TAG = "AKAvpn"
        /** Problems that go away by themselves shortly after the phone starts. */
        val RETRY_REASONS = setOf(BackendException.Reason.DNS_RESOLUTION_FAILURE, BackendException.Reason.UNABLE_TO_START_VPN)
        const val SPEED_SAMPLES = 60
        const val FLUSH_EVERY_POLLS = 30
        const val POLL_MS = 1_000L
        const val HANDSHAKE_TIMEOUT_MS = 20_000L
        const val SETTLE_MS = 1_500L
        /** WireGuard re-handshakes every 2 minutes; after 3 minutes without one, the session keys expire. */
        const val STALE_AFTER_MS = 180_000L
    }
}
