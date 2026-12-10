package com.example.vpn

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.util.Log
import com.example.data.network.NetworkDiagnosticsClient
import com.example.domain.model.DnsProvider
import com.example.domain.model.ReputationReport
import com.example.domain.model.TunnelTelemetry
import com.example.domain.model.VpnConnectionState
import com.example.domain.model.VpnServer
import com.example.security.KeystoreCryptoManager
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

data class TunnelSecurityOptions(
    val dnsProtection: Boolean = true,
    val dnsProvider: DnsProvider = DnsProvider.CLOUDFLARE,
    val customDns: String = "",
    val ipv6Protection: Boolean = true,
    val killSwitch: Boolean = false,
    val autoReconnect: Boolean = true,
    val excludedApplications: Set<String> = emptySet(),
    val backendApiUrl: String? = null
)

/**
 * Production WireGuard VPN engine built on official WireGuard GoBackend + Android VpnService.
 * Never simulates a connection: verifies actual peer handshakes and real byte counters.
 */
object WireGuardEngine {

    private const val TAG = "WireGuardEngine"
    private const val HANDSHAKE_TIMEOUT_MS = 15_000L
    private const val MAX_RECONNECT_ATTEMPTS = 3

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _connectionState = MutableStateFlow<VpnConnectionState>(VpnConnectionState.Disconnected)
    val connectionState: StateFlow<VpnConnectionState> = _connectionState.asStateFlow()

    private val _telemetry = MutableStateFlow(TunnelTelemetry())
    val telemetry: StateFlow<TunnelTelemetry> = _telemetry.asStateFlow()

    private val _liveReputation = MutableStateFlow<ReputationReport?>(null)
    val liveReputation: StateFlow<ReputationReport?> = _liveReputation.asStateFlow()

    private var backend: GoBackend? = null
    private var activeServer: VpnServer? = null
    private var activeConfig: Config? = null
    private var activeOptions: TunnelSecurityOptions = TunnelSecurityOptions()
    private var monitorJob: Job? = null
    private var connectJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var connectivityManager: ConnectivityManager? = null
    private var lastNetworkHandle: Long? = null
    private val isReconnecting = AtomicBoolean(false)

    private val aegisTunnel = object : Tunnel {
        override fun getName(): String = "aegiswg0"
        override fun onStateChange(newState: Tunnel.State) {
            Log.i(TAG, "WireGuard tunnel state changed: $newState")
        }
    }

    fun prepareVpnConsentIntent(context: Context): Intent? = VpnService.prepare(context)

    @Synchronized
    private fun getOrCreateBackend(context: Context): GoBackend {
        return backend ?: GoBackend(context.applicationContext).also { backend = it }
    }

