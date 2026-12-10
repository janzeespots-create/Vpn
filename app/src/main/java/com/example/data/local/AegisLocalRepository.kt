package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.aegisSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "aegis_vpn_settings"
)

/**
 * Local device repository backed by Room (servers & diagnostics) and Jetpack DataStore (settings).
 * Requires no Firebase sign-in or cloud account; private WireGuard keys stay encrypted in Android Keystore.
 */
class AegisLocalRepository(
    private val appContext: Context,
    private val dao: AegisDao = AegisDatabase.getInstance(appContext).aegisDao()
) {

    private object Keys {
        val AUTO_CONNECT = booleanPreferencesKey("auto_connect")
        val KILL_SWITCH = booleanPreferencesKey("kill_switch")
        val DNS_PROTECTION = booleanPreferencesKey("dns_protection")
        val IPV6_PROTECTION = booleanPreferencesKey("ipv6_protection")
        val DNS_PROVIDER = stringPreferencesKey("dns_provider")
        val CUSTOM_DNS = stringPreferencesKey("custom_dns")
        val PROTOCOL = stringPreferencesKey("protocol")
        val LANGUAGE = stringPreferencesKey("language")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val PREFERRED_COUNTRY_CODE = stringPreferencesKey("preferred_country_code")
        val SELECTED_SERVER_ID = stringPreferencesKey("selected_server_id")
        val BACKEND_API_URL = stringPreferencesKey("backend_api_url")
        val SUBSCRIPTION_TIER = stringPreferencesKey("subscription_tier")
        val DEDICATED_IP = stringPreferencesKey("dedicated_ip")
        val EXCLUDED_APP_PACKAGES = stringPreferencesKey("excluded_app_packages")
    }

    val userSettings: Flow<UserSettings> = appContext.aegisSettingsDataStore.data.map { prefs ->
        UserSettings(
            autoConnect = prefs[Keys.AUTO_CONNECT] ?: false,
            killSwitch = prefs[Keys.KILL_SWITCH] ?: true,
            dnsProtection = prefs[Keys.DNS_PROTECTION] ?: true,
            ipv6Protection = prefs[Keys.IPV6_PROTECTION] ?: true,
            dnsProvider = prefs[Keys.DNS_PROVIDER] ?: "CLOUDFLARE",
            customDns = prefs[Keys.CUSTOM_DNS]?.takeIf { it.isNotBlank() },
            protocol = prefs[Keys.PROTOCOL] ?: "WIREGUARD",
            language = prefs[Keys.LANGUAGE] ?: "en",
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
            preferredCountryCode = prefs[Keys.PREFERRED_COUNTRY_CODE]?.takeIf { it.isNotBlank() }
                ?: PinnedUsServerConfig.DEFAULT_COUNTRY_CODE,
            selectedServerId = prefs[Keys.SELECTED_SERVER_ID]?.takeIf { it.isNotBlank() },
            backendApiUrl = prefs[Keys.BACKEND_API_URL]?.takeIf { it.isNotBlank() }
                ?: PinnedUsServerConfig.defaultBackendUrlOrNull(),
            subscriptionTier = prefs[Keys.SUBSCRIPTION_TIER] ?: "FREE",
            dedicatedIp = prefs[Keys.DEDICATED_IP]?.takeIf { it.isNotBlank() },
            excludedAppPackages = prefs[Keys.EXCLUDED_APP_PACKAGES]
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toSet()
                ?: emptySet()
        )
    }

    val managedServers: Flow<List<VpnServerEntity>> = dao.observeManagedServers()
    val customServers: Flow<List<VpnServerEntity>> = dao.observeCustomServers()
    val diagnosticLogs: Flow<List<DiagnosticLogEntity>> = dao.observeDiagnosticLogs()

    suspend fun updateSettings(updates: Map<String, Any?>): Result<Unit> = runCatching {
        appContext.aegisSettingsDataStore.edit { prefs ->
            updates.forEach { (key, value) ->
                when (key) {
                    "autoConnect" -> (value as? Boolean)?.let { prefs[Keys.AUTO_CONNECT] = it }
                    "killSwitch" -> (value as? Boolean)?.let { prefs[Keys.KILL_SWITCH] = it }
                    "dnsProtection" -> (value as? Boolean)?.let { prefs[Keys.DNS_PROTECTION] = it }
                    "ipv6Protection" -> (value as? Boolean)?.let { prefs[Keys.IPV6_PROTECTION] = it }
                    "dnsProvider" -> (value as? String)?.let { prefs[Keys.DNS_PROVIDER] = it }
                    "customDns" -> {
                        val str = (value as? String)?.trim().orEmpty()
                        if (str.isEmpty()) prefs.remove(Keys.CUSTOM_DNS) else prefs[Keys.CUSTOM_DNS] = str
                    }
                    "protocol" -> (value as? String)?.let { prefs[Keys.PROTOCOL] = it }
                    "language" -> (value as? String)?.let { prefs[Keys.LANGUAGE] = it }
                    "darkTheme" -> (value as? Boolean)?.let { prefs[Keys.DARK_THEME] = it }
                    "notificationsEnabled" -> (value as? Boolean)?.let { prefs[Keys.NOTIFICATIONS_ENABLED] = it }
                    "preferredCountryCode" -> {
                        val str = (value as? String)?.trim().orEmpty()
                        if (str.isEmpty()) prefs.remove(Keys.PREFERRED_COUNTRY_CODE) else prefs[Keys.PREFERRED_COUNTRY_CODE] = str
                    }
                    "backendApiUrl" -> {
                        val str = (value as? String)?.trim().orEmpty()
                        if (str.isEmpty()) prefs.remove(Keys.BACKEND_API_URL) else prefs[Keys.BACKEND_API_URL] = str
                    }
                    "selectedServerId" -> {
                        val str = (value as? String)?.trim().orEmpty()
                        if (str.isEmpty()) prefs.remove(Keys.SELECTED_SERVER_ID) else prefs[Keys.SELECTED_SERVER_ID] = str
                    }
                    "excludedAppPackages" -> {
                        @Suppress("UNCHECKED_CAST")
                        val list = (value as? Collection<*>)?.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()
                        if (list.isEmpty()) {
                            prefs.remove(Keys.EXCLUDED_APP_PACKAGES)
                        } else {
                            prefs[Keys.EXCLUDED_APP_PACKAGES] = list.distinct().joinToString(",")
                        }
                    }
                }
            }
        }
    }

    suspend fun saveSelectedServerId(serverId: String?): Result<Unit> = runCatching {
        appContext.aegisSettingsDataStore.edit { prefs ->
            val clean = serverId?.trim().orEmpty()
            if (clean.isEmpty()) {
                prefs.remove(Keys.SELECTED_SERVER_ID)
            } else {
                prefs[Keys.SELECTED_SERVER_ID] = clean
            }
        }
    }

    suspend fun saveCustomServer(
        serverId: String?,
        label: String,
        countryCode: String,
        countryName: String,
        city: String,
        endpoint: String,
        publicKey: String,
        interfaceAddress: String,
        allowedIps: String,
        dnsServers: String,
        mtu: Int,
        persistentKeepalive: Int
    ): Result<String> = runCatching {
        val id = serverId?.takeIf { it.isNotBlank() } ?: "custom_${UUID.randomUUID().toString().take(12)}"
        val now = System.currentTimeMillis()
        dao.upsertServer(
            VpnServerEntity(
                id = id,
                label = label,
                countryCode = countryCode,
                countryName = countryName,
                city = city,
                hostname = label,
                endpoint = endpoint,
                publicKey = publicKey,
                interfaceAddress = interfaceAddress,
                allowedIps = allowedIps,
                dnsServers = dnsServers,
                mtu = mtu,
                persistentKeepalive = persistentKeepalive,
                tier = "FREE",
                dedicatedIp = false,
                operational = true,
                serverLoad = 0,
                uptimePercent = 100,
                reputationScore = 85,
                reputationStatus = "UNVERIFIED",
                asnType = "USER_WIREGUARD",
                isCustom = true,
                createdAtMs = now,
                updatedAtMs = now
            )
        )
        id
    }

    suspend fun saveFleetServer(
        existingId: String?,
        countryCode: String,
        countryName: String,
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
    ): Result<String> = runCatching {
        val id = existingId?.takeIf { it.isNotBlank() } ?: "node_${UUID.randomUUID().toString().take(12)}"
        val now = System.currentTimeMillis()
        dao.upsertServer(
            VpnServerEntity(
                id = id,
                label = hostname.ifBlank { "$countryName · $city" },
                countryCode = countryCode,
                countryName = countryName,
                city = city,
                hostname = hostname,
                endpoint = endpoint,
                publicKey = publicKey,
                interfaceAddress = "10.66.66.2/32",
                allowedIps = allowedIps,
                dnsServers = dnsServers,
                mtu = mtu,
                persistentKeepalive = 25,
                tier = tier,
                dedicatedIp = dedicatedIp,
                operational = operational,
                serverLoad = serverLoad,
                uptimePercent = uptimePercent,
                reputationScore = reputationScore,
                reputationStatus = reputationStatus,
                asnType = asnType,
                isCustom = false,
                createdAtMs = now,
                updatedAtMs = now
            )
        )
        id
    }

    suspend fun upsertServerEntity(server: VpnServerEntity): Result<Unit> = runCatching {
        dao.upsertServer(server)
    }

    suspend fun replaceManagedServersFromBackend(servers: List<VpnServerEntity>): Result<Unit> = runCatching {
        dao.clearManagedServers()
        if (servers.isNotEmpty()) {
            dao.upsertServers(servers)
        }
    }

    suspend fun toggleServerOperational(serverId: String, operational: Boolean): Result<Unit> = runCatching {
        dao.updateServerOperational(serverId, operational, System.currentTimeMillis())
    }

    suspend fun deleteServer(serverId: String): Result<Unit> = runCatching {
        dao.deleteServerById(serverId)
    }

    suspend fun recordDiagnosticLog(
        serverId: String,
        serverLabel: String,
        eventType: String,
        publicIp: String,
        dnsLeakSafe: Boolean,
        ipv6LeakSafe: Boolean,
        latencyMs: Int,
        reputationStatus: String,
        message: String
    ): Result<Unit> = runCatching {
        dao.insertDiagnosticLog(
            DiagnosticLogEntity(
                id = "log_${UUID.randomUUID().toString().take(12)}",
                serverId = serverId,
                serverLabel = serverLabel,
                eventType = eventType,
                publicIp = publicIp,
                dnsLeakSafe = dnsLeakSafe,
                ipv6LeakSafe = ipv6LeakSafe,
                latencyMs = latencyMs,
                reputationStatus = reputationStatus,
                message = message.take(500),
                createdAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun clearDiagnosticLogs(): Result<Unit> = runCatching {
        dao.clearDiagnosticLogs()
    }
}
