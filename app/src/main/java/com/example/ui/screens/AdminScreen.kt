package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.People
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.CountryCatalog
import com.example.domain.model.SubscriptionTier
import com.example.ui.components.ReputationBadge
import com.example.ui.components.TierBadge
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.viewmodel.AegisUiState

@Composable
fun AdminScreen(
    uiState: AegisUiState,
    onBack: () -> Unit,
    onSaveServer: (
        existingId: String?,
        countryCode: String,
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
    ) -> Unit,
    onToggleOperational: (String, Boolean) -> Unit,
    onDeleteServer: (String) -> Unit
) {
    var showAddServerDialog by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("WireGuard Fleet Manager", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "Manage operational WireGuard server nodes (${uiState.managedServers.size})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = { showAddServerDialog = true },
                modifier = Modifier.testTag("admin_add_server_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add Node")
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (uiState.managedServers.isEmpty()) {
                item {
                    Surface(
                        color = ObsidianSurface,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(16.dp))
                    ) {
                        Text(
                            text = "No managed WireGuard servers added yet. Tap 'Add Node' to register a real operational WireGuard server or sync from your HTTPS backend in Settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(uiState.managedServers, key = { it.id }) { server ->
                    val flag = CountryCatalog.byCode(server.countryCode).flagEmoji
                    Surface(
                        color = ObsidianSurface,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(16.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(flag, style = MaterialTheme.typography.headlineSmall)
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${server.hostname} · ${server.city}, ${server.countryCode}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        server.endpoint,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = server.operational,
                                    onCheckedChange = { onToggleOperational(server.id, it) }
                                )
                                IconButton(onClick = { onDeleteServer(server.id) }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Delete server", tint = CoralError)
                                }
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TierBadge(tier = server.tier, dedicatedIp = server.dedicatedIp)
                                ReputationBadge(status = server.reputationStatus, score = server.reputationScore)
                                Text(
                                    "Load ${server.serverLoad}% · Uptime ${server.uptimePercent}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ElectricCyan
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddServerDialog) {
        AdminServerEditorDialog(
            onDismiss = { showAddServerDialog = false },
            onSave = { code, city, host, ep, pubKey, tier, dedicated, load ->
                onSaveServer(
                    null,
                    code,
                    city,
                    host,
                    ep,
                    pubKey,
                    "0.0.0.0/0, ::/0",
                    "1.1.1.1, 9.9.9.9",
                    1420,
                    tier,
                    dedicated,
                    true,
                    load,
                    99,
                    85,
                    "MODERATE",
                    "DATACENTER"
                )
                showAddServerDialog = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdminServerEditorDialog(
    onDismiss: () -> Unit,
    onSave: (
        countryCode: String,
        city: String,
        hostname: String,
        endpoint: String,
        publicKey: String,
        tier: String,
        dedicatedIp: Boolean,
        load: Int
    ) -> Unit
) {
    var selectedCountry by remember { mutableStateOf(CountryCatalog.supportedCountries.first()) }
    var expanded by remember { mutableStateOf(false) }
    var city by remember { mutableStateOf("") }
    var hostname by remember { mutableStateOf("") }
    var endpoint by remember { mutableStateOf("") }
    var publicKey by remember { mutableStateOf("") }
    var isPremium by remember { mutableStateOf(false) }
    var dedicatedIp by remember { mutableStateOf(false) }
    var loadText by remember { mutableStateOf("12") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text("Add Operational WireGuard Server") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
                    OutlinedTextField(
                        value = "${selectedCountry.flagEmoji} ${selectedCountry.name} (${selectedCountry.code})",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Country") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        CountryCatalog.supportedCountries.forEach { c ->
                            DropdownMenuItem(
                                text = { Text("${c.flagEmoji} ${c.name}") },
                                onClick = {
                                    selectedCountry = c
                                    expanded = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(value = city, onValueChange = { city = it }, label = { Text("City") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = hostname, onValueChange = { hostname = it }, label = { Text("Hostname (e.g. us-nyc-01)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = endpoint, onValueChange = { endpoint = it }, label = { Text("Endpoint (host:port)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = publicKey, onValueChange = { publicKey = it }, label = { Text("WireGuard Server Public Key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = loadText, onValueChange = { loadText = it.filter { ch -> ch.isDigit() } }, label = { Text("Current Load % (0-100)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = isPremium, onCheckedChange = { isPremium = it })
                    Text("Premium Tier Server", style = MaterialTheme.typography.bodyMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = dedicatedIp, onCheckedChange = { dedicatedIp = it })
                    Text("Dedicated IP Capable", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    selectedCountry.code,
                    city,
                    hostname,
                    endpoint,
                    publicKey,
                    if (isPremium) "PREMIUM" else "FREE",
                    dedicatedIp,
                    (loadText.toIntOrNull() ?: 0).coerceIn(0, 100)
                )
            }) { Text("Save Node") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