    fun connect(
        context: Context,
        server: VpnServer,
        options: TunnelSecurityOptions,
        onErrorRecorded: (server: VpnServer, reason: String) -> Unit = { _, _ -> }
    ) {
        val appContext = context.applicationContext
        if (VpnService.prepare(appContext) != null) {
            _connectionState.value = VpnConnectionState.Error(
                message = "Android VPN permission is required before establishing a tunnel.",
                server = server
            )
            return
        }

        connectJob?.cancel()
        monitorJob?.cancel()
        activeServer = server
        activeOptions = options

        connectJob = scope.launch {
            _connectionState.value = VpnConnectionState.Connecting(
                server = server,
                statusDetail = "Validating WireGuard configuration…"
            )
            _telemetry.update {
                it.copy(
                    verifiedCountryCode = null,
                    verifiedCountryName = null,
                    verifiedCity = null,
                    downloadBytesPerSec = 0L,
                    uploadBytesPerSec = 0L,
                    totalRxBytes = 0L,
                    totalTxBytes = 0L,
                    durationSec = 0L,
                    dnsProtected = options.dnsProtection,
                    ipv6Protected = options.ipv6Protection,
                    killSwitchEnabled = options.killSwitch
                )
            }

            try {
                if (!server.operational) {
                    val errMsg = "${server.label} is currently unavailable. Select an operational server and retry."
                    _connectionState.value = VpnConnectionState.Error(errMsg, server)
                    onErrorRecorded(server, errMsg)
                    return@launch
                }

                val keystore = KeystoreCryptoManager(appContext)
                val privateKey = if (server.isCustom) {
                    keystore.getCustomServerPrivateKey(server.id)
                        ?: keystore.getOrCreateDeviceKeyPair().first
                } else {
                    keystore.getOrCreateDeviceKeyPair().first
                }
                val presharedKey = if (server.isCustom) {
                    keystore.getCustomServerPresharedKey(server.id)
                } else {
                    null
                }

                val wgConfig = WireGuardConfigBuilder.buildConfig(
                    server = server,
                    clientPrivateKeyBase64 = privateKey,
                    dnsProtectionEnabled = options.dnsProtection,
                    dnsProvider = options.dnsProvider,
                    customDns = options.customDns,
                    ipv6ProtectionEnabled = options.ipv6Protection,
                    presharedKeyBase64 = presharedKey,
                    excludedApplications = options.excludedApplications
                )
                activeConfig = wgConfig

                val goBackend = getOrCreateBackend(appContext)
                // Tear down any previous tunnel cleanly before bringing up the new peer
                if (goBackend.getState(aegisTunnel) == Tunnel.State.UP) {
                    goBackend.setState(aegisTunnel, Tunnel.State.DOWN, null)
                }

                _connectionState.value = VpnConnectionState.Connecting(
                    server = server,
                    statusDetail = "Establishing WireGuard handshake with ${server.countryName}…"
                )
                AegisTunnelService.start(appContext, server.label, "Connecting to ${server.countryName}…")
                goBackend.setState(aegisTunnel, Tunnel.State.UP, wgConfig)

                // Step 4: Verify genuine WireGuard cryptographic handshake within timeout
                val handshakeOk = awaitHandshakeOrTimeout(goBackend, HANDSHAKE_TIMEOUT_MS)
                if (!handshakeOk) {
                    runCatching { goBackend.setState(aegisTunnel, Tunnel.State.DOWN, null) }
                    AegisTunnelService.stop(appContext)
                    val errMsg = "WireGuard handshake timed out after ${HANDSHAKE_TIMEOUT_MS / 1000}s with ${server.endpoint}. " +
                        "Verify the remote WireGuard server is online, UDP port ${server.portOnly} is open, and your device public key is registered on the server."
                    _connectionState.value = VpnConnectionState.Error(errMsg, server)
                    onErrorRecorded(server, errMsg)
                    return@launch
                }

                // Step 5: Verify real tunnel egress connectivity & public exit IP geolocation
                _connectionState.value = VpnConnectionState.Connecting(
                    server = server,
                    statusDetail = "Verifying exit IP & geolocation…"
                )
                val verifiedGeo = NetworkDiagnosticsClient.verifyTunnelExitGeolocation()
                if (verifiedGeo == null) {
                    runCatching { goBackend.setState(aegisTunnel, Tunnel.State.DOWN, null) }
                    AegisTunnelService.stop(appContext)
                    val errMsg = "WireGuard handshake succeeded, but no internet egress was verified through ${server.endpoint}. " +
                        "Verify IP forwarding (net.ipv4.ip_forward=1), NAT masquerading, and DNS routing on the server."
                    _connectionState.value = VpnConnectionState.Error(errMsg, server)
                    onErrorRecorded(server, errMsg)
                    return@launch
                }

                val connectedAt = System.currentTimeMillis()
                _telemetry.update {
                    it.copy(
                        publicIp = verifiedGeo.ip,
                        verifiedCountryCode = verifiedGeo.countryCode,
                        verifiedCountryName = verifiedGeo.countryName,
                        verifiedCity = verifiedGeo.city
                    )
                }
                _connectionState.value = VpnConnectionState.Connected(
                    server = server,
                    connectedSinceEpochMs = connectedAt,
                    verifiedCountryCode = verifiedGeo.countryCode,
                    verifiedCountryName = verifiedGeo.countryName,
                    verifiedCity = verifiedGeo.city,
                    verifiedExitIp = verifiedGeo.ip
                )
                AegisTunnelService.updateNotification(
                    appContext,
                    "Connected · ${verifiedGeo.countryName}",
                    "${verifiedGeo.city} · Exit IP ${verifiedGeo.ip}"
                )
                registerNetworkSwitchCallback(appContext, onErrorRecorded)
                startTelemetryLoop(appContext, goBackend, server, connectedAt, verifiedGeo.countryName, onErrorRecorded)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "WireGuard connect failed", e)
                runCatching { getOrCreateBackend(appContext).setState(aegisTunnel, Tunnel.State.DOWN, null) }
                AegisTunnelService.stop(appContext)
                val errMsg = e.localizedMessage ?: "Failed to establish WireGuard tunnel."
                _connectionState.value = VpnConnectionState.Error(errMsg, server)
                onErrorRecorded(server, errMsg)
            }
        }
    }

    fun disconnect(context: Context) {
        val appContext = context.applicationContext
        connectJob?.cancel()
        monitorJob?.cancel()
        unregisterNetworkSwitchCallback()
        scope.launch {
            runCatching {
                backend?.setState(aegisTunnel, Tunnel.State.DOWN, null)
            }
            activeServer = null
            activeConfig = null
            _liveReputation.value = null
            _connectionState.value = VpnConnectionState.Disconnected
            _telemetry.update {
                it.copy(
                    verifiedCountryCode = null,
                    verifiedCountryName = null,
                    verifiedCity = null,
                    downloadBytesPerSec = 0L,
                    uploadBytesPerSec = 0L,
                    totalRxBytes = 0L,
                    totalTxBytes = 0L,
                    durationSec = 0L,
                    lastHandshakeEpochMs = 0L
                )
            }
            AegisTunnelService.stop(appContext)
            refreshUnprotectedPublicIp()
        }
    }

    suspend fun refreshUnprotectedPublicIp() {
        val ipInfo = NetworkDiagnosticsClient.fetchPublicIps()
        _telemetry.update {
            it.copy(
                publicIp = ipInfo.first ?: it.publicIp,
                publicIpv6 = ipInfo.second
            )
        }
    }

    private suspend fun awaitHandshakeOrTimeout(
        goBackend: GoBackend,
        timeoutMs: Long
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        var nextProbeAt = System.currentTimeMillis() + 300L
        while (System.currentTimeMillis() < deadline) {
            val now = System.currentTimeMillis()
            if (now >= nextProbeAt) {
                nextProbeAt = now + 2500L
                scope.launch {
                    NetworkDiagnosticsClient.fetchPublicIps()
                }
            }
            val stats = runCatching { goBackend.getStatistics(aegisTunnel) }.getOrNull()
            if (stats != null) {
                val hasHandshake = stats.peers().any { peerKey ->
                    (stats.peer(peerKey)?.latestHandshakeEpochMillis ?: 0L) > 0L
                }
                if (hasHandshake) return true
            }
            delay(400L)
        }
        return false
    }

    private fun startTelemetryLoop(
        appContext: Context,
        goBackend: GoBackend,
        server: VpnServer,
        connectedAtMs: Long,
        verifiedCountryName: String,
        onErrorRecorded: (VpnServer, String) -> Unit
    ) {
        monitorJob?.cancel()
        monitorJob = scope.launch {
            // Fetch actual post-tunnel external IPv6, ping & live ASN/proxy reputation
            val initialIps = NetworkDiagnosticsClient.fetchPublicIps()
            val initialPing = NetworkDiagnosticsClient.measureTcpLatencyMs(server.hostOnly, server.portOnly)
            val resolvedIp = initialIps.first ?: _telemetry.value.publicIp
            _telemetry.update {
                it.copy(
                    publicIp = resolvedIp,
                    publicIpv6 = initialIps.second,
                    pingMs = initialPing
                )
            }
            resolvedIp?.let { activeVpnIp ->
                scope.launch {
                    val rep = NetworkDiagnosticsClient.inspectIpReputation(
                        ip = activeVpnIp,
                        backendApiUrl = activeOptions.backendApiUrl
                    )
                    if (_connectionState.value is VpnConnectionState.Connected) {
                        _liveReputation.value = rep
                    }
                }
            }

            var prevRx = 0L
            var prevTx = 0L
            var tick = 0

            while (isActive) {
                val tunnelState = runCatching { goBackend.getState(aegisTunnel) }.getOrNull()
                if (tunnelState != Tunnel.State.UP) {
                    if (activeOptions.autoReconnect) {
                        attemptReconnect(appContext, server, "Tunnel dropped unexpectedly", onErrorRecorded)
                    } else {
                        _connectionState.value = VpnConnectionState.Disconnected
                        AegisTunnelService.stop(appContext)
                    }
                    break
                }

                val stats = runCatching { goBackend.getStatistics(aegisTunnel) }.getOrNull()
                if (stats != null) {
                    val totalRx = stats.totalRx()
                    val totalTx = stats.totalTx()
                    val rxDelta = (totalRx - prevRx).coerceAtLeast(0L)
                    val txDelta = (totalTx - prevTx).coerceAtLeast(0L)
                    prevRx = totalRx
                    prevTx = totalTx

                    val latestHandshake = stats.peers()
                        .mapNotNull { stats.peer(it)?.latestHandshakeEpochMillis }
                        .maxOrNull() ?: 0L

                    val durationSec = ((System.currentTimeMillis() - connectedAtMs) / 1000L).coerceAtLeast(0L)

                    _telemetry.update {
                        it.copy(
                            downloadBytesPerSec = rxDelta,
                            uploadBytesPerSec = txDelta,
                            totalRxBytes = totalRx,
                            totalTxBytes = totalTx,
                            durationSec = durationSec,
                            lastHandshakeEpochMs = latestHandshake
                        )
                    }

                    if (tick % 3 == 0) {
                        AegisTunnelService.updateNotification(
                            appContext,
                            "Connected · $verifiedCountryName",
                            "↓ ${formatRate(rxDelta)}  ↑ ${formatRate(txDelta)}"
                        )
                    }

                    // Refresh ping every 15s
                    if (tick > 0 && tick % 15 == 0) {
                        val ping = NetworkDiagnosticsClient.measureTcpLatencyMs(server.hostOnly, server.portOnly)
                        _telemetry.update { it.copy(pingMs = ping) }
                    }
                }
                tick++
                delay(1000L)
            }
        }
    }

    private fun registerNetworkSwitchCallback(
        appContext: Context,
        onErrorRecorded: (VpnServer, String) -> Unit
    ) {
        unregisterNetworkSwitchCallback()
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        connectivityManager = cm

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val handle = network.networkHandle
                val previous = lastNetworkHandle
                lastNetworkHandle = handle
                val server = activeServer
                if (previous != null && previous != handle && server != null && activeOptions.autoReconnect) {
                    Log.i(TAG, "Underlying network switched (Wi-Fi/Cellular); rebinding WireGuard tunnel")
                    scope.launch {
                        attemptReconnect(appContext, server, "Network switched (Wi-Fi / Cellular)", onErrorRecorded)
                    }
                }
            }

            override fun onLost(network: Network) {
                val server = activeServer ?: return
                if (activeOptions.autoReconnect && _connectionState.value is VpnConnectionState.Connected) {
                    _connectionState.value = VpnConnectionState.Reconnecting(
                        server = server,
                        attempt = 1,
                        reason = "Waiting for network connectivity…"
                    )
                }
            }
        }
        networkCallback = callback
        runCatching { cm.registerNetworkCallback(request, callback) }
    }

    private fun unregisterNetworkSwitchCallback() {
        val callback = networkCallback ?: return
        runCatching { connectivityManager?.unregisterNetworkCallback(callback) }
        networkCallback = null
        lastNetworkHandle = null
    }

    private suspend fun attemptReconnect(
        appContext: Context,
        server: VpnServer,
        reason: String,
        onErrorRecorded: (VpnServer, String) -> Unit
    ) {
        if (!isReconnecting.compareAndSet(false, true)) return
        try {
            val goBackend = getOrCreateBackend(appContext)
            val wgConfig = activeConfig ?: return

            for (attempt in 1..MAX_RECONNECT_ATTEMPTS) {
                _connectionState.value = VpnConnectionState.Reconnecting(server, attempt, reason)
                AegisTunnelService.updateNotification(
                    appContext,
                    "Reconnecting (${attempt}/$MAX_RECONNECT_ATTEMPTS)…",
                    reason
                )
                delay(attempt * 1500L)
                runCatching { goBackend.setState(aegisTunnel, Tunnel.State.DOWN, null) }
                val started = runCatching {
                    goBackend.setState(aegisTunnel, Tunnel.State.UP, wgConfig)
                    awaitHandshakeOrTimeout(goBackend, 10_000L)
                }.getOrDefault(false)

                if (started) {
                    val verifiedGeo = NetworkDiagnosticsClient.verifyTunnelExitGeolocation()
                    val now = System.currentTimeMillis()
                    val verifiedName = verifiedGeo?.countryName ?: server.countryName
                    _telemetry.update {
                        it.copy(
                            publicIp = verifiedGeo?.ip ?: it.publicIp,
                            verifiedCountryCode = verifiedGeo?.countryCode,
                            verifiedCountryName = verifiedGeo?.countryName,
                            verifiedCity = verifiedGeo?.city
                        )
                    }
                    _connectionState.value = VpnConnectionState.Connected(
                        server = server,
                        connectedSinceEpochMs = now,
                        verifiedCountryCode = verifiedGeo?.countryCode,
                        verifiedCountryName = verifiedGeo?.countryName,
                        verifiedCity = verifiedGeo?.city,
                        verifiedExitIp = verifiedGeo?.ip
                    )
                    startTelemetryLoop(appContext, goBackend, server, now, verifiedName, onErrorRecorded)
                    return
                }
            }

            runCatching { goBackend.setState(aegisTunnel, Tunnel.State.DOWN, null) }
            AegisTunnelService.stop(appContext)
            val errMsg = "Reconnection failed after $MAX_RECONNECT_ATTEMPTS attempts ($reason)."
            _connectionState.value = VpnConnectionState.Error(errMsg, server)
            onErrorRecorded(server, errMsg)
        } finally {
            isReconnecting.set(false)
        }
    }

    fun formatRate(bytesPerSec: Long): String = when {
        bytesPerSec >= 1_000_000L -> String.format("%.2f MB/s", bytesPerSec / 1_000_000.0)
        bytesPerSec >= 1_000L -> String.format("%.1f KB/s", bytesPerSec / 1_000.0)
        else -> "$bytesPerSec B/s"
    }

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1_073_741_824L -> String.format("%.2f GB", bytes / 1_073_741_824.0)
        bytes >= 1_048_576L -> String.format("%.2f MB", bytes / 1_048_576.0)
        bytes >= 1_024L -> String.format("%.1f KB", bytes / 1_024.0)
        else -> "$bytes B"
    }
}
