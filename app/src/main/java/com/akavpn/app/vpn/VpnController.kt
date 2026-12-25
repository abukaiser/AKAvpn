package com.akavpn.app.vpn

import android.content.Context
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.SystemClock
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.akavpn.app.config.ConfigTweaks
import com.akavpn.app.data.AppSettings
import com.akavpn.app.data.ProfileStore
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
import java.io.ByteArrayInputStream
import java.util.concurrent.Executors

enum class Phase { DISCONNECTED, CONNECTING, CONNECTED, DISCONNECTING }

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

    private val _state = MutableStateFlow(VpnUiState())
    val state: StateFlow<VpnUiState> = _state.asStateFlow()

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
                            error = "Android turned the VPN off. This happens if another VPN app starts, or if you disconnected from the phone's settings.",
                        )
                    }
                }
            }
        }
    }

    /** Only for UI render tests: shows a state without touching the VPN. */
    @VisibleForTesting
    internal fun showStateForPreview(state: VpnUiState) {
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
        _state.value = VpnUiState(phase = Phase.CONNECTING, profileId = profileId, starting = true)
        job = scope.launch { runConnection(profileId, keepTrying) }
    }

    fun disconnect() = synchronized(lock) {
        job?.cancel()
        _state.value = _state.value.copy(phase = Phase.DISCONNECTING, error = null)
        job = scope.launch {
            bringDown()
            publish(VpnUiState())
        }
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
                settings.excludedApps.filterTo(mutableSetOf()) { isInstalled(it) },
                ownPackage = appContext.packageName,
            )
            config = Config.parse(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
            peerKey = config.peers.single().publicKey
        } catch (e: BadConfigException) {
            fail("This profile couldn't be read by WireGuard (${e.reason.name.lowercase().replace('_', ' ')} in “${e.location.getName()}”). Delete it and import the file again.")
            return
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't load profile", e)
            fail("This saved profile couldn't be unlocked. This can happen after restoring the phone or changing its security settings. Delete it and import the file again.")
            return
        }

        try {
            // If we were connected (e.g. switching profiles), close the old tunnel fully first,
            // then give Android a moment to release the old VPN interface.
            if (backend.getRunningTunnelNames().isNotEmpty()) bringDown()
            val sinceDown = SystemClock.elapsedRealtime() - lastDownAt
            if (sinceDown < SETTLE_MS) delay(SETTLE_MS - sinceDown)

            while (true) {
                try {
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
            fail("The VPN couldn't start: ${e.message ?: e.javaClass.simpleName}. Try again, or restart your phone if it keeps happening.")
            return
        }

        // Tunnel exists. Wait for a real WireGuard handshake before saying "Connected".
        val startedAt = SystemClock.elapsedRealtime()
        var everConnected = false
        var connectedSince = 0L
        while (true) {
            val stats = try {
                backend.getStatistics(tunnel).peer(peerKey)
            } catch (e: Exception) {
                null
            }
            val handshake = stats?.latestHandshakeEpochMillis ?: 0L
            val now = System.currentTimeMillis()
            val age = if (handshake > 0) now - handshake else Long.MAX_VALUE

            if (handshake > 0 && age < STALE_AFTER_MS) {
                if (!everConnected) connectedSince = now
                everConnected = true
                publish(VpnUiState(
                    phase = Phase.CONNECTED,
                    profileId = profileId,
                    lastHandshakeEpochMillis = handshake,
                    rxBytes = stats?.rxBytes ?: 0,
                    txBytes = stats?.txBytes ?: 0,
                    connectedSinceEpochMillis = connectedSince,
                ))
            } else if (!everConnected) {
                val waited = SystemClock.elapsedRealtime() - startedAt
                if (!keepTrying && waited > HANDSHAKE_TIMEOUT_MS) {
                    bringDown()
                    fail(
                        "The server didn't respond within ${HANDSHAKE_TIMEOUT_MS / 1000} seconds, so the VPN was turned off.\n\n" +
                            "Common causes:\n" +
                            "• Your Wi-Fi or mobile network blocks VPNs. Try the other one.\n" +
                            "• The server is busy or offline. Download a configuration for a different server.\n" +
                            "• The configuration was deleted or replaced in your VPN account. Download a new one.",
                    )
                    return
                }
                publish(VpnUiState(phase = Phase.CONNECTING, profileId = profileId, waitingSeconds = (waited / 1000).toInt()))
            } else {
                // We were connected, but the server has stopped answering. Keep the tunnel up so
                // nothing leaks outside the VPN; WireGuard keeps retrying by itself.
                publish(VpnUiState(
                    phase = Phase.CONNECTING,
                    profileId = profileId,
                    reconnecting = true,
                    lastHandshakeEpochMillis = handshake,
                    rxBytes = stats?.rxBytes ?: 0,
                    txBytes = stats?.txBytes ?: 0,
                    connectedSinceEpochMillis = connectedSince,
                ))
            }
            delay(POLL_MS)
        }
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
            "Android hasn't given this app permission to create a VPN. Tap Connect again and choose OK. If another VPN app is set to “Always-on”, turn that off first in Settings › Network › VPN."
        BackendException.Reason.DNS_RESOLUTION_FAILURE ->
            "Couldn't find the VPN server's address. Check that you're online (Wi-Fi or mobile data), then try again."
        BackendException.Reason.UNABLE_TO_START_VPN, BackendException.Reason.TUN_CREATION_ERROR ->
            "Android refused to start the VPN. If another VPN app is connected or set to “Always-on”, turn it off and try again."
        BackendException.Reason.GO_ACTIVATION_ERROR_CODE ->
            "WireGuard couldn't start with this profile. Delete it and import a freshly downloaded file."
        else -> "The VPN couldn't start (${e.reason.name.lowercase().replace('_', ' ')}). Try again."
    }

    private companion object {
        const val TAG = "AKAvpn"
        /** Problems that go away by themselves shortly after the phone starts. */
        val RETRY_REASONS = setOf(BackendException.Reason.DNS_RESOLUTION_FAILURE, BackendException.Reason.UNABLE_TO_START_VPN)
        const val POLL_MS = 1_000L
        const val HANDSHAKE_TIMEOUT_MS = 20_000L
        const val SETTLE_MS = 1_500L
        /** WireGuard re-handshakes every 2 minutes; after 3 minutes without one, the session keys expire. */
        const val STALE_AFTER_MS = 180_000L
    }
}
