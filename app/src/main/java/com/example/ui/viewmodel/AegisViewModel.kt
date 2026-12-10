package com.example.ui.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AegisLocalRepository
import com.example.data.local.DiagnosticLogEntity
import com.example.data.local.PinnedUsServerConfig
import com.example.data.local.UserSettings
import com.example.data.local.VpnServerEntity
import com.example.data.network.AegisApiClientFactory
import com.example.data.network.CloudflareWarpProvisioner
import com.example.data.network.DeviceAuthRequest
import com.example.data.network.NetworkDiagnosticsClient
import com.example.data.network.PeerProvisionRequest
import com.example.data.network.PeerRevokeRequest
import com.example.domain.model.CountryCatalog
import com.example.domain.model.DiagnosticsReport
import com.example.domain.model.DnsProvider
import com.example.domain.model.ReputationReport
import com.example.domain.model.ReputationStatus
import com.example.domain.model.SmartSelectionResult
import com.example.domain.model.SubscriptionTier
import com.example.domain.model.TunnelTelemetry
import com.example.domain.model.VpnConnectionState
import com.example.domain.model.VpnServer
import com.example.domain.selector.SmartServerSelector
import com.example.security.KeystoreCryptoManager
import com.example.vpn.TunnelSecurityOptions
import com.example.vpn.WireGuardConfParser
import com.example.vpn.WireGuardConfigBuilder
import com.example.vpn.WireGuardEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class AegisUiState(
    val userProfile: UserSettings = UserSettings(),
    val devicePublicKey: String = "",
    val managedServers: List<VpnServer> = emptyList(),
    val customServers: List<VpnServer> = emptyList(),
    val selectedServer: VpnServer? = null,
    val smartRecommendation: SmartSelectionResult = SmartSelectionResult(null, 0, emptyList(), emptyList()),
    val connectionState: VpnConnectionState = VpnConnectionState.Disconnected,
    val telemetry: TunnelTelemetry = TunnelTelemetry(),
    val liveReputation: ReputationReport? = null,
    val diagnosticsReport: DiagnosticsReport? = null,
    val isRunningDiagnostics: Boolean = false,
    val isPingingServers: Boolean = false,
    val diagnosticLogs: List<DiagnosticLogEntity> = emptyList(),
    val statusBanner: String? = null,
    val errorBanner: String? = null,
    val isLoadingServers: Boolean = false,
    val isProvisioningAutoNode: Boolean = false
) {
    val allOperationalServers: List<VpnServer>
        get() = (managedServers.filter { it.operational } + customServers)
}

