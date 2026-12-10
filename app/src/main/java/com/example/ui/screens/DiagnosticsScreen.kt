package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.ReputationStatus
import com.example.domain.model.VpnServer
import com.example.ui.components.ReputationBadge
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralError
import com.example.ui.theme.DeepRoyalPurple
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.viewmodel.AegisUiState

@Composable
fun DiagnosticsScreen(
    uiState: AegisUiState,
    onRunDiagnostics: () -> Unit,
    onSelectAlternativeServer: (VpnServer) -> Unit
) {
    val report = uiState.diagnosticsReport

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Connection Diagnostics",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Live IP, DNS leak, IPv6 safety, WireGuard handshake & IP reputation inspection",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Button(
                onClick = onRunDiagnostics,
                enabled = !uiState.isRunningDiagnostics,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("run_diagnostics_button")
            ) {
                if (uiState.isRunningDiagnostics) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("Running Live Network Probes…")
                } else {
                    Icon(Icons.Filled.Radar, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Run Live Diagnostics & IP Reputation Check")
                }
            }
        }

        if (report != null) {
            item {
                Surface(
                    color = ObsidianSurface,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.NetworkCheck, contentDescription = null, tint = ElectricCyan)
                            Text(
                                text = "Live Tunnel & Leak Telemetry",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        DiagnosticKeyValueRow("Tunnel Status", report.tunnelStatus, ElectricCyan)
                        DiagnosticKeyValueRow("Public IPv4", report.publicIpv4)
                        DiagnosticKeyValueRow("Public IPv6", report.publicIpv6)
                        DiagnosticKeyValueRow("Active DNS Resolvers", report.dnsResolverSummary)
                        DiagnosticKeyValueRow(
                            "DNS Leak Protection",
                            if (report.dnsLeakSafe) "Protected" else "Not Protected / Disconnected",
                            if (report.dnsLeakSafe) EmeraldConnected else AmberWarning
                        )
                        DiagnosticKeyValueRow(
                            "IPv6 Leak Protection",
                            if (report.ipv6LeakSafe) "Protected" else "IPv6 Exposure Detected",
                            if (report.ipv6LeakSafe) EmeraldConnected else CoralError
                        )
                        DiagnosticKeyValueRow(
                            "Measured Latency",
                            report.measuredLatencyMs?.let { "$it ms" } ?: "Not probed / UDP-only"
                        )
                        DiagnosticKeyValueRow(
                            "Last WireGuard Handshake",
                            report.handshakeAgeSeconds?.let { "${it}s ago" } ?: "No active handshake"
                        )
                    }
                }
            }

            // IP Reputation & Datacenter Classification Card
            report.reputation?.let { rep ->
                item {
                    Surface(
                        color = ObsidianSurface,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(18.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Filled.Security, contentDescription = null, tint = DeepRoyalPurple)
                                    Text(
                                        text = "IP Reputation & ASN Intel",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                ReputationBadge(status = rep.status, score = rep.score)
                            }

                            DiagnosticKeyValueRow("Analyzed IP", rep.ip)
                            DiagnosticKeyValueRow("ASN / Organization", "${rep.asn} · ${rep.organization}")
                            DiagnosticKeyValueRow("Network Classification", rep.asnType)
                            DiagnosticKeyValueRow("Location", "${rep.city}, ${rep.countryCode}")
                            DiagnosticKeyValueRow("Data Provider", rep.provider)

                            HorizontalDivider(color = ObsidianBorder)

                            Text(
                                text = rep.recommendation,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            val alternatives = uiState.smartRecommendation.alternatives
                            if (rep.status != ReputationStatus.CLEAN && alternatives.isNotEmpty()) {
                                val alt = alternatives.first()
                                OutlinedButton(
                                    onClick = { onSelectAlternativeServer(alt) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Switch to Alternative: ${alt.label} (${alt.city})")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Transparent Educational Card: Why Websites Restrict VPNs
        item {
            Surface(
                color = ObsidianSurface,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, DeepRoyalPurple.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.Info, contentDescription = null, tint = ElectricCyan)
                        Text(
                            text = "Why Some Websites Restrict VPN Connections",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "No legitimate VPN can guarantee every website will accept its IP address. Many banks, streaming platforms, and anti-abuse gateways inspect public ASN registries and restrict known datacenter/hosting IP ranges or high-traffic shared IPs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "What you can do safely: choose a lower-load operational server, check IP reputation scores above, or use a clean Dedicated IP allocation if available on your plan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Recent Diagnostic & Connection Error History
        item {
            Text(
                text = "Recent Diagnostics & Error History",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (uiState.diagnosticLogs.isEmpty()) {
            item {
                Surface(
                    color = ObsidianSurface,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                ) {
                    Text(
                        text = "No diagnostic runs or connection errors recorded yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(uiState.diagnosticLogs.take(15), key = { it.id }) { log ->
                val isError = log.eventType == "CONNECTION_ERROR"
                Surface(
                    color = ObsidianSurface,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, if (isError) CoralError.copy(alpha = 0.4f) else ObsidianBorder, RoundedCornerShape(14.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (isError) Icons.Filled.Error else Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = if (isError) CoralError else EmeraldConnected,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "${log.eventType} · ${log.serverLabel}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = "IP: ${log.publicIp} · Latency: ${if (log.latencyMs >= 0) "${log.latencyMs} ms" else "—"} · Rep: ${log.reputationStatus}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricCyan
                        )
                        Text(
                            text = log.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticKeyValueRow(
    key: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = key,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.44f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = valueColor,
            modifier = Modifier.weight(0.56f)
        )
    }
}
