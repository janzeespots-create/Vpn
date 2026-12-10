package com.example

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.local.AegisLocalRepository
import com.example.security.KeystoreCryptoManager
import com.example.ui.screens.AdminScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.screens.MembershipScreen
import com.example.ui.screens.ServersScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AegisVpnTheme
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.viewmodel.AegisViewModel
import com.example.vpn.WireGuardEngine

const val ROUTE_DASHBOARD = "dashboard"
const val ROUTE_SERVERS = "servers"
const val ROUTE_DIAGNOSTICS = "diagnostics"
const val ROUTE_MEMBERSHIP = "membership"
const val ROUTE_SETTINGS = "settings"
const val ROUTE_ADMIN = "admin"

private data class NavDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val TopLevelDestinations = listOf(
    NavDestination(ROUTE_DASHBOARD, "VPN", Icons.Filled.Shield, Icons.Outlined.Shield),
    NavDestination(ROUTE_SERVERS, "Servers", Icons.Filled.Language, Icons.Outlined.Language),
    NavDestination(ROUTE_DIAGNOSTICS, "Inspect", Icons.Filled.NetworkCheck, Icons.Outlined.NetworkCheck),
    NavDestination(ROUTE_MEMBERSHIP, "Plans", Icons.Filled.WorkspacePremium, Icons.Outlined.WorkspacePremium),
    NavDestination(ROUTE_SETTINGS, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            AegisApp()
        }
    }
}

@Composable
private fun AegisApp() {
    val context = LocalContext.current

    val viewModel: AegisViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                AegisViewModel(
                    appContext = app,
                    repository = AegisLocalRepository(app),
                    keystore = KeystoreCryptoManager(app)
                )
            }
        }
    )

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val pendingServerToConnect = remember { androidx.compose.runtime.mutableStateOf<com.example.domain.model.VpnServer?>(null) }

    // Android VpnService system consent launcher
    val vpnConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val target = pendingServerToConnect.value
        pendingServerToConnect.value = null
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.connectSelectedServer(explicitServer = target)
        }
    }

    val requestConnect: (com.example.domain.model.VpnServer?) -> Unit = { explicitServer ->
        val consentIntent = WireGuardEngine.prepareVpnConsentIntent(context)
        if (consentIntent != null) {
            pendingServerToConnect.value = explicitServer
            vpnConsentLauncher.launch(consentIntent)
        } else {
            viewModel.connectSelectedServer(explicitServer = explicitServer)
        }
    }

    LaunchedEffect(uiState.statusBanner, uiState.errorBanner) {
        val msg = uiState.errorBanner ?: uiState.statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanners()
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: ROUTE_DASHBOARD

    val navigateTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    AegisVpnTheme(darkTheme = uiState.userProfile.darkTheme) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = {
                    SnackbarHost(snackbarHostState) { data ->
                        Snackbar(
                            snackbarData = data,
                            containerColor = ObsidianSurfaceElevated,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            actionColor = ElectricCyan,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .border(1.dp, ElectricCyan.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                        )
                    }
                },
                bottomBar = {
                    if (!useRail && currentRoute != ROUTE_ADMIN) {
                        NavigationBar(containerColor = ObsidianSurface) {
                            TopLevelDestinations.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTab(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = dest.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier.testTag("nav_${dest.route}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail && currentRoute != ROUTE_ADMIN) {
                        NavigationRail(
                            containerColor = ObsidianSurface,
                            modifier = Modifier.fillMaxHeight()
                        ) {
                            TopLevelDestinations.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTab(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = dest.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier.testTag("nav_${dest.route}")
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        NavHost(
                            navController = navController,
                            startDestination = ROUTE_DASHBOARD
                        ) {
                            composable(ROUTE_DASHBOARD) {
                                DashboardScreen(
                                    uiState = uiState,
                                    onConnectClick = { requestConnect(null) },
                                    onDisconnectClick = viewModel::disconnect,
                                    onOpenServers = { navigateTab(ROUTE_SERVERS) },
                                    onSmartSelect = viewModel::applySmartSelection,
                                    onOpenDiagnostics = { navigateTab(ROUTE_DIAGNOSTICS) },
                                    onOpenSettings = { navigateTab(ROUTE_SETTINGS) },
                                    onAutoProvision = viewModel::autoProvisionDefaultNode,
                                    onImportUsConf = viewModel::importUsWireGuardConf,
                                    onSaveCustomServer = viewModel::addCustomWireGuardServer
                                )
                            }
                            composable(ROUTE_SERVERS) {
                                ServersScreen(
                                    uiState = uiState,
                                    onSelectServer = { server ->
                                        viewModel.selectServer(server)
                                        navigateTab(ROUTE_DASHBOARD)
                                    },
                                    onConnectServer = { server ->
                                        navigateTab(ROUTE_DASHBOARD)
                                        requestConnect(server)
                                    },
                                    onSmartSelect = {
                                        viewModel.applySmartSelection()
                                        navigateTab(ROUTE_DASHBOARD)
                                    },
                                    onRefreshPings = viewModel::measureAllServerPings,
                                    onSaveCustomServer = viewModel::addCustomWireGuardServer,
                                    onDeleteCustomServer = viewModel::deleteCustomServer
                                )
                            }
                            composable(ROUTE_DIAGNOSTICS) {
                                DiagnosticsScreen(
                                    uiState = uiState,
                                    onRunDiagnostics = viewModel::runDiagnostics,
                                    onSelectAlternativeServer = { alt ->
                                        viewModel.selectServer(alt)
                                        navigateTab(ROUTE_DASHBOARD)
                                    }
                                )
                            }
                            composable(ROUTE_MEMBERSHIP) {
                                MembershipScreen(uiState = uiState)
                            }
                            composable(ROUTE_SETTINGS) {
                                SettingsScreen(
                                    uiState = uiState,
                                    onUpdateSettings = viewModel::updateSettings,
                                    onToggleExcludedApp = viewModel::toggleExcludedApp,
                                    onRotateKey = viewModel::rotateDeviceWireGuardKey,
                                    onSyncBackend = viewModel::syncServersFromBackend,
                                    onOpenFleetManager = { navController.navigate(ROUTE_ADMIN) }
                                )
                            }
                            composable(ROUTE_ADMIN) {
                                AdminScreen(
                                    uiState = uiState,
                                    onBack = { navController.popBackStack() },
                                    onSaveServer = viewModel::saveFleetServer,
                                    onToggleOperational = viewModel::toggleFleetServerOperational,
                                    onDeleteServer = viewModel::deleteFleetServer
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
