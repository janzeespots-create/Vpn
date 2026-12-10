package com.example.vpn

/**
 * Parses standard WireGuard .conf files (including Proton VPN Free, Mullvad,
 * wg-easy, PiVPN, and self-hosted US VPS configs) into validated fields.
 */
data class ParsedWireGuardConf(
    val label: String,
    val countryCode: String,
    val city: String,
    val endpoint: String,
    val peerPublicKey: String,
    val interfaceAddress: String,
    val clientPrivateKey: String,
    val presharedKey: String,
    val allowedIps: String,
    val dnsServers: String,
    val mtu: Int,
    val persistentKeepalive: Int
)

object WireGuardConfParser {

    fun parse(
        rawConfText: String,
        fallbackFileName: String? = null,
        defaultCountryCode: String = "US"
    ): Result<ParsedWireGuardConf> = runCatching {
        require(rawConfText.isNotBlank()) { "WireGuard .conf content is empty." }

        var privateKey = ""
        var interfaceAddress = ""
        var dnsServers = ""
        var mtu = 1420
        var publicKey = ""
        var presharedKey = ""
        var endpoint = ""
        var allowedIps = ""
        var keepalive = 25
        var commentHint = ""

        rawConfText.lines().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("[")) return@forEach

            if (trimmed.startsWith("#")) {
                val comment = trimmed.removePrefix("#").trim()
                if (commentHint.isBlank() &&
                    comment.length in 3..48 &&
                    !comment.startsWith("Key for", ignoreCase = true) &&
                    !comment.startsWith("NetShield", ignoreCase = true) &&
                    !comment.startsWith("Moderate NAT", ignoreCase = true) &&
                    !comment.startsWith("NAT-PMP", ignoreCase = true) &&
                    !comment.startsWith("VPN Accelerator", ignoreCase = true) &&
                    !comment.startsWith("Bouncing", ignoreCase = true)
                ) {
                    commentHint = comment
                }
                return@forEach
            }

            // Strip optional inline comments while preserving Base64 values (Base64 never uses '#')
            val withoutInlineComment = trimmed.substringBefore(" #").trim()
            val parts = withoutInlineComment.split("=", limit = 2)
            if (parts.size != 2) return@forEach

            val key = parts[0].trim().lowercase()
            val value = parts[1].trim()
            when (key) {
                "privatekey" -> privateKey = value
                "address" -> interfaceAddress = value
                "dns" -> dnsServers = value
                "mtu" -> value.filter { it.isDigit() }.toIntOrNull()?.let { mtu = it }
                "publickey" -> publicKey = value
                "presharedkey" -> presharedKey = value
                "endpoint" -> endpoint = value
                "allowedips" -> allowedIps = value
                "persistentkeepalive" -> value.filter { it.isDigit() }.toIntOrNull()?.let { keepalive = it }
            }
        }

        require(WireGuardConfigBuilder.isValidWireGuardKey(publicKey)) {
            "Missing or invalid [Peer] PublicKey in .conf file."
        }
        require(WireGuardConfigBuilder.isValidEndpoint(endpoint)) {
            "Missing or invalid [Peer] Endpoint (host:port) in .conf file."
        }
        if (privateKey.isNotBlank()) {
            require(WireGuardConfigBuilder.isValidWireGuardKey(privateKey)) {
                "Invalid [Interface] PrivateKey format in .conf file."
            }
        }
        if (presharedKey.isNotBlank()) {
            require(WireGuardConfigBuilder.isValidWireGuardKey(presharedKey)) {
                "Invalid [Peer] PresharedKey format in .conf file."
            }
        }

        val cleanFileLabel = fallbackFileName
            ?.substringAfterLast("/")
            ?.substringAfterLast(":")
            ?.removeSuffix(".conf")
            ?.trim()
            .orEmpty()

        val resolvedLabel = when {
            cleanFileLabel.isNotBlank() -> cleanFileLabel
            commentHint.isNotBlank() -> commentHint
            else -> "US WireGuard (${endpoint.substringBefore(":")})"
        }

        val inferredCity = inferUsCity(resolvedLabel, commentHint)

        ParsedWireGuardConf(
            label = resolvedLabel,
            countryCode = defaultCountryCode,
            city = inferredCity,
            endpoint = endpoint.trim(),
            peerPublicKey = publicKey.trim(),
            interfaceAddress = interfaceAddress.trim().ifBlank { "10.2.0.2/32" },
            clientPrivateKey = privateKey.trim(),
            presharedKey = presharedKey.trim(),
            allowedIps = allowedIps.trim().ifBlank { "0.0.0.0/0, ::/0" },
            dnsServers = dnsServers.trim().ifBlank { "1.1.1.1, 1.0.0.1" },
            mtu = mtu.coerceIn(1280, 1500),
            persistentKeepalive = keepalive.coerceIn(15, 120)
        )
    }

    private fun inferUsCity(label: String, comment: String): String {
        val haystack = "$label $comment".lowercase()
        return when {
            haystack.contains("ny") || haystack.contains("new york") -> "New York"
            haystack.contains("nj") || haystack.contains("new jersey") -> "New Jersey"
            haystack.contains("va") || haystack.contains("ashburn") || haystack.contains("virginia") -> "Ashburn"
            haystack.contains("fl") || haystack.contains("miami") -> "Miami"
            haystack.contains("ga") || haystack.contains("atlanta") -> "Atlanta"
            haystack.contains("il") || haystack.contains("chicago") -> "Chicago"
            haystack.contains("tx") || haystack.contains("dallas") -> "Dallas"
            haystack.contains("ca") || haystack.contains("los angeles") || haystack.contains("lax") -> "Los Angeles"
            haystack.contains("sjc") || haystack.contains("san jose") || haystack.contains("silicon") -> "San Jose"
            haystack.contains("wa") || haystack.contains("seattle") -> "Seattle"
            haystack.contains("az") || haystack.contains("phoenix") -> "Phoenix"
            haystack.contains("co") || haystack.contains("denver") -> "Denver"
            else -> "United States"
        }
    }
}
