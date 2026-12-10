package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.PinnedUsServerConfig
import com.example.data.network.CloudflareWarpProvisioner
import com.example.domain.model.CountryCatalog
import com.example.domain.model.SubscriptionTier
import com.example.domain.model.VpnConnectionState
import com.example.ui.components.AddCustomWireGuardDialog
import com.example.ui.components.GlowingConnectOrb
import com.example.ui.components.ReputationBadge
import com.example.ui.components.SecurityShieldPill
import com.example.ui.components.TelemetryMetricTile
import com.example.ui.components.TierBadge
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralError
import com.example.ui.theme.DeepRoyalPurple
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.viewmodel.AegisUiState
import com.example.vpn.WireGuardEngine

private const val FEATURED_WEBSITE_URL = "https://janzeespots-create.github.io/adswebsite/"
private const val SECONDARY_LINK_URL = "https://auctionr.org/4/b214e972af14adaf749804e3faee4cfb"

@Composable
fun DashboardScreen(
    uiState: AegisUiState,
    onConnectClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    onOpenServers: () -> Unit,
    onSmartSelect: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenSettings: () -> Unit,
    onAutoProvision: () -> Unit,
    onImportUsConf: (rawConfText: String, fileName: String?) -> Unit,
    onSaveCustomServer: (String, String, String, String, String, String, String, String, String, Int, String) -> Unit
) {
    val context = LocalContext.current
    var showAddDialog by remember { mutableStateOf(false) }
    var copiedPublicKey by remember { mutableStateOf(false) }

    val directUsConfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.onSuccess { rawText ->
                if (!rawText.isNullOrBlank()) {
                    onImportUsConf(rawText, uri.lastPathSegment)
                } else {
                    Toast.makeText(context, "Selected .conf file is empty", Toast.LENGTH_SHORT).show()
                }
            }.onFailure {
                Toast.makeText(context, "Could not read selected .conf file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val connectionState = uiState.connectionState
    val telemetry = uiState.telemetry
    val selected = uiState.selectedServer
    val tier = SubscriptionTier.fromRaw(uiState.userProfile.subscriptionTier)

    val (statusText, statusColor) = when (connectionState) {
        is VpnConnectionState.Connected -> {
            val verifiedCountry = connectionState.verifiedCountryName
                ?: telemetry.verifiedCountryName
                ?: connectionState.server.countryName
            "CONNECTED · ${verifiedCountry.uppercase()}" to EmeraldConnected
        }
        is VpnConnectionState.Connecting -> connectionState.statusDetail.uppercase() to ElectricCyan
        is VpnConnectionState.Reconnecting -> "RECONNECTING (ATTEMPT ${connectionState.attempt})…" to AmberWarning
        is VpnConnectionState.Error -> "CONNECTION ERROR" to CoralError
        VpnConnectionState.Disconnected -> "UNPROTECTED · DISCONNECTED" to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Subtle world network ambient backdrop
        Image(
            painter = painterResource(id = R.drawable.img_vpn_network_hero_1796903246634),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = 0.24f,
            modifier = Modifier
                .fillMaxWidth()
                .height(320.dp)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.background.copy(alpha = 0.2f),
                            MaterialTheme.colorScheme.background
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .widthIn(max = 640.dp)
                .align(Alignment.TopCenter),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Top Brand Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "AEGIS VPN",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "WireGuard ChaCha20-Poly1305",
                        style = MaterialTheme.typography.labelSmall,
                        color = ElectricCyan
                    )
                }
                TierBadge(
                    tier = tier,
                    dedicatedIp = !uiState.userProfile.dedicatedIp.isNullOrBlank()
                )
            }

            // Live Status Chip
            Surface(
                color = statusColor.copy(alpha = 0.14f),
                shape = RoundedCornerShape(50),
                modifier = Modifier.border(1.dp, statusColor.copy(alpha = 0.42f), RoundedCornerShape(50))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Glowing Connect / Disconnect Orb (1-tap connect—auto-provisions if needed)
            GlowingConnectOrb(
                connectionState = connectionState,
                isProvisioning = uiState.isProvisioningAutoNode,
                onClick = {
                    when (connectionState) {
                        is VpnConnectionState.Connected,
                        is VpnConnectionState.Connecting,
                        is VpnConnectionState.Reconnecting -> onDisconnectClick()
                        else -> onConnectClick()
                    }
                }
            )

            // Connection Error Banner (real, actionable message)
            if (connectionState is VpnConnectionState.Error) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, CoralError.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Tunnel Handshake Failed",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = connectionState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                        ) {
                            OutlinedButton(
                                onClick = onOpenDiagnostics,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Diagnostics")
                            }
                            Button(
                                onClick = onConnectClick,
                                colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("retry_connect_button")
                            ) {
                                Text("Retry", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // Live Shared VPN / Datacenter IP Notice (honest explanation for "Anonymous Proxy Detected")
            val liveRep = uiState.liveReputation
            if (connectionState is VpnConnectionState.Connected && liveRep != null && liveRep.datacenterDetected) {
                Surface(
                    color = ObsidianSurface.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, AmberWarning.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Info,
                                contentDescription = null,
                                tint = AmberWarning,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Shared VPN IP (${liveRep.asn} · ${liveRep.organization})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = AmberWarning
                            )
                        }
                        Text(
                            text = "Public shared VPN IPs can trigger 'Anonymous Proxy Detected' on strict websites. To avoid blocks legitimately, connect via a private/dedicated WireGuard server or exclude specific apps in Split Tunneling.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showAddDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Add Private WG", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = onOpenSettings,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Split Tunneling", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            // Security Protection Pills Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SecurityShieldPill(
                    label = "Encrypted",
                    active = connectionState is VpnConnectionState.Connected
                )
                SecurityShieldPill(
                    label = "DNS Guard",
                    active = uiState.userProfile.dnsProtection
                )
                SecurityShieldPill(
                    label = "IPv6 Guard",
                    active = uiState.userProfile.ipv6Protection
                )
                SecurityShieldPill(
                    label = "Kill Switch",
                    active = uiState.userProfile.killSwitch
                )
            }

            // Quick Server Selector Card
            Surface(
                color = ObsidianSurface.copy(alpha = 0.92f),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(20.dp))
                    .clickable(onClick = onOpenServers)
                    .testTag("quick_server_selector_card")
            ) {
                if (selected != null) {
                    val country = CountryCatalog.byCode(selected.countryCode)
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = country.flagEmoji,
                                style = MaterialTheme.typography.headlineMedium
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${selected.countryName} · ${selected.city}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = selected.endpoint,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Select country",
                                tint = ElectricCyan
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TierBadge(
                                tier = selected.tier,
                                dedicatedIp = selected.dedicatedIp,
                                isCustom = selected.isCustom
                            )
                            ReputationBadge(
                                status = uiState.liveReputation?.status ?: selected.reputationStatus,
                                score = uiState.liveReputation?.score ?: selected.reputationScore
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = selected.measuredPingMs?.let { "$it ms" } ?: "Load ${selected.serverLoad}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = ElectricCyan
                            )
                        }
                        if (selected.id == PinnedUsServerConfig.PINNED_US_SERVER_ID ||
                            (selected.isCustom && selected.countryCode.equals("US", ignoreCase = true))
                        ) {
                            Text(
                                text = "Dedicated United States WireGuard server saved permanently — Connect routes through US from India or any country.",
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldConnected
                            )
                        } else if (selected.id == CloudflareWarpProvisioner.AUTO_SERVER_ID) {
                            Text(
                                text = if (selected.countryCode != "US") {
                                    "Free Anycast edge routes through ${selected.countryName}. Import a free US WireGuard .conf (Proton VPN Free or US VPS) below to lock your VPN to United States."
                                } else {
                                    "Global Anycast edge uses your nearest datacenter. Import a US WireGuard .conf or add a dedicated US server below to guarantee United States IP from India or abroad."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { directUsConfPicker.launch(arrayOf("*/*")) },
                                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("import_us_wireguard_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.FileOpen,
                                        contentDescription = "Import US WireGuard .conf file",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "US .conf",
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                OutlinedButton(
                                    onClick = { showAddDialog = true },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("add_dedicated_us_server_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Add,
                                        contentDescription = "Add dedicated US WireGuard server",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Add US Server",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                } else if (uiState.isProvisioningAutoNode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = ElectricCyan,
                            strokeWidth = 2.5.dp
                        )
                        Column {
                            Text(
                                text = "Configuring Encrypted WireGuard Node…",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Registering your Keystore public key for instant 1-tap VPN protection.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Ready for Automatic WireGuard Setup",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Tap Connect above or Auto-Configure below to register a free encrypted WireGuard server automatically—no manual setup needed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onAutoProvision,
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("dashboard_auto_provision_button")
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Auto-Configure Free WireGuard Node",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        OutlinedButton(
                            onClick = { showAddDialog = true },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .testTag("dashboard_add_wg_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Add Custom WireGuard (.conf)",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Smart Select Action Row
            if (uiState.allOperationalServers.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onSmartSelect,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("smart_select_button")
                    ) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = DeepRoyalPurple, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Smart Select")
                    }
                    OutlinedButton(
                        onClick = { showAddDialog = true },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add WG Node")
                    }
                }
            }

            // Home Screen Quick Links with Copy & Open Options
            HomeLinkCard(
                title = "Featured Website",
                url = FEATURED_WEBSITE_URL,
                cardTestTag = "featured_website_card",
                copyButtonTestTag = "copy_website_link_button",
                openButtonTestTag = "open_website_link_button"
            )
            HomeLinkCard(
                title = "Partner Link",
                url = SECONDARY_LINK_URL,
                cardTestTag = "secondary_link_card",
                copyButtonTestTag = "copy_secondary_link_button",
                openButtonTestTag = "open_secondary_link_button"
            )

            // Real-Time Telemetry Grid (6 Live Metrics)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TelemetryMetricTile(
                        label = if (connectionState is VpnConnectionState.Connected) "Public VPN IP" else "Current Public IP",
                        value = telemetry.publicIp ?: "Detecting…",
                        icon = Icons.Filled.Public,
                        accent = ElectricCyan,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryMetricTile(
                        label = "Duration",
                        value = formatDuration(telemetry.durationSec),
                        icon = Icons.Filled.Timer,
                        accent = DeepRoyalPurple,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TelemetryMetricTile(
                        label = "Download",
                        value = WireGuardEngine.formatRate(telemetry.downloadBytesPerSec),
                        icon = Icons.Filled.ArrowDownward,
                        accent = EmeraldConnected,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryMetricTile(
                        label = "Upload",
                        value = WireGuardEngine.formatRate(telemetry.uploadBytesPerSec),
                        icon = Icons.Filled.ArrowUpward,
                        accent = ElectricCyan,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TelemetryMetricTile(
                        label = "Measured Ping",
                        value = telemetry.pingMs?.let { "$it ms" }
                            ?: selected?.measuredPingMs?.let { "$it ms" }
                            ?: "—",
                        icon = Icons.Filled.Speed,
                        accent = AmberWarning,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryMetricTile(
                        label = "Data Usage",
                        value = WireGuardEngine.formatBytes(telemetry.totalRxBytes + telemetry.totalTxBytes),
                        icon = Icons.Filled.DataUsage,
                        accent = DeepRoyalPurple,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // On-Device Keystore Public Key Card (for adding this device to a WireGuard server)
            if (uiState.devicePublicKey.isNotBlank()) {
                Surface(
                    color = ObsidianSurface.copy(alpha = 0.8f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(16.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Key,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Device WireGuard Public Key (Keystore Protected)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = uiState.devicePublicKey,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("WireGuard Public Key", uiState.devicePublicKey))
                                copiedPublicKey = true
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = "Copy device WireGuard public key",
                                tint = if (copiedPublicKey) EmeraldConnected else ElectricCyan
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (showAddDialog) {
        AddCustomWireGuardDialog(
            onDismiss = { showAddDialog = false },
            onSave = onSaveCustomServer
        )
    }
}

@Composable
private fun HomeLinkCard(
    title: String,
    url: String,
    cardTestTag: String,
    copyButtonTestTag: String,
    openButtonTestTag: String
) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    Surface(
        color = ObsidianSurface.copy(alpha = 0.92f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                Brush.horizontalGradient(listOf(ElectricCyan.copy(alpha = 0.55f), DeepRoyalPurple.copy(alpha = 0.55f))),
                RoundedCornerShape(18.dp)
            )
            .testTag(cardTestTag)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.Link,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = url,
                        style = MaterialTheme.typography.labelSmall,
                        color = ElectricCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                        }
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText(title, url))
                        copied = true
                        Toast.makeText(context, "Link copied to clipboard", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (copied) EmeraldConnected else ElectricCyan
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag(copyButtonTestTag)
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                        contentDescription = "Copy $title link",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (copied) "Copied" else "Copy Link",
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag(openButtonTestTag)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = "Open $title in browser",
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Open",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val hrs = totalSeconds / 3600
    val mins = (totalSeconds % 3600) / 60
    val secs = totalSeconds % 60
    return String.format("%02d:%02d:%02d", hrs, mins, secs)
}
