package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.domain.model.ReputationStatus
import com.example.domain.model.SubscriptionTier
import com.example.domain.model.VpnServer

/**
 * Local device settings & membership state persisted via Jetpack DataStore Preferences.
 */
data class UserSettings(
    val autoConnect: Boolean = false,
    val killSwitch: Boolean = true,
    val dnsProtection: Boolean = true,
    val ipv6Protection: Boolean = true,
    val dnsProvider: String = "CLOUDFLARE",
    val customDns: String? = null,
    val protocol: String = "WIREGUARD",
    val language: String = "en",
    val darkTheme: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val preferredCountryCode: String? = PinnedUsServerConfig.DEFAULT_COUNTRY_CODE,
    val selectedServerId: String? = null,
    val backendApiUrl: String? = PinnedUsServerConfig.defaultBackendUrlOrNull(),
    val subscriptionTier: String = "FREE",
    val dedicatedIp: String? = null,
    val excludedAppPackages: Set<String> = emptySet()
)

/**
 * Room entity storing configured operational WireGuard nodes (both user-imported custom profiles
 * and locally/fleet-managed operational endpoints). Private keys are NEVER stored here—they remain
 * encrypted in Android Keystore via KeystoreCryptoManager.
 */
@Entity(tableName = "vpn_servers")
data class VpnServerEntity(
    @PrimaryKey val id: String,
    val label: String,
    val countryCode: String,
    val countryName: String,
    val city: String,
    val hostname: String,
    val endpoint: String,
    val publicKey: String,
    val interfaceAddress: String,
    val allowedIps: String,
    val dnsServers: String,
    val mtu: Int,
    val persistentKeepalive: Int,
    val tier: String,
    val dedicatedIp: Boolean,
    val operational: Boolean,
    val serverLoad: Int,
    val uptimePercent: Int,
    val reputationScore: Int,
    val reputationStatus: String,
    val asnType: String,
    val isCustom: Boolean,
    val createdAtMs: Long,
    val updatedAtMs: Long
) {
    fun toDomain(): VpnServer = VpnServer(
        id = id,
        label = label.ifBlank { hostname.ifBlank { "$countryName · $city" } },
        countryCode = countryCode,
        countryName = countryName,
        city = city,
        hostname = hostname,
        endpoint = endpoint,
        publicKey = publicKey,
        interfaceAddress = interfaceAddress,
        allowedIps = allowedIps,
        dnsServers = dnsServers,
        mtu = mtu,
        persistentKeepalive = persistentKeepalive,
        tier = SubscriptionTier.fromRaw(tier),
        dedicatedIp = dedicatedIp,
        operational = operational,
        serverLoad = serverLoad,
        uptimePercent = uptimePercent,
        reputationScore = reputationScore,
        reputationStatus = ReputationStatus.fromRaw(reputationStatus),
        asnType = asnType,
        isCustom = isCustom
    )
}

/**
 * Room entity for on-device diagnostic & connection error history.
 */
@Entity(tableName = "diagnostic_logs")
data class DiagnosticLogEntity(
    @PrimaryKey val id: String,
    val serverId: String,
    val serverLabel: String,
    val eventType: String,
    val publicIp: String,
    val dnsLeakSafe: Boolean,
    val ipv6LeakSafe: Boolean,
    val latencyMs: Int,
    val reputationStatus: String,
    val message: String,
    val createdAtMs: Long
)
