package com.example.data.local

import com.example.BuildConfig
import com.example.vpn.WireGuardConfigBuilder

/**
 * Reads optional build-time United States WireGuard server settings injected via
 * AI Studio Secrets (.env) or GitHub Actions Secrets so every installed APK worldwide
 * (including phones in India or any other country) permanently seeds and connects to
 * the exact same dedicated Unicast United States WireGuard server.
 *
 * Security: Never embeds a client private key—each device generates and stores its
 * own Curve25519 private key inside Android Keystore.
 */
object PinnedUsServerConfig {

    const val PINNED_US_SERVER_ID = "aegis_pinned_us_primary"
    const val DEFAULT_COUNTRY_CODE = "US"

    fun defaultBackendUrlOrNull(): String? {
        val raw = BuildConfig.AEGIS_DEFAULT_BACKEND_URL.trim()
        return raw.takeIf { it.startsWith("https://") && !it.contains("YOUR_", ignoreCase = true) }
    }

    fun hasPinnedUsServer(): Boolean = buildPinnedUsServerEntity() != null

    fun buildPinnedUsServerEntity(): VpnServerEntity? {
        val endpoint = BuildConfig.PINNED_US_WG_ENDPOINT.trim()
        val publicKey = BuildConfig.PINNED_US_WG_PUBLIC_KEY.trim()
        if (!WireGuardConfigBuilder.isValidEndpoint(endpoint)) return null
        if (!WireGuardConfigBuilder.isValidWireGuardKey(publicKey)) return null

        val city = BuildConfig.PINNED_US_WG_CITY.trim().ifBlank { "New York" }
        val interfaceIp = BuildConfig.PINNED_US_WG_INTERFACE_IP.trim().ifBlank { "10.66.66.2/32" }
        val dns = BuildConfig.PINNED_US_WG_DNS.trim().ifBlank { "1.1.1.1, 1.0.0.1" }
        val now = System.currentTimeMillis()

        return VpnServerEntity(
            id = PINNED_US_SERVER_ID,
            label = "Aegis US Pinned · $city",
            countryCode = DEFAULT_COUNTRY_CODE,
            countryName = "United States",
            city = city,
            hostname = "us-pinned-wg",
            endpoint = endpoint,
            publicKey = publicKey,
            interfaceAddress = interfaceIp,
            allowedIps = "0.0.0.0/0, ::/0",
            dnsServers = dns,
            mtu = 1280,
            persistentKeepalive = 25,
            tier = "FREE",
            dedicatedIp = true,
            operational = true,
            serverLoad = 12,
            uptimePercent = 99,
            reputationScore = 90,
            reputationStatus = "UNVERIFIED",
            asnType = "DEDICATED_US_WIREGUARD",
            isCustom = false,
            createdAtMs = now,
            updatedAtMs = now
        )
    }
}
