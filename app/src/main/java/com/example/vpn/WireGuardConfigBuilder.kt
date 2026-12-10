package com.example.vpn

import com.example.domain.model.DnsProvider
import com.example.domain.model.VpnServer
import com.wireguard.config.Config
import com.wireguard.config.InetEndpoint
import com.wireguard.config.InetNetwork
import com.wireguard.config.Interface
import com.wireguard.config.Peer
import com.wireguard.crypto.Key
import java.net.InetAddress

/**
 * Constructs validated WireGuard tunnel [Config] instances with DNS leak protection,
 * IPv6 leak protection, and NAT keepalive settings.
 */
object WireGuardConfigBuilder {

    fun buildConfig(
        server: VpnServer,
        clientPrivateKeyBase64: String,
        dnsProtectionEnabled: Boolean,
        dnsProvider: DnsProvider,
        customDns: String,
        ipv6ProtectionEnabled: Boolean,
        presharedKeyBase64: String? = null,
        excludedApplications: Set<String> = emptySet()
    ): Config {
        val privateKey = Key.fromBase64(clientPrivateKeyBase64.trim())
        val peerPublicKey = Key.fromBase64(server.publicKey.trim())

        val interfaceBuilder = Interface.Builder()
            .parsePrivateKey(privateKey.toBase64())
            .setMtu(server.mtu.coerceIn(1280, 1500))

        // Add client tunnel interface CIDR(s)
        server.interfaceAddress
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { cidr ->
                interfaceBuilder.addAddress(InetNetwork.parse(cidr))
            }

        // Legitimate Split Tunneling: exclude selected apps from the VPN tunnel when configured
        excludedApplications
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.contains(".") }
            .forEach { pkg ->
                runCatching { interfaceBuilder.excludeApplication(pkg) }
            }

        // DNS Leak Protection: explicitly bind privacy DNS servers inside the WireGuard interface
        val dnsString = if (dnsProtectionEnabled) {
            when (dnsProvider) {
                DnsProvider.CUSTOM -> customDns.ifBlank { server.dnsServers }
                else -> dnsProvider.servers
            }
        } else {
            server.dnsServers
        }
        dnsString
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { dns ->
                runCatching { InetAddress.getByName(dns) }.getOrNull()?.let { addr ->
                    interfaceBuilder.addDnsServer(addr)
                }
            }

        val peerBuilder = Peer.Builder()
            .setPublicKey(peerPublicKey)
            .setEndpoint(InetEndpoint.parse(server.endpoint.trim()))
            .setPersistentKeepalive(server.persistentKeepalive.coerceIn(15, 120))

        if (!presharedKeyBase64.isNullOrBlank()) {
            peerBuilder.setPreSharedKey(Key.fromBase64(presharedKeyBase64.trim()))
        }

        // IPv4 + IPv6 Leak Protection: route 0.0.0.0/0 and (when IPv6 protection enabled) ::/0
        // through the tunnel so IPv6 packets cannot bypass the VPN interface.
        val parsedAllowed = server.allowedIps
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableSet()

        if (parsedAllowed.isEmpty()) {
            parsedAllowed.add("0.0.0.0/0")
        }
        if (ipv6ProtectionEnabled && parsedAllowed.none { it.contains(":") }) {
            parsedAllowed.add("::/0")
        }

        parsedAllowed.forEach { cidr ->
            peerBuilder.addAllowedIp(InetNetwork.parse(cidr))
        }

        return Config.Builder()
            .setInterface(interfaceBuilder.build())
            .addPeer(peerBuilder.build())
            .build()
    }

    fun isValidWireGuardKey(base64Key: String): Boolean =
        runCatching { Key.fromBase64(base64Key.trim()) }.isSuccess

    fun isValidEndpoint(endpoint: String): Boolean =
        runCatching { InetEndpoint.parse(endpoint.trim()) }.isSuccess
}
