package com.example.domain.model

enum class SubscriptionTier {
    FREE,
    PREMIUM;

    companion object {
        fun fromRaw(raw: String?): SubscriptionTier =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: FREE
    }
}

enum class ReputationStatus {
    CLEAN,
    MODERATE,
    FLAGGED,
    UNVERIFIED;

    companion object {
        fun fromRaw(raw: String?): ReputationStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNVERIFIED
    }
}

enum class DnsProvider(val label: String, val servers: String, val description: String) {
    CLOUDFLARE("Cloudflare", "1.1.1.1, 1.0.0.1", "Privacy-first DNSSEC resolver"),
    QUAD9("Quad9", "9.9.9.9, 149.112.112.112", "Malware & threat blocking DNS"),
    MULLVAD("Mullvad DNS", "194.242.2.2", "Zero-logging privacy DNS"),
    CUSTOM("Custom DNS", "", "Use your own trusted resolver IP");

    companion object {
        fun fromRaw(raw: String?): DnsProvider =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CLOUDFLARE
    }
}

enum class VpnProtocol(val displayName: String, val cipherSuite: String) {
    WIREGUARD("WireGuard", "ChaCha20-Poly1305 · Curve25519 · BLAKE2s");

    companion object {
        fun fromRaw(raw: String?): VpnProtocol =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: WIREGUARD
    }
}

data class CountryInfo(
    val code: String,
    val name: String,
    val flagEmoji: String,
    val region: String,
    val defaultTier: SubscriptionTier
)

object CountryCatalog {
    val supportedCountries: List<CountryInfo> = listOf(
        CountryInfo("US", "United States", "\uD83C\uDDFA\uD83C\uDDF8", "North America", SubscriptionTier.FREE),
        CountryInfo("GB", "United Kingdom", "\uD83C\uDDEC\uD83C\uDDE7", "Europe", SubscriptionTier.FREE),
        CountryInfo("DE", "Germany", "\uD83C\uDDE9\uD83C\uDDEA", "Europe", SubscriptionTier.FREE),
        CountryInfo("FR", "France", "\uD83C\uDDEB\uD83C\uDDF7", "Europe", SubscriptionTier.PREMIUM),
        CountryInfo("CA", "Canada", "\uD83C\uDDE8\uD83C\uDDE6", "North America", SubscriptionTier.FREE),
        CountryInfo("NL", "Netherlands", "\uD83C\uDDF3\uD83C\uDDF1", "Europe", SubscriptionTier.FREE),
        CountryInfo("SG", "Singapore", "\uD83C\uDDF8\uD83C\uDDEC", "Asia Pacific", SubscriptionTier.FREE),
        CountryInfo("JP", "Japan", "\uD83C\uDDEF\uD83C\uDDF5", "Asia Pacific", SubscriptionTier.PREMIUM),
        CountryInfo("AU", "Australia", "\uD83C\uDDE6\uD83C\uDDFA", "Asia Pacific", SubscriptionTier.PREMIUM),
        CountryInfo("IN", "India", "\uD83C\uDDEE\uD83C\uDDF3", "Asia Pacific", SubscriptionTier.PREMIUM),
        CountryInfo("CH", "Switzerland", "\uD83C\uDDE8\uD83C\uDDED", "Europe", SubscriptionTier.PREMIUM),
        CountryInfo("SE", "Sweden", "\uD83C\uDDF8\uD83C\uDDEA", "Europe", SubscriptionTier.PREMIUM),
        CountryInfo("IT", "Italy", "\uD83C\uDDEE\uD83C\uDDF9", "Europe", SubscriptionTier.PREMIUM),
        CountryInfo("ES", "Spain", "\uD83C\uDDEA\uD83C\uDDF8", "Europe", SubscriptionTier.PREMIUM),
        CountryInfo("BR", "Brazil", "\uD83C\uDDE7\uD83C\uDDF7", "South America", SubscriptionTier.PREMIUM),
        CountryInfo("KR", "South Korea", "\uD83C\uDDF0\uD83C\uDDF7", "Asia Pacific", SubscriptionTier.PREMIUM),
        CountryInfo("TR", "Turkey", "\uD83C\uDDF9\uD83C\uDDF7", "Europe / Asia", SubscriptionTier.PREMIUM),
        CountryInfo("AE", "UAE", "\uD83C\uDDE6\uD83C\uDDEA", "Middle East", SubscriptionTier.PREMIUM)
    )

