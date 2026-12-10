package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.CountryCatalog
import com.example.domain.model.CountryInfo
import com.example.domain.model.SubscriptionTier
import com.example.domain.model.VpnServer
import com.example.ui.components.AddCustomWireGuardDialog
import com.example.ui.components.ReputationBadge
import com.example.ui.components.TierBadge
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralError
import com.example.ui.theme.DeepRoyalPurple
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.viewmodel.AegisUiState

private enum class ServerFilter(val label: String) {
    ALL("All (18)"),
    OPERATIONAL("Operational"),
    FREE("Free"),
    PREMIUM("Premium"),
    DEDICATED("Dedicated IP")
}

@Composable
fun ServersScreen(
    uiState: AegisUiState,
    onSelectServer: (VpnServer) -> Unit,
    onConnectServer: (VpnServer) -> Unit,
    onSmartSelect: () -> Unit,
    onRefreshPings: () -> Unit,
    onSaveCustomServer: (String, String, String, String, String, String, String, String, String, Int, String) -> Unit,
    onDeleteCustomServer: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ServerFilter.ALL) }
    var expandedCountryCode by remember { mutableStateOf<String?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }

    val allServers = uiState.allOperationalServers
    val serversByCountry = remember(allServers) {
        allServers.groupBy { it.countryCode.uppercase() }
    }

    val filteredCountries = remember(query, filter, serversByCountry) {
        CountryCatalog.supportedCountries.filter { country ->
            val countryServers = serversByCountry[country.code].orEmpty()
            val matchesQuery = query.isBlank() ||
                country.name.contains(query, ignoreCase = true) ||
                country.code.contains(query, ignoreCase = true) ||
                country.region.contains(query, ignoreCase = true) ||
                countryServers.any {
                    it.city.contains(query, ignoreCase = true) ||
                        it.label.contains(query, ignoreCase = true)
                }

            val matchesFilter = when (filter) {
                ServerFilter.ALL -> true
                ServerFilter.OPERATIONAL -> countryServers.isNotEmpty()
                ServerFilter.FREE -> country.defaultTier == SubscriptionTier.FREE ||
                    countryServers.any { it.tier == SubscriptionTier.FREE || it.isCustom }
                ServerFilter.PREMIUM -> country.defaultTier == SubscriptionTier.PREMIUM ||
                    countryServers.any { it.tier == SubscriptionTier.PREMIUM }
                ServerFilter.DEDICATED -> countryServers.any { it.dedicatedIp }
            }
            matchesQuery && matchesFilter
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Global Locations",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${allServers.size} operational node(s) across 18 supported countries",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onRefreshPings,
                        enabled = !uiState.isPingingServers && allServers.isNotEmpty(),
                        modifier = Modifier.testTag("refresh_pings_button")
                    ) {
                        if (uiState.isPingingServers) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "Measure live server ping",
                                tint = ElectricCyan
                            )
                        }
                    }
                }
            }

            // Search Input
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search country, region, or city…") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("country_search_input")
                )
            }

            // Filter Chips
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ServerFilter.entries.forEach { itemFilter ->
                        FilterChip(
                            selected = filter == itemFilter,
                            onClick = { filter = itemFilter },
                            label = { Text(itemFilter.label) },
                            modifier = Modifier.testTag("filter_${itemFilter.name.lowercase()}")
                        )
                    }
                }
            }

            // Smart Recommendation Banner
            item {
                val smart = uiState.smartRecommendation
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ObsidianSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            width = 1.dp,
                            brush = Brush.horizontalGradient(listOf(ElectricCyan, DeepRoyalPurple)),
                            shape = RoundedCornerShape(18.dp)
                        )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Smart Server Selection",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            if (smart.recommended != null) {
                                Text(
                                    text = "Score ${smart.score}/100",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmeraldConnected
                                )
                            }
                        }

                        if (smart.recommended != null) {
                            val rec = smart.recommended
                            val flag = CountryCatalog.byCode(rec.countryCode).flagEmoji
                            Text(
                                text = "$flag ${rec.label} · ${rec.city}, ${rec.countryName}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = smart.reasons.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = onSmartSelect,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Use Recommended Server")
                            }
                        } else {
                            Text(
                                text = "No operational servers are currently online. Tap + below to add a real WireGuard server or provision nodes from the Admin Dashboard.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Featured Core Regions: United States & India (Professional VPN Picker Cards)
            if (query.isBlank() && (filter == ServerFilter.ALL || filter == ServerFilter.OPERATIONAL)) {
                item {
                    Text(
                        text = "Featured VPN Locations",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                val featuredCodes = listOf("US", "IN")
                items(featuredCodes, key = { "featured_$it" }) { code ->
                    val countryInfo = CountryCatalog.byCode(code)
                    val matchingServers = serversByCountry[code].orEmpty()
                    FeaturedRegionCard(
                        country = countryInfo,
                        servers = matchingServers,
                        selectedServerId = uiState.selectedServer?.id,
                        onConnect = { server -> onConnectServer(server) },
                        onConfigure = { showAddDialog = true }
                    )
                }
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "All Supported Countries (18)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            // 18 Countries List
            items(filteredCountries, key = { it.code }) { country ->
                val servers = serversByCountry[country.code].orEmpty()
                val expanded = expandedCountryCode == country.code
                CountryCard(
                    country = country,
                    servers = servers,
                    selectedServerId = uiState.selectedServer?.id,
                    expanded = expanded,
                    onToggleExpand = {
                        expandedCountryCode = if (expanded) null else country.code
                    },
                    onSelectServer = onSelectServer,
                    onConnectServer = onConnectServer,
                    onDeleteCustomServer = onDeleteCustomServer
                )
            }
        }

        FloatingActionButton(
            onClick = { showAddDialog = true },
            containerColor = ElectricCyan,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(18.dp)
                .testTag("add_custom_server_fab")
        ) {
            Icon(Icons.Filled.Add, contentDescription = "Add WireGuard server")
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
private fun FeaturedRegionCard(
    country: CountryInfo,
    servers: List<VpnServer>,
    selectedServerId: String?,
    onConnect: (VpnServer) -> Unit,
    onConfigure: () -> Unit
) {
    val bestServer = remember(servers) {
        servers.sortedWith(
            compareBy<VpnServer>(
                { it.measuredPingMs ?: Int.MAX_VALUE },
                { it.serverLoad }
            )
        ).firstOrNull()
    }
    val isAvailable = bestServer != null
    val isSelected = bestServer != null && bestServer.id == selectedServerId
    val statusColor = if (isAvailable) EmeraldConnected else AmberWarning
    val loadPercent = bestServer?.serverLoad ?: 0

    Surface(
        color = ObsidianSurface,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                brush = if (isSelected) {
                    Brush.horizontalGradient(listOf(ElectricCyan, DeepRoyalPurple))
                } else {
                    Brush.horizontalGradient(listOf(ObsidianBorder, ObsidianBorder))
                },
                shape = RoundedCornerShape(20.dp)
            )
            .testTag("featured_region_${country.code.lowercase()}")
    ) {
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = country.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            color = statusColor.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.border(1.dp, statusColor.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        ) {
                            Text(
                                text = if (isAvailable) "Available" else "Unavailable",
                                style = MaterialTheme.typography.labelSmall,
                                color = statusColor,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = bestServer?.let { "${it.city} · ${it.endpoint}" }
                            ?: "${country.region} · No operational ${country.name} server provisioned yet",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (bestServer != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Ping: ${bestServer.measuredPingMs?.let { "$it ms" } ?: "Tap refresh"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = ElectricCyan
                    )
                    LinearProgressIndicator(
                        progress = { (loadPercent / 100f).coerceIn(0f, 1f) },
                        color = when {
                            loadPercent < 50 -> EmeraldConnected
                            loadPercent < 80 -> AmberWarning
                            else -> CoralError
                        },
                        trackColor = ObsidianBorder,
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                    Text(
                        text = "$loadPercent% load",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = { onConnect(bestServer) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isSelected) EmeraldConnected else ElectricCyan
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("connect_region_${country.code.lowercase()}_button")
                ) {
                    Text(
                        text = if (isSelected) "Connect · ${country.name}" else "Connect to ${country.name}",
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                OutlinedButton(
                    onClick = onConfigure,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("configure_region_${country.code.lowercase()}_button")
                ) {
                    Text(
                        text = "Add ${country.name} WireGuard Server (.conf)",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun CountryCard(
    country: CountryInfo,
    servers: List<VpnServer>,
    selectedServerId: String?,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onSelectServer: (VpnServer) -> Unit,
    onConnectServer: (VpnServer) -> Unit,
    onDeleteCustomServer: (String) -> Unit
) {
    val bestPing = servers.mapNotNull { it.measuredPingMs }.minOrNull()
    val avgLoad = if (servers.isNotEmpty()) servers.map { it.serverLoad }.average().toInt() else null
    val hasOperational = servers.isNotEmpty()

    Surface(
        color = ObsidianSurface,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (servers.any { it.id == selectedServerId }) ElectricCyan else ObsidianBorder,
                shape = RoundedCornerShape(18.dp)
            )
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = country.flagEmoji,
                    style = MaterialTheme.typography.headlineMedium
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = country.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        TierBadge(tier = country.defaultTier)
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = if (hasOperational) {
                            "${servers.size} operational server(s) · ${bestPing?.let { "$it ms" } ?: "Ping unmeasured"}"
                        } else {
                            "0 operational servers configured"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasOperational) EmeraldConnected else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (avgLoad != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LinearProgressIndicator(
                                progress = { (avgLoad / 100f).coerceIn(0f, 1f) },
                                color = when {
                                    avgLoad < 50 -> EmeraldConnected
                                    avgLoad < 80 -> AmberWarning
                                    else -> CoralError
                                },
                                trackColor = ObsidianBorder,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                            Text(
                                text = "$avgLoad% load",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (servers.isEmpty()) {
                        Text(
                            text = "No operational WireGuard nodes deployed in ${country.name} yet. Only verified operational nodes are listed here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(4.dp)
                        )
                    } else {
                        servers.forEach { server ->
                            val isSelected = server.id == selectedServerId
                            Surface(
                                color = ObsidianSurface,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(
                                        1.dp,
                                        if (isSelected) ElectricCyan else ObsidianBorder,
                                        RoundedCornerShape(14.dp)
                                    )
                                    .clickable { onSelectServer(server) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = "${server.label} (${server.city})",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Filled.CheckCircle,
                                                    contentDescription = "Selected",
                                                    tint = ElectricCyan,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = server.endpoint,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            TierBadge(
                                                tier = server.tier,
                                                dedicatedIp = server.dedicatedIp,
                                                isCustom = server.isCustom
                                            )
                                            ReputationBadge(
                                                status = server.reputationStatus,
                                                score = server.reputationScore
                                            )
                                            Text(
                                                text = server.measuredPingMs?.let { "$it ms" } ?: "Load ${server.serverLoad}%",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = ElectricCyan
                                            )
                                        }
                                    }

                                    Button(
                                        onClick = { onConnectServer(server) },
                                        colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.height(36.dp)
                                    ) {
                                        Text("Connect", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                    }

                                    if (server.isCustom) {
                                        IconButton(onClick = { onDeleteCustomServer(server.id) }) {
                                            Icon(
                                                imageVector = Icons.Filled.Delete,
                                                contentDescription = "Delete custom server",
                                                tint = CoralError
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