class AegisViewModel(
    private val appContext: Context,
    private val repository: AegisLocalRepository,
    private val keystore: KeystoreCryptoManager
) : ViewModel() {

    private companion object {
        const val TAG = "AegisViewModel"
        const val STOP_TIMEOUT_MS = 5000L
    }

    private val _devicePublicKey = MutableStateFlow("")
    private val _selectedServerId = MutableStateFlow<String?>(null)
    private val _measuredPings = MutableStateFlow<Map<String, Int?>>(emptyMap())
    private val _diagnosticsReport = MutableStateFlow<DiagnosticsReport?>(null)
    private val _isRunningDiagnostics = MutableStateFlow(false)
    private val _isPingingServers = MutableStateFlow(false)
    private val _isProvisioningAutoNode = MutableStateFlow(false)
    private val provisionMutex = Mutex()
    private val _statusBanner = MutableStateFlow<String?>(null)
    private val _errorBanner = MutableStateFlow<String?>(null)

    private val userSettingsFlow: StateFlow<UserSettings> = repository.userSettings
        .catch { error ->
            Log.w(TAG, "Error observing local settings", error)
            emit(UserSettings())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UserSettings()
        )

    private val managedServersFlow: StateFlow<List<VpnServer>> = repository.managedServers
        .map { list -> list.map { it.toDomain() } }
        .catch { error ->
            Log.w(TAG, "Error observing managed servers", error)
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = emptyList()
        )

    private val customServersFlow: StateFlow<List<VpnServer>> = repository.customServers
        .map { list -> list.map { it.toDomain() } }
        .catch { error ->
            Log.w(TAG, "Error observing custom servers", error)
            emit(emptyList())
        }
        .combine(_measuredPings) { servers, pings ->
            servers.map { it.copy(measuredPingMs = pings[it.id] ?: it.measuredPingMs) }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = emptyList()
        )

    private val diagnosticLogsFlow: StateFlow<List<DiagnosticLogEntity>> = repository.diagnosticLogs
        .catch { error ->
            Log.w(TAG, "Error observing diagnostic logs", error)
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = emptyList()
        )

    val uiState: StateFlow<AegisUiState> = combine(
        combine(
            userSettingsFlow,
            _devicePublicKey,
            managedServersFlow,
            customServersFlow
        ) { profile, pubKey, managed, custom ->
            ServerCoreSlice(profile, pubKey, managed, custom)
        },
        combine(
            _selectedServerId,
            _measuredPings,
            WireGuardEngine.connectionState,
            WireGuardEngine.telemetry,
            WireGuardEngine.liveReputation
        ) { selectedId, pings, connState, telemetry, liveRep ->
            ConnectionSlice(selectedId, pings, connState, telemetry, liveRep)
        },
        combine(
            _diagnosticsReport,
            _isRunningDiagnostics,
            _isPingingServers,
            diagnosticLogsFlow
        ) { diag, runningDiag, pinging, logs ->
            DiagnosticsSlice(diag, runningDiag, pinging, logs)
        },
        combine(
            _statusBanner,
            _errorBanner,
            _isProvisioningAutoNode
        ) { status, error, provisioning -> Triple(status, error, provisioning) }
    ) { core, conn, diag, banners ->
        val managedWithPings = core.managed.map { it.copy(measuredPingMs = conn.pings[it.id] ?: it.measuredPingMs) }
        val allOperational = managedWithPings.filter { it.operational } + core.custom
        val tier = SubscriptionTier.fromRaw(core.profile.subscriptionTier)
        val smart = SmartServerSelector.recommend(
            servers = allOperational,
            userTier = tier,
            preferredCountryCode = core.profile.preferredCountryCode
        )

        val effectiveSelectedId = conn.selectedId ?: core.profile.selectedServerId
        val dedicatedUsServer = allOperational.firstOrNull {
            it.id == PinnedUsServerConfig.PINNED_US_SERVER_ID
        } ?: allOperational.firstOrNull {
            it.countryCode.equals("US", ignoreCase = true) && it.id != CloudflareWarpProvisioner.AUTO_SERVER_ID
        }
        val persistedSelection = allOperational.firstOrNull { it.id == effectiveSelectedId }
        val selected = when {
            persistedSelection != null &&
                !(persistedSelection.id == CloudflareWarpProvisioner.AUTO_SERVER_ID &&
                    !persistedSelection.countryCode.equals("US", ignoreCase = true) &&
                    dedicatedUsServer != null) -> persistedSelection
            dedicatedUsServer != null -> dedicatedUsServer
            else -> smart.recommended ?: allOperational.firstOrNull()
        }

        AegisUiState(
            userProfile = core.profile,
            devicePublicKey = core.pubKey,
            managedServers = managedWithPings,
            customServers = core.custom,
            selectedServer = selected,
            smartRecommendation = smart,
            connectionState = conn.connState,
            telemetry = conn.telemetry,
            liveReputation = conn.liveRep,
            diagnosticsReport = diag.report,
            isRunningDiagnostics = diag.runningDiag,
            isPingingServers = diag.pinging,
            diagnosticLogs = diag.logs,
            statusBanner = banners.first,
            errorBanner = banners.second,
            isLoadingServers = false,
            isProvisioningAutoNode = banners.third
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = AegisUiState()
    )

    init {
        bootstrapDevice()
    }

    private fun bootstrapDevice() {
        viewModelScope.launch {
            val pubKey = runCatching { keystore.getDevicePublicKey() }.getOrDefault("")
            if (pubKey.isNotBlank()) {
                _devicePublicKey.value = pubKey
            }

            val savedSettings = runCatching { repository.userSettings.first() }.getOrDefault(UserSettings())
            if (!savedSettings.selectedServerId.isNullOrBlank()) {
                _selectedServerId.value = savedSettings.selectedServerId
            }

            // 1. Always seed the build-time Pinned United States WireGuard server when configured in Secrets/BuildConfig
            val pinnedUsEntity = PinnedUsServerConfig.buildPinnedUsServerEntity()
            if (pinnedUsEntity != null) {
                repository.upsertServerEntity(pinnedUsEntity)
                if (_selectedServerId.value.isNullOrBlank()) {
                    _selectedServerId.value = pinnedUsEntity.id
                    repository.saveSelectedServerId(pinnedUsEntity.id)
                }
            }

            // 2. If a Backend API URL is bundled/configured, sync operational fleet servers automatically
            val backendUrl = savedSettings.backendApiUrl?.trim().orEmpty()
            if (backendUrl.startsWith("https://")) {
                syncOperationalServersSilent(backendUrl)
            }

            // 3. Fallback: auto-provision a real operational Cloudflare WireGuard node on first launch
            val existingManaged = runCatching { repository.managedServers.first() }.getOrDefault(emptyList())
            val existingCustom = runCatching { repository.customServers.first() }.getOrDefault(emptyList())
            val hasOperational = existingManaged.any { it.operational } || existingCustom.isNotEmpty()
            if (!hasOperational && pubKey.isNotBlank()) {
                provisionAutoWireGuardNode(pubKey = pubKey, silentSuccess = true)
            }

            WireGuardEngine.refreshUnprotectedPublicIp()
        }
    }

    private suspend fun fetchBackendBearerToken(url: String): String? {
        val api = AegisApiClientFactory.create(url) ?: return null
        val pubKey = runCatching { keystore.getDevicePublicKey() }.getOrDefault("")
        if (pubKey.isBlank()) return null
        return runCatching {
            val auth = api.issueDeviceToken(DeviceAuthRequest(clientPublicKey = pubKey))
            "Bearer ${auth.token}"
        }.getOrNull()
    }

    private suspend fun syncOperationalServersSilent(url: String) {
        val api = AegisApiClientFactory.create(url) ?: return
        val bearer = fetchBackendBearerToken(url)
        runCatching { api.listOperationalServers(bearerToken = bearer) }.onSuccess { dtos ->
            val now = System.currentTimeMillis()
            val entities = dtos.filter { it.operational }.map { dto ->
                VpnServerEntity(
                    id = dto.id,
                    label = dto.hostname.ifBlank { "${dto.countryName} · ${dto.city}" },
                    countryCode = dto.countryCode,
                    countryName = dto.countryName,
                    city = dto.city,
                    hostname = dto.hostname,
                    endpoint = dto.endpoint,
                    publicKey = dto.publicKey,
                    interfaceAddress = "10.66.66.2/32",
                    allowedIps = dto.allowedIps,
                    dnsServers = dto.dnsServers,
                    mtu = dto.mtu,
                    persistentKeepalive = 25,
                    tier = dto.tier,
                    dedicatedIp = dto.dedicatedIp,
                    operational = dto.operational,
                    serverLoad = dto.serverLoad,
                    uptimePercent = dto.uptimePercent,
                    reputationScore = dto.reputationScore,
                    reputationStatus = dto.reputationStatus,
                    asnType = dto.asnType,
                    isCustom = false,
                    createdAtMs = now,
                    updatedAtMs = now
                )
            }
            if (entities.isNotEmpty()) {
                val pinned = PinnedUsServerConfig.buildPinnedUsServerEntity()
                val combined = if (pinned != null && entities.none { it.id == pinned.id }) {
                    listOf(pinned) + entities
                } else {
                    entities
                }
                repository.replaceManagedServersFromBackend(combined)
            }
        }
    }

    fun autoProvisionDefaultNode() {
        viewModelScope.launch {
            val pubKey = runCatching { keystore.getDevicePublicKey() }.getOrDefault("")
            if (pubKey.isBlank()) {
                _errorBanner.value = "Unable to initialize Android Keystore WireGuard keypair."
                return@launch
            }
            _devicePublicKey.value = pubKey
            provisionAutoWireGuardNode(pubKey = pubKey, silentSuccess = false)
        }
    }

    private suspend fun provisionAutoWireGuardNode(
        pubKey: String,
        silentSuccess: Boolean,
        forceRefresh: Boolean = false
    ): VpnServer? = provisionMutex.withLock {
        if (!forceRefresh) {
            val alreadyReady = runCatching {
                repository.managedServers.first().firstOrNull { it.operational }?.toDomain()
                    ?: repository.customServers.first().firstOrNull()?.toDomain()
            }.getOrNull()
            if (alreadyReady != null) {
                _selectedServerId.value = alreadyReady.id
                return@withLock alreadyReady
            }
        }

        _isProvisioningAutoNode.value = true
        try {
            val result = CloudflareWarpProvisioner.provisionRealWireGuardNode(pubKey)
            result.fold(
                onSuccess = { entity ->
                    repository.upsertServerEntity(entity)
                    val domain = entity.toDomain()
                    _selectedServerId.value = domain.id
                    repository.saveSelectedServerId(domain.id)
                    if (!silentSuccess) {
                        _statusBanner.value = "Ready: Encrypted node provisioned (${domain.countryName} · ${domain.city})"
                    }
                    domain
                },
                onFailure = { err ->
                    Log.w(TAG, "Auto WireGuard provisioning failed: ${err.message}")
                    if (!silentSuccess) {
                        _errorBanner.value = "Could not reach WireGuard auto-setup server. Check internet connection or add a custom node."
                    }
                    null
                }
            )
        } finally {
            _isProvisioningAutoNode.value = false
        }
    }

    fun selectServer(server: VpnServer) {
        _selectedServerId.value = server.id
        viewModelScope.launch { repository.saveSelectedServerId(server.id) }
        _statusBanner.value = "Saved & Selected ${server.label} (${server.city}, ${server.countryCode})"
    }

    fun applySmartSelection() {
        val rec = uiState.value.smartRecommendation.recommended
        if (rec == null) {
            autoProvisionDefaultNode()
        } else {
            _selectedServerId.value = rec.id
            viewModelScope.launch { repository.saveSelectedServerId(rec.id) }
            _statusBanner.value = "Smart Selected: ${rec.label} (Score ${uiState.value.smartRecommendation.score}/100)"
        }
    }

    /**
     * Initiates a real WireGuard connection after Android VpnService consent has been granted.
     * If no server is provisioned yet, automatically registers this device's Keystore public key
     * with Cloudflare's global WireGuard network so 1-tap Connect works immediately.
     */
    fun connectSelectedServer(explicitServer: VpnServer? = null) {
        viewModelScope.launch {
            val state = uiState.value
            var server = explicitServer ?: state.selectedServer
            if (explicitServer != null) {
                _selectedServerId.value = explicitServer.id
                repository.saveSelectedServerId(explicitServer.id)
            }
            if (server == null) {
                val pubKey = runCatching { keystore.getDevicePublicKey() }.getOrDefault("")
                if (pubKey.isNotBlank()) {
                    _devicePublicKey.value = pubKey
                    server = provisionAutoWireGuardNode(pubKey = pubKey, silentSuccess = true)
                }
            }
            if (server == null) {
                _errorBanner.value = "Unable to auto-provision a WireGuard node. Check internet connectivity and tap Connect again."
                return@launch
            }

            val userTier = SubscriptionTier.fromRaw(state.userProfile.subscriptionTier)
            if (!server.isCustom && server.tier == SubscriptionTier.PREMIUM && userTier != SubscriptionTier.PREMIUM) {
                _errorBanner.value = "This server requires a Premium membership. Select a Free server or upgrade in Plans."
                return@launch
            }

            var resolvedServer: VpnServer = server
            val backendUrl = state.userProfile.backendApiUrl?.trim().orEmpty()
            val isBackendManaged = !server.isCustom &&
                server.id != CloudflareWarpProvisioner.AUTO_SERVER_ID &&
                server.id != PinnedUsServerConfig.PINNED_US_SERVER_ID &&
                backendUrl.startsWith("https://")

            if (isBackendManaged) {
                val api = AegisApiClientFactory.create(backendUrl)
                if (api != null) {
                    val pubKey = keystore.getDevicePublicKey()
                    val bearer = fetchBackendBearerToken(backendUrl)
                    // Step 2: Validate real-time server availability via backend health endpoint
                    val health = runCatching {
                        api.getServerHealth(bearerToken = bearer, serverId = server.id)
                    }.getOrNull()
                    if (health != null && !health.operational) {
                        _errorBanner.value = "${server.label} is currently unavailable (offline). Select another operational server."
                        return@launch
                    }

                    // Step 1: Retrieve authorized ephemeral WireGuard configuration from backend
                    val provisionResult = runCatching {
                        api.provisionWireGuardPeer(
                            bearerToken = bearer,
                            serverId = server.id,
                            request = PeerProvisionRequest(
                                clientPublicKey = pubKey,
                                ipv6Enabled = state.userProfile.ipv6Protection
                            )
                        )
                    }
                    provisionResult.onSuccess { provisioned ->
                        resolvedServer = server.copy(
                            interfaceAddress = provisioned.interfaceAddress,
                            publicKey = provisioned.serverPublicKey,
                            endpoint = provisioned.endpoint,
                            dnsServers = provisioned.dnsServers,
                            allowedIps = provisioned.allowedIps,
                            mtu = provisioned.mtu,
                            persistentKeepalive = provisioned.persistentKeepalive
                        )
                    }.onFailure { err ->
                        Log.w(TAG, "Backend peer provisioning failed: ${err.message}")
                        _errorBanner.value = "Failed to authorize US/regional server config: ${err.localizedMessage ?: "Backend unreachable"}"
                        return@launch
                    }
                }
            }

            val options = TunnelSecurityOptions(
                dnsProtection = state.userProfile.dnsProtection,
                dnsProvider = DnsProvider.fromRaw(state.userProfile.dnsProvider),
                customDns = state.userProfile.customDns.orEmpty(),
                ipv6Protection = state.userProfile.ipv6Protection,
                killSwitch = state.userProfile.killSwitch,
                autoReconnect = true,
                excludedApplications = state.userProfile.excludedAppPackages,
                backendApiUrl = state.userProfile.backendApiUrl
            )

            WireGuardEngine.connect(
                context = appContext,
                server = resolvedServer,
                options = options,
                onErrorRecorded = { failedServer, reason ->
                    viewModelScope.launch {
                        repository.recordDiagnosticLog(
                            serverId = failedServer.id,
                            serverLabel = failedServer.label,
                            eventType = "CONNECTION_ERROR",
                            publicIp = WireGuardEngine.telemetry.value.publicIp ?: "Unavailable",
                            dnsLeakSafe = false,
                            ipv6LeakSafe = false,
                            latencyMs = -1,
                            reputationStatus = failedServer.reputationStatus.name,
                            message = reason
                        )
                    }
                }
            )
        }
    }

    fun disconnect() {
        val activeState = WireGuardEngine.connectionState.value
        val backendUrl = uiState.value.userProfile.backendApiUrl?.trim().orEmpty()
        WireGuardEngine.disconnect(appContext)
        if (activeState is VpnConnectionState.Connected &&
            !activeState.server.isCustom &&
            activeState.server.id != CloudflareWarpProvisioner.AUTO_SERVER_ID &&
            activeState.server.id != PinnedUsServerConfig.PINNED_US_SERVER_ID &&
            backendUrl.startsWith("https://")
        ) {
            viewModelScope.launch {
                val api = AegisApiClientFactory.create(backendUrl) ?: return@launch
                val pubKey = runCatching { keystore.getDevicePublicKey() }.getOrDefault("")
                if (pubKey.isBlank()) return@launch
                val bearer = fetchBackendBearerToken(backendUrl)
                runCatching {
                    api.revokeWireGuardPeer(
                        bearerToken = bearer,
                        serverId = activeState.server.id,
                        request = PeerRevokeRequest(clientPublicKey = pubKey)
                    )
                }
            }
        }
    }

    fun measureAllServerPings() {
        val servers = uiState.value.allOperationalServers
        if (servers.isEmpty()) return
        viewModelScope.launch {
            _isPingingServers.value = true
            try {
                val results = servers.map { server ->
                    async {
                        val ms = NetworkDiagnosticsClient.measureTcpLatencyMs(server.hostOnly, server.portOnly)
                        server.id to ms
                    }
                }.awaitAll().toMap()
                _measuredPings.update { it + results }
                _statusBanner.value = "Updated live latency probes for ${servers.size} server(s)."
            } finally {
                _isPingingServers.value = false
            }
        }
    }

    fun runDiagnostics() {
        viewModelScope.launch {
            _isRunningDiagnostics.value = true
            try {
                val state = uiState.value
                val report = NetworkDiagnosticsClient.runFullDiagnostics(
                    context = appContext,
                    connectionState = state.connectionState,
                    selectedServer = state.selectedServer,
                    dnsProtectionEnabled = state.userProfile.dnsProtection,
                    ipv6ProtectionEnabled = state.userProfile.ipv6Protection,
                    lastHandshakeEpochMs = state.telemetry.lastHandshakeEpochMs,
                    backendApiUrl = state.userProfile.backendApiUrl
                )
                _diagnosticsReport.value = report

                val server = state.selectedServer
                repository.recordDiagnosticLog(
                    serverId = server?.id ?: "direct",
                    serverLabel = server?.label ?: "Direct Connection",
                    eventType = "DIAGNOSTIC",
                    publicIp = report.publicIpv4,
                    dnsLeakSafe = report.dnsLeakSafe,
                    ipv6LeakSafe = report.ipv6LeakSafe,
                    latencyMs = report.measuredLatencyMs ?: -1,
                    reputationStatus = report.reputation?.status?.name ?: ReputationStatus.UNVERIFIED.name,
                    message = report.notes.joinToString(" ").ifBlank { report.tunnelStatus }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _errorBanner.value = "Diagnostics check failed: ${e.localizedMessage ?: "Network unavailable"}"
            } finally {
                _isRunningDiagnostics.value = false
            }
        }
    }

    fun syncServersFromBackend() {
        val url = uiState.value.userProfile.backendApiUrl?.trim().orEmpty()
        if (!url.startsWith("https://")) {
            _errorBanner.value = "Configure an HTTPS Aegis Backend API URL in Settings first."
            return
        }
        viewModelScope.launch {
            val api = AegisApiClientFactory.create(url)
            if (api == null) {
                _errorBanner.value = "Invalid Backend API URL. Must start with https://"
                return@launch
            }
            val bearer = fetchBackendBearerToken(url)
            runCatching { api.listOperationalServers(bearerToken = bearer) }
                .onSuccess { dtos ->
                    val now = System.currentTimeMillis()
                    val entities = dtos.filter { it.operational }.map { dto ->
                        VpnServerEntity(
                            id = dto.id,
                            label = dto.hostname.ifBlank { "${dto.countryName} · ${dto.city}" },
                            countryCode = dto.countryCode,
                            countryName = dto.countryName,
                            city = dto.city,
                            hostname = dto.hostname,
                            endpoint = dto.endpoint,
                            publicKey = dto.publicKey,
                            interfaceAddress = "10.66.66.2/32",
                            allowedIps = dto.allowedIps,
                            dnsServers = dto.dnsServers,
                            mtu = dto.mtu,
                            persistentKeepalive = 25,
                            tier = dto.tier,
                            dedicatedIp = dto.dedicatedIp,
                            operational = dto.operational,
                            serverLoad = dto.serverLoad,
                            uptimePercent = dto.uptimePercent,
                            reputationScore = dto.reputationScore,
                            reputationStatus = dto.reputationStatus,
                            asnType = dto.asnType,
                            isCustom = false,
                            createdAtMs = now,
                            updatedAtMs = now
                        )
                    }
                    val pinned = PinnedUsServerConfig.buildPinnedUsServerEntity()
                    val combined = if (pinned != null && entities.none { it.id == pinned.id }) {
                        listOf(pinned) + entities
                    } else {
                        entities
                    }
                    repository.replaceManagedServersFromBackend(combined)
                    _statusBanner.value = "Synced ${entities.size} operational server(s) from backend API."
                }
                .onFailure { err ->
                    _errorBanner.value = "Backend sync failed: ${err.localizedMessage ?: "Unreachable"}"
                }
        }
    }

    fun importUsWireGuardConf(rawConfText: String, fileName: String? = null) {
        val parsed = WireGuardConfParser.parse(
            rawConfText = rawConfText,
            fallbackFileName = fileName,
            defaultCountryCode = PinnedUsServerConfig.DEFAULT_COUNTRY_CODE
        ).getOrElse { err ->
            _errorBanner.value = err.localizedMessage ?: "Invalid WireGuard .conf file."
            return
        }

        val country = CountryCatalog.byCode(parsed.countryCode)
        viewModelScope.launch {
            val result = repository.saveCustomServer(
                serverId = null,
                label = parsed.label,
                countryCode = country.code,
                countryName = country.name,
                city = parsed.city,
                endpoint = parsed.endpoint,
                publicKey = parsed.peerPublicKey,
                interfaceAddress = parsed.interfaceAddress,
                allowedIps = parsed.allowedIps,
                dnsServers = parsed.dnsServers,
                mtu = parsed.mtu,
                persistentKeepalive = parsed.persistentKeepalive
            )
            result.onSuccess { newId ->
                if (parsed.clientPrivateKey.isNotBlank()) {
                    keystore.saveCustomServerPrivateKey(newId, parsed.clientPrivateKey)
                }
                if (parsed.presharedKey.isNotBlank()) {
                    keystore.saveCustomServerPresharedKey(newId, parsed.presharedKey)
                }
                _selectedServerId.value = newId
                repository.saveSelectedServerId(newId)
                // If currently connected to a non-US Anycast edge, disconnect so next Connect uses the new US node
                val activeConn = WireGuardEngine.connectionState.value
                if (activeConn is VpnConnectionState.Connected && activeConn.server.id != newId) {
                    WireGuardEngine.disconnect(appContext)
                }
                _statusBanner.value = "US Server Ready: ${parsed.label} (${parsed.endpoint}). Tap Connect for United States IP."
            }.onFailure { err ->
                _errorBanner.value = err.localizedMessage ?: "Failed to import US WireGuard .conf."
            }
        }
    }

    fun addCustomWireGuardServer(
        label: String,
        countryCode: String,
        city: String,
        endpoint: String,
        peerPublicKey: String,
        interfaceAddress: String,
        optionalClientPrivateKey: String,
        allowedIps: String,
        dnsServers: String,
        mtu: Int,
        optionalPresharedKey: String = ""
    ) {
        if (!WireGuardConfigBuilder.isValidWireGuardKey(peerPublicKey)) {
            _errorBanner.value = "Invalid WireGuard server public key (must be valid 32-byte Base64 Curve25519 key)."
            return
        }
        if (!WireGuardConfigBuilder.isValidEndpoint(endpoint)) {
            _errorBanner.value = "Invalid endpoint format. Use host:port (for example vpn.example.com:51820)."
            return
        }
        if (optionalClientPrivateKey.isNotBlank() && !WireGuardConfigBuilder.isValidWireGuardKey(optionalClientPrivateKey)) {
            _errorBanner.value = "Invalid WireGuard client private key format."
            return
        }
        if (optionalPresharedKey.isNotBlank() && !WireGuardConfigBuilder.isValidWireGuardKey(optionalPresharedKey)) {
            _errorBanner.value = "Invalid WireGuard PresharedKey format."
            return
        }

        val country = CountryCatalog.byCode(countryCode)
        viewModelScope.launch {
            val result = repository.saveCustomServer(
                serverId = null,
                label = label.ifBlank { "${country.name} · ${city.ifBlank { "Custom" }}" },
                countryCode = country.code,
                countryName = country.name,
                city = city.ifBlank { country.name },
                endpoint = endpoint.trim(),
                publicKey = peerPublicKey.trim(),
                interfaceAddress = interfaceAddress.trim().ifBlank { "10.66.66.2/32" },
                allowedIps = allowedIps.trim().ifBlank { "0.0.0.0/0, ::/0" },
                dnsServers = dnsServers.trim().ifBlank { "1.1.1.1, 9.9.9.9" },
                mtu = mtu.coerceIn(1280, 1500),
                persistentKeepalive = 25
            )
            result.onSuccess { newId ->
                if (optionalClientPrivateKey.isNotBlank()) {
                    keystore.saveCustomServerPrivateKey(newId, optionalClientPrivateKey)
                }
                if (optionalPresharedKey.isNotBlank()) {
                    keystore.saveCustomServerPresharedKey(newId, optionalPresharedKey)
                }
                _selectedServerId.value = newId
                repository.saveSelectedServerId(newId)
                _statusBanner.value = "Saved ${country.name} WireGuard server permanently. Tap Connect to route via ${country.name}."
            }.onFailure { err ->
                _errorBanner.value = err.localizedMessage ?: "Failed to save WireGuard server."
            }
        }
    }

    fun deleteCustomServer(serverId: String) {
        viewModelScope.launch {
            repository.deleteServer(serverId)
                .onSuccess {
                    keystore.deleteCustomServerPrivateKey(serverId)
                    _statusBanner.value = "Custom WireGuard server removed."
                }
                .onFailure { err ->
                    _errorBanner.value = err.localizedMessage ?: "Failed to remove custom server."
                }
        }
    }

    fun rotateDeviceWireGuardKey() {
        viewModelScope.launch {
            runCatching { keystore.rotateDeviceKeyPair() }
                .onSuccess { (_, newPub) ->
                    _devicePublicKey.value = newPub
                    val hasAuto = uiState.value.managedServers.any { it.id == CloudflareWarpProvisioner.AUTO_SERVER_ID }
                    if (hasAuto) {
                        provisionAutoWireGuardNode(pubKey = newPub, silentSuccess = true, forceRefresh = true)
                    }
                    _statusBanner.value = "Generated new Curve25519 keypair in Android Keystore."
                }
                .onFailure { err ->
                    _errorBanner.value = "Key rotation failed: ${err.localizedMessage}"
                }
        }
    }

    fun updateSettings(updates: Map<String, Any?>) {
        viewModelScope.launch {
            repository.updateSettings(updates)
                .onFailure { err ->
                    _errorBanner.value = err.localizedMessage ?: "Failed to save settings."
                }
        }
    }

    fun toggleExcludedApp(packageName: String) {
        val clean = packageName.trim()
        if (clean.isBlank() || !clean.contains(".")) return
        viewModelScope.launch {
            val current = uiState.value.userProfile.excludedAppPackages
            val updated = if (current.contains(clean)) current - clean else current + clean
            repository.updateSettings(mapOf("excludedAppPackages" to updated))
                .onSuccess {
                    if (uiState.value.connectionState is VpnConnectionState.Connected) {
                        _statusBanner.value = "Split Tunneling updated. Reconnect VPN to apply app bypass."
                    } else {
                        _statusBanner.value = "Split Tunneling updated (${updated.size} bypassed app(s))."
                    }
                }
                .onFailure { err ->
                    _errorBanner.value = err.localizedMessage ?: "Failed to update Split Tunneling."
                }
        }
    }

    // --- Local Fleet Manager Actions ---

    fun saveFleetServer(
        existingId: String?,
        countryCode: String,
        city: String,
        hostname: String,
        endpoint: String,
        publicKey: String,
        allowedIps: String,
        dnsServers: String,
        mtu: Int,
        tier: String,
        dedicatedIp: Boolean,
        operational: Boolean,
        serverLoad: Int,
        uptimePercent: Int,
        reputationScore: Int,
        reputationStatus: String,
        asnType: String
    ) {
        if (!WireGuardConfigBuilder.isValidWireGuardKey(publicKey)) {
            _errorBanner.value = "Server public key must be a valid WireGuard Curve25519 Base64 key."
            return
        }
        if (!WireGuardConfigBuilder.isValidEndpoint(endpoint)) {
            _errorBanner.value = "Endpoint must be valid host:port (e.g. de-fra-01.example.com:51820)."
            return
        }
        val country = CountryCatalog.byCode(countryCode)
        viewModelScope.launch {
            repository.saveFleetServer(
                existingId = existingId,
                countryCode = country.code,
                countryName = country.name,
                city = city.ifBlank { country.name },
                hostname = hostname.ifBlank { "${country.code.lowercase()}-wg-01" },
                endpoint = endpoint.trim(),
                publicKey = publicKey.trim(),
                allowedIps = allowedIps,
                dnsServers = dnsServers,
                mtu = mtu,
                tier = tier,
                dedicatedIp = dedicatedIp,
                operational = operational,
                serverLoad = serverLoad,
                uptimePercent = uptimePercent,
                reputationScore = reputationScore,
                reputationStatus = reputationStatus,
                asnType = asnType
            ).onSuccess {
                _statusBanner.value = if (existingId == null) "Operational server added." else "Server configuration updated."
            }.onFailure { err ->
                _errorBanner.value = err.localizedMessage ?: "Failed to save server."
            }
        }
    }

    fun toggleFleetServerOperational(serverId: String, operational: Boolean) {
        viewModelScope.launch {
            repository.toggleServerOperational(serverId, operational)
                .onSuccess {
                    _statusBanner.value = if (operational) "Server enabled." else "Server disabled."
                }
                .onFailure { err ->
                    _errorBanner.value = err.localizedMessage ?: "Failed to update server state."
                }
        }
    }

    fun deleteFleetServer(serverId: String) {
        viewModelScope.launch {
            repository.deleteServer(serverId)
                .onSuccess { _statusBanner.value = "Server removed from fleet." }
                .onFailure { err -> _errorBanner.value = err.localizedMessage ?: "Failed to remove server." }
        }
    }

    fun clearBanners() {
        _statusBanner.value = null
        _errorBanner.value = null
    }

    private data class ServerCoreSlice(
        val profile: UserSettings,
        val pubKey: String,
        val managed: List<VpnServer>,
        val custom: List<VpnServer>
    )

    private data class ConnectionSlice(
        val selectedId: String?,
        val pings: Map<String, Int?>,
        val connState: VpnConnectionState,
        val telemetry: TunnelTelemetry,
        val liveRep: ReputationReport?
    )

    private data class DiagnosticsSlice(
        val report: DiagnosticsReport?,
        val runningDiag: Boolean,
        val pinging: Boolean,
        val logs: List<DiagnosticLogEntity>
    )
}