    fun byCode(code: String): CountryInfo =
        supportedCountries.firstOrNull { it.code.equals(code, ignoreCase = true) }
            ?: CountryInfo(code.uppercase(), code.uppercase(), "\uD83C\uDF10", "Global", SubscriptionTier.FREE)
}

data class VpnServer(
    val id: String,
    val label: String,
    val countryCode: String,
    val countryName: String,
    val city: String,
    val hostname: String,
    val endpoint: String,
    val publicKey: String,
    val interfaceAddress: String = "10.66.66.2/32",
    val allowedIps: String = "0.0.0.0/0, ::/0",
    val dnsServers: String = "1.1.1.1, 9.9.9.9",
    val mtu: Int = 1420,
    val persistentKeepalive: Int = 25,
    val tier: SubscriptionTier = SubscriptionTier.FREE,
    val dedicatedIp: Boolean = false,
    val operational: Boolean = true,
    val serverLoad: Int = 0,
    val uptimePercent: Int = 100,
    val reputationScore: Int = 0,
    val reputationStatus: ReputationStatus = ReputationStatus.UNVERIFIED,
    val asnType: String = "UNKNOWN",
    val measuredPingMs: Int? = null,
    val isCustom: Boolean = false
) {
    val hostOnly: String
        get() = endpoint.substringBeforeLast(":").trim('[', ']')

    val portOnly: Int
        get() = endpoint.substringAfterLast(":", "51820").toIntOrNull() ?: 51820
}

data class VerifiedExitGeo(
    val ip: String,
    val countryCode: String,
    val countryName: String,
    val city: String,
    val asn: String = "",
    val organization: String = ""
)

sealed interface VpnConnectionState {
    data object Disconnected : VpnConnectionState
    data class Connecting(
        val server: VpnServer,
        val statusDetail: String = "Establishing WireGuard handshake…"
    ) : VpnConnectionState
    data class Connected(
        val server: VpnServer,
        val connectedSinceEpochMs: Long,
        val verifiedCountryCode: String? = null,
        val verifiedCountryName: String? = null,
        val verifiedCity: String? = null,
        val verifiedExitIp: String? = null
    ) : VpnConnectionState
    data class Reconnecting(val server: VpnServer, val attempt: Int, val reason: String) : VpnConnectionState
    data class Error(val message: String, val server: VpnServer? = null) : VpnConnectionState
}

data class TunnelTelemetry(
    val publicIp: String? = null,
    val publicIpv6: String? = null,
    val verifiedCountryCode: String? = null,
    val verifiedCountryName: String? = null,
    val verifiedCity: String? = null,
    val downloadBytesPerSec: Long = 0L,
    val uploadBytesPerSec: Long = 0L,
    val totalRxBytes: Long = 0L,
    val totalTxBytes: Long = 0L,
    val pingMs: Int? = null,
    val durationSec: Long = 0L,
    val lastHandshakeEpochMs: Long = 0L,
    val dnsProtected: Boolean = true,
    val ipv6Protected: Boolean = true,
    val killSwitchEnabled: Boolean = false
)

data class ReputationReport(
    val ip: String,
    val score: Int,
    val status: ReputationStatus,
    val asn: String,
    val organization: String,
    val asnType: String,
    val datacenterDetected: Boolean,
    val hostingDetected: Boolean,
    val proxyOrVpnRange: Boolean,
    val countryCode: String,
    val city: String,
    val provider: String,
    val checkedAtEpochMs: Long,
    val recommendation: String
)

data class DiagnosticsReport(
    val publicIpv4: String,
    val publicIpv6: String,
    val dnsResolverSummary: String,
    val dnsLeakSafe: Boolean,
    val ipv6LeakSafe: Boolean,
    val tunnelStatus: String,
    val handshakeAgeSeconds: Long?,
    val measuredLatencyMs: Int?,
    val serverReachable: Boolean,
    val reputation: ReputationReport?,
    val checkedAtEpochMs: Long,
    val notes: List<String>
)

data class SmartSelectionResult(
    val recommended: VpnServer?,
    val score: Int,
    val reasons: List<String>,
    val alternatives: List<VpnServer>
)
