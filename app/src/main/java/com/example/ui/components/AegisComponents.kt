package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.CountryCatalog
import com.example.domain.model.ReputationStatus
import com.example.domain.model.SubscriptionTier
import com.example.domain.model.VpnConnectionState
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralError
import com.example.ui.theme.DeepRoyalPurple
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.vpn.WireGuardConfParser
import com.example.vpn.WireGuardConfigBuilder

@Composable
fun GlowingConnectOrb(
    connectionState: VpnConnectionState,
    isProvisioning: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "vpn_orb_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when {
                    isProvisioning || connectionState is VpnConnectionState.Connecting || connectionState is VpnConnectionState.Reconnecting -> 900
                    connectionState is VpnConnectionState.Connected -> 2200
                    else -> 2800
                },
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    val (primaryGlow, secondaryGlow, icon, actionLabel) = when {
        connectionState is VpnConnectionState.Connected -> OrbStyle(
            EmeraldConnected,
            ElectricCyan,
            Icons.Filled.Shield,
            "Disconnect"
        )
        connectionState is VpnConnectionState.Connecting -> OrbStyle(
            ElectricCyan,
            DeepRoyalPurple,
            Icons.Filled.Refresh,
            "Connecting…"
        )
        connectionState is VpnConnectionState.Reconnecting -> OrbStyle(
            AmberWarning,
            DeepRoyalPurple,
            Icons.Filled.Refresh,
            "Reconnecting…"
        )
        connectionState is VpnConnectionState.Error -> OrbStyle(
            CoralError,
            DeepRoyalPurple,
            Icons.Filled.Warning,
            "Retry"
        )
        isProvisioning -> OrbStyle(
            ElectricCyan,
            DeepRoyalPurple,
            Icons.Filled.Refresh,
            "Preparing…"
        )
        else -> OrbStyle(
            ElectricCyan,
            DeepRoyalPurple,
            Icons.Filled.PowerSettingsNew,
            "Connect"
        )
    }

    Box(
        modifier = modifier.size(220.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(220.dp)) {
            val baseRadius = size.minDimension / 2f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryGlow.copy(alpha = 0.30f),
                        secondaryGlow.copy(alpha = 0.12f),
                        Color.Transparent
                    )
                ),
                radius = baseRadius * pulseScale
            )
            drawCircle(
                brush = Brush.sweepGradient(
                    listOf(
                        primaryGlow.copy(alpha = 0.7f),
                        secondaryGlow.copy(alpha = 0.25f),
                        primaryGlow.copy(alpha = 0.7f)
                    )
                ),
                radius = baseRadius * 0.78f,
                style = Stroke(width = 2.5.dp.toPx())
            )
        }

        Box(
            modifier = Modifier
                .size(148.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            primaryGlow.copy(alpha = 0.92f),
                            secondaryGlow.copy(alpha = 0.92f)
                        )
                    )
                )
                .border(2.dp, Color.White.copy(alpha = 0.24f), CircleShape)
                .semantics {
                    contentDescription = "VPN power button: $actionLabel"
                }
                .clickable(role = Role.Button, onClick = onClick)
                .testTag("vpn_connect_button"),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(134.dp)
                    .clip(CircleShape)
                    .background(ObsidianSurface.copy(alpha = 0.86f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = primaryGlow,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = actionLabel.uppercase(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

private data class OrbStyle(
    val primary: Color,
    val secondary: Color,
    val icon: ImageVector,
    val label: String
)

@Composable
fun TelemetryMetricTile(
    label: String,
    value: String,
    icon: ImageVector,
    accent: Color = ElectricCyan,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SecurityShieldPill(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val tint = if (active) EmeraldConnected else MaterialTheme.colorScheme.onSurfaceVariant
    val bg = if (active) EmeraldConnected.copy(alpha = 0.14f) else ObsidianSurfaceElevated.copy(alpha = 0.6f)
    Surface(
        color = bg,
        shape = RoundedCornerShape(50),
        modifier = modifier.border(1.dp, tint.copy(alpha = 0.4f), RoundedCornerShape(50))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(tint)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = tint
            )
        }
    }
}

@Composable
fun ReputationBadge(
    status: ReputationStatus,
    score: Int? = null
) {
    val (color, label) = when (status) {
        ReputationStatus.CLEAN -> EmeraldConnected to (if (score != null && score > 0) "Clean · $score" else "Clean IP")
        ReputationStatus.MODERATE -> AmberWarning to (if (score != null && score > 0) "Datacenter · $score" else "Datacenter")
        ReputationStatus.FLAGGED -> CoralError to "Flagged"
        ReputationStatus.UNVERIFIED -> MaterialTheme.colorScheme.onSurfaceVariant to "Unverified"
    }
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun TierBadge(
    tier: SubscriptionTier,
    dedicatedIp: Boolean = false,
    isCustom: Boolean = false
) {
    val (color, text) = when {
        isCustom -> ElectricCyan to "CUSTOM WG"
        dedicatedIp -> DeepRoyalPurple to "DEDICATED IP"
        tier == SubscriptionTier.PREMIUM -> DeepRoyalPurple to "PREMIUM"
        else -> EmeraldConnected to "FREE"
    }
    Surface(
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.border(1.dp, color.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddCustomWireGuardDialog(
    onDismiss: () -> Unit,
    onSave: (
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
        optionalPresharedKey: String
    ) -> Unit
) {
    val context = LocalContext.current
    var label by remember { mutableStateOf("") }
    var selectedCountry by remember { mutableStateOf(CountryCatalog.byCode("US")) }
    var countryExpanded by remember { mutableStateOf(false) }
    var city by remember { mutableStateOf("New York") }
    var endpoint by remember { mutableStateOf("") }
    var peerPublicKey by remember { mutableStateOf("") }
    var interfaceAddress by remember { mutableStateOf("10.2.0.2/32") }
    var clientPrivateKey by remember { mutableStateOf("") }
    var presharedKey by remember { mutableStateOf("") }
    var allowedIps by remember { mutableStateOf("0.0.0.0/0, ::/0") }
    var dnsServers by remember { mutableStateOf("1.1.1.1, 1.0.0.1") }
    var mtuText by remember { mutableStateOf("1420") }
    var rawConfText by remember { mutableStateOf("") }
    var showConfImport by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    fun parseConfIntoFields(raw: String, fileName: String? = null) {
        val parsed = WireGuardConfParser.parse(
            rawConfText = raw,
            fallbackFileName = fileName,
            defaultCountryCode = selectedCountry.code
        ).getOrNull()
        if (parsed != null) {
            if (label.isBlank()) label = parsed.label
            if (city.isBlank() || city == "New York") city = parsed.city
            endpoint = parsed.endpoint
            peerPublicKey = parsed.peerPublicKey
            interfaceAddress = parsed.interfaceAddress
            clientPrivateKey = parsed.clientPrivateKey
            presharedKey = parsed.presharedKey
            allowedIps = parsed.allowedIps
            dnsServers = parsed.dnsServers
            mtuText = parsed.mtu.toString()
            validationError = null
            return
        }
        // Best-effort line parse while user is actively typing/pasting
        raw.lines().forEach { line ->
            val clean = line.trim().substringBefore(" #").trim()
            if (clean.isEmpty() || clean.startsWith("#") || clean.startsWith("[")) return@forEach
            val parts = clean.split("=", limit = 2)
            if (parts.size == 2) {
                val k = parts[0].trim().lowercase()
                val v = parts[1].trim()
                when (k) {
                    "privatekey" -> clientPrivateKey = v
                    "presharedkey" -> presharedKey = v
                    "address" -> interfaceAddress = v
                    "dns" -> dnsServers = v
                    "mtu" -> mtuText = v.filter { it.isDigit() }
                    "publickey" -> peerPublicKey = v
                    "endpoint" -> endpoint = v
                    "allowedips" -> allowedIps = v
                }
            }
        }
        validationError = null
    }

    val confFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.onSuccess { text ->
                if (!text.isNullOrBlank()) {
                    rawConfText = text
                    parseConfIntoFields(text, uri.lastPathSegment)
                } else {
                    validationError = "Selected file is empty."
                }
            }.onFailure {
                validationError = "Could not read selected .conf file."
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = {
            Text(
                text = "Add US / WireGuard Server",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Import a free US WireGuard .conf file (for example from Proton VPN Free or your US VPS) or enter your dedicated US server details below. Private keys stay encrypted in Android Keystore.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { confFileLauncher.launch(arrayOf("*/*")) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f).testTag("import_wg_conf_file_button")
                    ) {
                        Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import .conf", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { showConfImport = !showConfImport },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (showConfImport) "Hide Paste" else "Paste .conf",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                TextButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://account.protonvpn.com/downloads"))
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("get_free_us_conf_link_button")
                ) {
                    Text(
                        text = "Need a free US .conf? Download from Proton VPN →",
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricCyan
                    )
                }

                if (showConfImport) {
                    OutlinedTextField(
                        value = rawConfText,
                        onValueChange = { raw ->
                            rawConfText = raw
                            parseConfIntoFields(raw)
                        },
                        label = { Text("Paste [Interface] / [Peer] .conf") },
                        minLines = 4,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (!validationError.isNullOrBlank()) {
                    Surface(
                        color = CoralError.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, CoralError.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                    ) {
                        Text(
                            text = validationError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = CoralError,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Server Label (e.g. Frankfurt WG-01)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("custom_wg_label_input")
                )

                ExposedDropdownMenuBox(
                    expanded = countryExpanded,
                    onExpandedChange = { countryExpanded = !countryExpanded }
                ) {
                    OutlinedTextField(
                        value = "${selectedCountry.flagEmoji} ${selectedCountry.name} (${selectedCountry.code})",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Country") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = countryExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = countryExpanded,
                        onDismissRequest = { countryExpanded = false }
                    ) {
                        CountryCatalog.supportedCountries.forEach { country ->
                            DropdownMenuItem(
                                text = { Text("${country.flagEmoji} ${country.name}") },
                                onClick = {
                                    selectedCountry = country
                                    countryExpanded = false
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = city,
                    onValueChange = { city = it },
                    label = { Text("City (e.g. New York, Frankfurt)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = endpoint,
                    onValueChange = { endpoint = it },
                    label = { Text("WireGuard Endpoint (host:port)") },
                    placeholder = { Text("vpn.yourdomain.com:51820") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("custom_wg_endpoint_input")
                )

                OutlinedTextField(
                    value = peerPublicKey,
                    onValueChange = { peerPublicKey = it },
                    label = { Text("Server Public Key (Base64)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("custom_wg_pubkey_input")
                )

                OutlinedTextField(
                    value = interfaceAddress,
                    onValueChange = { interfaceAddress = it },
                    label = { Text("Client Tunnel IP CIDR") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = clientPrivateKey,
                    onValueChange = { clientPrivateKey = it },
                    label = { Text("Optional Client Private Key (Keystore Only)") },
                    placeholder = { Text("Leave blank to use device Keystore key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = presharedKey,
                    onValueChange = { presharedKey = it },
                    label = { Text("Optional PresharedKey (Keystore Only)") },
                    placeholder = { Text("Auto-filled if present in .conf") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dnsServers,
                        onValueChange = { dnsServers = it },
                        label = { Text("DNS") },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f)
                    )
                    OutlinedTextField(
                        value = mtuText,
                        onValueChange = { mtuText = it.filter { c -> c.isDigit() } },
                        label = { Text("MTU") },
                        singleLine = true,
                        modifier = Modifier.weight(0.6f)
                    )
                }

                OutlinedTextField(
                    value = allowedIps,
                    onValueChange = { allowedIps = it },
                    label = { Text("Allowed IPs") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmedEndpoint = endpoint.trim()
                    val trimmedPubKey = peerPublicKey.trim()
                    val trimmedPrivKey = clientPrivateKey.trim()
                    val trimmedPsk = presharedKey.trim()
                    when {
                        !WireGuardConfigBuilder.isValidEndpoint(trimmedEndpoint) -> {
                            validationError = "Enter a valid WireGuard endpoint in host:port format (e.g. vpn.example.com:51820)."
                        }
                        !WireGuardConfigBuilder.isValidWireGuardKey(trimmedPubKey) -> {
                            validationError = "Enter a valid 32-byte Base64 WireGuard server public key."
                        }
                        trimmedPrivKey.isNotBlank() && !WireGuardConfigBuilder.isValidWireGuardKey(trimmedPrivKey) -> {
                            validationError = "Client private key is not a valid Base64 WireGuard key."
                        }
                        trimmedPsk.isNotBlank() && !WireGuardConfigBuilder.isValidWireGuardKey(trimmedPsk) -> {
                            validationError = "PresharedKey is not a valid Base64 WireGuard key."
                        }
                        else -> {
                            validationError = null
                            onSave(
                                label,
                                selectedCountry.code,
                                city,
                                trimmedEndpoint,
                                trimmedPubKey,
                                interfaceAddress,
                                trimmedPrivKey,
                                allowedIps,
                                dnsServers,
                                mtuText.toIntOrNull() ?: 1420,
                                trimmedPsk
                            )
                            onDismiss()
                        }
                    }
                },
                modifier = Modifier.testTag("save_custom_wg_button")
            ) {
                Text("Save US Server")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
