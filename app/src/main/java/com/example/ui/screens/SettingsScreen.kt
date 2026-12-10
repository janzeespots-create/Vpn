package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AltRoute
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.domain.model.DnsProvider
import com.example.domain.model.VpnProtocol
import com.example.ui.theme.DeepRoyalPurple
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.viewmodel.AegisUiState

private enum class SettingsDialogType {
    NONE, DNS, SPLIT_TUNNELING, LANGUAGE, PROTOCOL, BACKEND_URL, PRIVACY, TERMS, SUPPORT, ABOUT
}

private val CommonSplitTunnelApps = listOf(
    "com.android.chrome" to "Google Chrome",
    "org.mozilla.firefox" to "Mozilla Firefox",
    "com.brave.browser" to "Brave Browser",
    "com.microsoft.emmx" to "Microsoft Edge",
    "com.sec.android.app.sbrowser" to "Samsung Internet"
)

private val SupportedLanguages = listOf(
    "en" to "English",
    "es" to "Español",
    "fr" to "Français",
    "de" to "Deutsch",
    "ar" to "العربية",
    "ja" to "日本語",
    "ko" to "한국어",
    "tr" to "Türkçe"
)

@Composable
fun SettingsScreen(
    uiState: AegisUiState,
    onUpdateSettings: (Map<String, Any?>) -> Unit,
    onToggleExcludedApp: (String) -> Unit,
    onRotateKey: () -> Unit,
    onSyncBackend: () -> Unit,
    onOpenFleetManager: () -> Unit
) {
    val context = LocalContext.current
    val profile = uiState.userProfile
    var activeDialog by remember { mutableStateOf(SettingsDialogType.NONE) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onUpdateSettings(mapOf("notificationsEnabled" to granted))
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Settings & Privacy",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "On-device encrypted storage · No account required",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Local WireGuard Server Fleet Manager Shortcut
        item {
            Surface(
                color = DeepRoyalPurple.copy(alpha = 0.16f),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, DeepRoyalPurple, RoundedCornerShape(18.dp))
                    .clickable(onClick = onOpenFleetManager)
                    .testTag("open_admin_console_button")
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.AdminPanelSettings,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "WireGuard Server Fleet Manager",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Add, enable, or remove operational WireGuard server nodes",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Open Server Fleet Manager",
                        tint = ElectricCyan
                    )
                }
            }
        }

        // Security & Connection Group
        item {
            SettingsSectionCard(title = "Connection & Leak Protection") {
                SettingsToggleRow(
                    icon = Icons.Filled.Power,
                    title = "Auto Connect",
                    subtitle = "Automatically initiate tunnel when opening Aegis VPN",
                    checked = profile.autoConnect,
                    testTag = "toggle_auto_connect",
                    onCheckedChange = { onUpdateSettings(mapOf("autoConnect" to it)) }
                )
                HorizontalDivider(color = ObsidianBorder)
                SettingsToggleRow(
                    icon = Icons.Filled.Security,
                    title = "Kill Switch",
                    subtitle = "Prevent accidental traffic leaks on tunnel interruption",
                    checked = profile.killSwitch,
                    testTag = "toggle_kill_switch",
                    onCheckedChange = { onUpdateSettings(mapOf("killSwitch" to it)) }
                )
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text("Configure Android OS Always-On VPN & Block Without VPN")
                }
                HorizontalDivider(color = ObsidianBorder)
                SettingsToggleRow(
                    icon = Icons.Filled.Dns,
                    title = "DNS Leak Protection",
                    subtitle = "Provider: ${DnsProvider.fromRaw(profile.dnsProvider).label}",
                    checked = profile.dnsProtection,
                    testTag = "toggle_dns_protection",
                    onCheckedChange = { onUpdateSettings(mapOf("dnsProtection" to it)) }
                )
                SettingsActionRow(
                    icon = Icons.Filled.Tune,
                    title = "Secure DNS Resolver",
                    value = DnsProvider.fromRaw(profile.dnsProvider).label,
                    onClick = { activeDialog = SettingsDialogType.DNS }
                )
                HorizontalDivider(color = ObsidianBorder)
                SettingsToggleRow(
                    icon = Icons.Filled.GppGood,
                    title = "IPv6 Leak Protection",
                    subtitle = "Route ::/0 inside tunnel to block IPv6 bypass",
                    checked = profile.ipv6Protection,
                    testTag = "toggle_ipv6_protection",
                    onCheckedChange = { onUpdateSettings(mapOf("ipv6Protection" to it)) }
                )
                HorizontalDivider(color = ObsidianBorder)
                SettingsActionRow(
                    icon = Icons.Filled.AltRoute,
                    title = "Split Tunneling (Bypass Apps)",
                    value = if (profile.excludedAppPackages.isEmpty()) "All apps protected" else "${profile.excludedAppPackages.size} bypassed",
                    onClick = { activeDialog = SettingsDialogType.SPLIT_TUNNELING }
                )
                HorizontalDivider(color = ObsidianBorder)
                SettingsActionRow(
                    icon = Icons.Filled.VpnKey,
                    title = "VPN Protocol",
                    value = VpnProtocol.fromRaw(profile.protocol).displayName,
                    onClick = { activeDialog = SettingsDialogType.PROTOCOL }
                )
            }
        }

        // Infrastructure & Key Management Group
        item {
            SettingsSectionCard(title = "Backend API & Android Keystore") {
                SettingsActionRow(
                    icon = Icons.Filled.CloudSync,
                    title = "Aegis Backend API URL",
                    value = profile.backendApiUrl?.ifBlank { "Local device mode" } ?: "Local device mode",
                    onClick = { activeDialog = SettingsDialogType.BACKEND_URL }
                )
                if (!profile.backendApiUrl.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = onSyncBackend,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("Sync Operational Servers from Backend API")
                    }
                }
                HorizontalDivider(color = ObsidianBorder)
                SettingsActionRow(
                    icon = Icons.Filled.Key,
                    title = "Rotate Device WireGuard Keypair",
                    value = "AES-256-GCM",
                    onClick = onRotateKey
                )
            }
        }

        // App Preferences Group
        item {
            SettingsSectionCard(title = "Application Preferences") {
                SettingsActionRow(
                    icon = Icons.Filled.Language,
                    title = "Language",
                    value = SupportedLanguages.firstOrNull { it.first == profile.language }?.second ?: "English",
                    onClick = { activeDialog = SettingsDialogType.LANGUAGE }
                )
                HorizontalDivider(color = ObsidianBorder)
                SettingsToggleRow(
                    icon = Icons.Filled.DarkMode,
                    title = "Dark Theme",
                    subtitle = "Obsidian dark theme optimized for OLED displays",
                    checked = profile.darkTheme,
                    testTag = "toggle_dark_theme",
                    onCheckedChange = { onUpdateSettings(mapOf("darkTheme" to it)) }
                )
                HorizontalDivider(color = ObsidianBorder)
                SettingsToggleRow(
                    icon = Icons.Filled.Notifications,
                    title = "Tunnel Notifications",
                    subtitle = "Persistent speed and connection status alerts",
                    checked = profile.notificationsEnabled,
                    testTag = "toggle_notifications",
                    onCheckedChange = { enabled ->
                        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (!granted) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                onUpdateSettings(mapOf("notificationsEnabled" to true))
                            }
                        } else {
                            onUpdateSettings(mapOf("notificationsEnabled" to enabled))
                        }
                    }
                )
            }
        }

        // Legal & Support Group
        item {
            SettingsSectionCard(title = "Legal, Support & About") {
                SettingsActionRow(
                    icon = Icons.Filled.Policy,
                    title = "Privacy Policy",
                    value = "Zero-Log",
                    onClick = { activeDialog = SettingsDialogType.PRIVACY }
                )
                HorizontalDivider(color = ObsidianBorder)
                SettingsActionRow(
                    icon = Icons.Filled.Description,
                    title = "Terms & Conditions",
                    value = "View",
                    onClick = { activeDialog = SettingsDialogType.TERMS }
                )
                HorizontalDivider(color = ObsidianBorder)
                SettingsActionRow(
                    icon = Icons.Filled.HelpOutline,
                    title = "Contact Support",
                    value = "Help",
                    onClick = { activeDialog = SettingsDialogType.SUPPORT }
                )
                HorizontalDivider(color = ObsidianBorder)
                SettingsActionRow(
                    icon = Icons.Filled.Info,
                    title = "About Aegis VPN",
                    value = "v${BuildConfig.VERSION_NAME}",
                    onClick = { activeDialog = SettingsDialogType.ABOUT }
                )
            }
        }

        item {
            Spacer(Modifier.height(16.dp))
        }
    }

    // Dialogs
    when (activeDialog) {
        SettingsDialogType.DNS -> {
            var selectedDns by remember { mutableStateOf(DnsProvider.fromRaw(profile.dnsProvider)) }
            var customDnsInput by remember { mutableStateOf(profile.customDns.orEmpty()) }
            AlertDialog(
                onDismissRequest = { activeDialog = SettingsDialogType.NONE },
                containerColor = ObsidianSurface,
                title = { Text("Secure DNS Resolver") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DnsProvider.entries.forEach { provider ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedDns = provider }
                            ) {
                                RadioButton(
                                    selected = selectedDns == provider,
                                    onClick = { selectedDns = provider }
                                )
                                Column {
                                    Text(provider.label, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        provider.servers.ifBlank { provider.description },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        if (selectedDns == DnsProvider.CUSTOM) {
                            OutlinedTextField(
                                value = customDnsInput,
                                onValueChange = { customDnsInput = it },
                                label = { Text("Custom DNS IP(s)") },
                                placeholder = { Text("1.1.1.1, 9.9.9.9") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        onUpdateSettings(
                            mapOf(
                                "dnsProvider" to selectedDns.name,
                                "customDns" to customDnsInput.trim().take(64)
                            )
                        )
                        activeDialog = SettingsDialogType.NONE
                    }) { Text("Save") }
                },
                dismissButton = {
                    TextButton(onClick = { activeDialog = SettingsDialogType.NONE }) { Text("Cancel") }
                }
            )
        }

        SettingsDialogType.SPLIT_TUNNELING -> {
            var customPackage by remember { mutableStateOf("") }
            val excluded = profile.excludedAppPackages
            val customEntries = excluded.filter { pkg -> CommonSplitTunnelApps.none { it.first == pkg } }

            AlertDialog(
                onDismissRequest = { activeDialog = SettingsDialogType.NONE },
                containerColor = ObsidianSurface,
                title = { Text("Split Tunneling (App Bypass)") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Apps checked below bypass the VPN tunnel and use your direct ISP connection (useful when a website blocks shared VPN IPs). Reconnect VPN after changing.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        CommonSplitTunnelApps.forEach { (pkg, appLabel) ->
                            val isChecked = excluded.contains(pkg)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleExcludedApp(pkg) }
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { onToggleExcludedApp(pkg) }
                                )
                                Column {
                                    Text(appLabel, style = MaterialTheme.typography.titleSmall)
                                    Text(pkg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        customEntries.forEach { pkg ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleExcludedApp(pkg) }
                            ) {
                                Checkbox(
                                    checked = true,
                                    onCheckedChange = { onToggleExcludedApp(pkg) }
                                )
                                Text(pkg, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        OutlinedTextField(
                            value = customPackage,
                            onValueChange = { customPackage = it },
                            label = { Text("Add app package ID (optional)") },
                            placeholder = { Text("com.example.bankapp") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (customPackage.trim().contains(".")) {
                            Button(
                                onClick = {
                                    onToggleExcludedApp(customPackage.trim())
                                    customPackage = ""
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Add Package to Bypass")
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = SettingsDialogType.NONE }) { Text("Done") }
                }
            )
        }

        SettingsDialogType.LANGUAGE -> {
            AlertDialog(
                onDismissRequest = { activeDialog = SettingsDialogType.NONE },
                containerColor = ObsidianSurface,
                title = { Text("Select Language") },
                text = {
                    Column {
                        SupportedLanguages.forEach { (code, name) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onUpdateSettings(mapOf("language" to code))
                                        activeDialog = SettingsDialogType.NONE
                                    }
                                    .padding(vertical = 4.dp)
                            ) {
                                RadioButton(selected = profile.language == code, onClick = {
                                    onUpdateSettings(mapOf("language" to code))
                                    activeDialog = SettingsDialogType.NONE
                                })
                                Text(name, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = SettingsDialogType.NONE }) { Text("Close") }
                }
            )
        }

        SettingsDialogType.PROTOCOL -> {
            AlertDialog(
                onDismissRequest = { activeDialog = SettingsDialogType.NONE },
                containerColor = ObsidianSurface,
                title = { Text("VPN Tunnel Protocol") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "WireGuard® (Active Standard)",
                            style = MaterialTheme.typography.titleMedium,
                            color = ElectricCyan
                        )
                        Text(
                            text = "Cipher Suite: ChaCha20-Poly1305 authenticated encryption, Curve25519 ECDH key exchange, BLAKE2s hashing, and SipHash24.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Uses official WireGuard GoBackend integrated directly with Android VpnService for fast roaming across Wi-Fi and mobile data.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = SettingsDialogType.NONE }) { Text("OK") }
                }
            )
        }

        SettingsDialogType.BACKEND_URL -> {
            var apiUrl by remember { mutableStateOf(profile.backendApiUrl.orEmpty()) }
            AlertDialog(
                onDismissRequest = { activeDialog = SettingsDialogType.NONE },
                containerColor = ObsidianSurface,
                title = { Text("Aegis Backend API Endpoint") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Optionally connect this app to your deployed Aegis Node.js + PostgreSQL backend (HTTPS required) for automated WireGuard peer provisioning, IP reputation proxy checks, and subscription verification.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = apiUrl,
                            onValueChange = { apiUrl = it },
                            label = { Text("HTTPS Base URL") },
                            placeholder = { Text("https://api.yourdomain.com") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        onUpdateSettings(mapOf("backendApiUrl" to apiUrl.trim().take(256)))
                        activeDialog = SettingsDialogType.NONE
                    }) { Text("Save") }
                },
                dismissButton = {
                    TextButton(onClick = { activeDialog = SettingsDialogType.NONE }) { Text("Cancel") }
                }
            )
        }

        SettingsDialogType.PRIVACY -> InfoModalDialog(
            title = "Aegis VPN Privacy Policy",
            body = "Aegis VPN is architected with strict data minimization:\n\n" +
                "• Zero Traffic & Browsing Logs: We do not log websites visited, DNS queries, or tunnel payload contents.\n" +
                "• Local Key Isolation: WireGuard Curve25519 private keys are generated on-device and encrypted with AES-256-GCM via Android Keystore. Private keys are never uploaded.\n" +
                "• Accountless Local Storage: Preferences, configured WireGuard endpoints, and diagnostics are stored locally on your device using Room and DataStore—no account or login is required.\n" +
                "• Diagnostics: Diagnostic records are created only when you explicitly run a check or when a tunnel handshake error occurs.",
            onDismiss = { activeDialog = SettingsDialogType.NONE }
        )

        SettingsDialogType.TERMS -> InfoModalDialog(
            title = "Terms & Conditions",
            body = "By using Aegis VPN, you agree to use encrypted tunnel infrastructure solely for lawful privacy, security, and network protection purposes.\n\n" +
                "• Service Availability: VPN connectivity requires operational WireGuard servers configured by you or synced from your HTTPS backend.\n" +
                "• Third-Party Website Policies: Aegis VPN does not guarantee that every third-party website or service will accept traffic from datacenter VPN IP addresses.\n" +
                "• Subscriptions: Premium memberships are verified server-side via Google Play Billing.",
            onDismiss = { activeDialog = SettingsDialogType.NONE }
        )

        SettingsDialogType.SUPPORT -> InfoModalDialog(
            title = "Contact Support",
            body = "Need assistance with WireGuard server configuration, peer key registration, or subscription verification?\n\n" +
                "• Support Email: support@aegisvpn.example\n" +
                "• Diagnostics Tip: Run a live check in the Diagnostics tab first to inspect tunnel handshake timing, DNS resolvers, and IP reputation.\n" +
                "• Documentation: See docs/DEPLOYMENT_AND_BUILD.md in the project repository for WireGuard server and backend setup.",
            onDismiss = { activeDialog = SettingsDialogType.NONE }
        )

        SettingsDialogType.ABOUT -> InfoModalDialog(
            title = "About Aegis VPN",
            body = "Aegis VPN v${BuildConfig.VERSION_NAME}\n\n" +
                "• VPN Engine: Official WireGuard® GoBackend + Android VpnService\n" +
                "• Key Vault: Hardware-backed Android Keystore (AES-256-GCM)\n" +
                "• Storage: Local Room SQLite & Jetpack DataStore (no login required)\n" +
                "• Architecture: Kotlin, Jetpack Compose Material 3, Clean MVVM, Optional Node.js/PostgreSQL Backend",
            onDismiss = { activeDialog = SettingsDialogType.NONE }
        )

        SettingsDialogType.NONE -> Unit
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = ElectricCyan,
            modifier = Modifier.padding(start = 4.dp)
        )
        Surface(
            color = ObsidianSurface,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, ObsidianBorder, RoundedCornerShape(18.dp))
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    value: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun InfoModalDialog(
    title: String,
    body: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text(title) },
        text = { Text(body, style = MaterialTheme.typography.bodySmall) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
