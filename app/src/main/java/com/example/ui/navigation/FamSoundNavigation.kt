package com.example.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.FamSoundViewModel
import com.example.ui.screens.AboutAppScreen
import com.example.ui.screens.AudioSourcesScreen
import com.example.ui.screens.AudioStreamingScreen
import com.example.ui.screens.ConnectDevicesScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DeviceSettingsScreen
import com.example.ui.screens.SyncSettingsScreen
import com.example.ui.screens.VolumeControlsScreen
import com.example.ui.screens.WelcomeScreen
import com.example.ui.theme.DeepPurple
import com.example.ui.theme.MutedLavender
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SurfaceObsidian
import kotlinx.serialization.Serializable

@Serializable
sealed interface AppRoute {
    @Serializable data object Welcome : AppRoute
    @Serializable data object Dashboard : AppRoute
    @Serializable data object ConnectDevices : AppRoute
    @Serializable data object AudioStreaming : AppRoute
    @Serializable data object SyncSettings : AppRoute
    @Serializable data object VolumeControls : AppRoute
    @Serializable data object AudioSources : AppRoute
    @Serializable data object DeviceSettings : AppRoute
    @Serializable data object AboutApp : AppRoute
}

private data class NavTabItem(
    val route: AppRoute,
    val label: String,
    val icon: ImageVector
)

private val primaryTabs = listOf(
    NavTabItem(AppRoute.Dashboard, "Studio", Icons.Default.Dashboard),
    NavTabItem(AppRoute.ConnectDevices, "Connect", Icons.Default.Link),
    NavTabItem(AppRoute.AudioStreaming, "Stream", Icons.Default.GraphicEq),
    NavTabItem(AppRoute.VolumeControls, "Volume", Icons.AutoMirrored.Filled.VolumeUp),
    NavTabItem(AppRoute.SyncSettings, "Sync", Icons.Default.Tune)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FamSoundAppShell(
    viewModel: FamSoundViewModel,
    navController: NavHostController = rememberNavController()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val connectionStatus by viewModel.connectionStatus.collectAsStateWithLifecycle()
    val connectedDesktop by viewModel.connectedDesktop.collectAsStateWithLifecycle()
    val isStreaming by viewModel.isStreaming.collectAsStateWithLifecycle()
    val activeSource by viewModel.activeSource.collectAsStateWithLifecycle()
    val volumeState by viewModel.volumeState.collectAsStateWithLifecycle()
    val syncMetrics by viewModel.syncMetrics.collectAsStateWithLifecycle()
    val waveform by viewModel.waveform.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val lastError by viewModel.lastError.collectAsStateWithLifecycle()
    val androidMicEnabled by viewModel.androidMicEnabled.collectAsStateWithLifecycle()
    val discoveredDevices by viewModel.discoveredDevices.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    val isWelcome = currentDest?.hasRoute<AppRoute.Welcome>() == true
    val isPrimaryTab = primaryTabs.any { tab -> currentDest?.hasRoute(tab.route::class) == true }

    val screenTitle = when {
        currentDest?.hasRoute<AppRoute.Welcome>() == true -> "Welcome"
        currentDest?.hasRoute<AppRoute.Dashboard>() == true -> "Fam Sound Tracker"
        currentDest?.hasRoute<AppRoute.ConnectDevices>() == true -> "Connect Devices"
        currentDest?.hasRoute<AppRoute.AudioStreaming>() == true -> "Audio Streaming"
        currentDest?.hasRoute<AppRoute.SyncSettings>() == true -> "Synchronization"
        currentDest?.hasRoute<AppRoute.VolumeControls>() == true -> "Volume Controls"
        currentDest?.hasRoute<AppRoute.AudioSources>() == true -> "Audio Sources"
        currentDest?.hasRoute<AppRoute.DeviceSettings>() == true -> "Device Settings"
        currentDest?.hasRoute<AppRoute.AboutApp>() == true -> "About App"
        else -> "Fam Sound Tracker"
    }

    val navigateTo: (AppRoute) -> Unit = { route ->
        navController.navigate(route) {
            launchSingleTop = true
        }
    }

    val startRoute: AppRoute = if (settings.onboardingCompleted) AppRoute.Dashboard else AppRoute.Welcome

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(ObsidianBlack, SurfaceObsidian, DeepPurple.copy(alpha = 0.35f), ObsidianBlack)
                )
            )
    ) {
        val useRail = maxWidth >= 600.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (useRail && !isWelcome) {
                NavigationRail(
                    containerColor = SurfaceObsidian,
                    modifier = Modifier.fillMaxHeight()
                ) {
                    primaryTabs.forEach { tab ->
                        val selected = currentDest?.hasRoute(tab.route::class) == true
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateTo(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
                        )
                    }
                    NavigationRailItem(
                        selected = currentDest?.hasRoute<AppRoute.AudioSources>() == true,
                        onClick = { navigateTo(AppRoute.AudioSources) },
                        icon = { Icon(Icons.Default.Mic, contentDescription = "Sources") },
                        label = { Text("Sources") }
                    )
                    NavigationRailItem(
                        selected = currentDest?.hasRoute<AppRoute.DeviceSettings>() == true,
                        onClick = { navigateTo(AppRoute.DeviceSettings) },
                        icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
                        label = { Text("Settings") }
                    )
                    NavigationRailItem(
                        selected = currentDest?.hasRoute<AppRoute.AboutApp>() == true,
                        onClick = { navigateTo(AppRoute.AboutApp) },
                        icon = { Icon(Icons.Default.Info, contentDescription = "About") },
                        label = { Text("About") }
                    )
                }
            }

            Scaffold(
                containerColor = ObsidianBlack.copy(alpha = 0f),
                contentWindowInsets = WindowInsets.safeDrawing,
                topBar = {
                    if (!isWelcome) {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = ObsidianBlack.copy(alpha = 0.78f)
                            ),
                            title = { Text(screenTitle, style = MaterialTheme.typography.titleLarge) },
                            navigationIcon = {
                                if (!isPrimaryTab) {
                                    IconButton(
                                        onClick = { navController.popBackStack() },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("top_back_button")
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                                    }
                                }
                            },
                            actions = {
                                IconButton(
                                    onClick = { navigateTo(AppRoute.AudioSources) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("action_audio_sources")
                                ) {
                                    Icon(Icons.Default.Mic, contentDescription = "Audio Sources")
                                }
                                IconButton(
                                    onClick = { navigateTo(AppRoute.DeviceSettings) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("action_device_settings")
                                ) {
                                    Icon(Icons.Default.Settings, contentDescription = "Device Settings")
                                }
                                IconButton(
                                    onClick = { navigateTo(AppRoute.AboutApp) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("action_about_app")
                                ) {
                                    Icon(Icons.Default.Info, contentDescription = "About App")
                                }
                            }
                        )
                    }
                },
                bottomBar = {
                    if (!useRail && !isWelcome) {
                        NavigationBar(
                            containerColor = SurfaceObsidian
                        ) {
                            primaryTabs.forEach { tab ->
                                val selected = currentDest?.hasRoute(tab.route::class) == true
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTo(tab.route) },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = NeonPurple,
                                        selectedTextColor = NeonPurple,
                                        indicatorColor = DeepPurple,
                                        unselectedIconColor = MutedLavender,
                                        unselectedTextColor = MutedLavender
                                    ),
                                    modifier = Modifier.testTag("nav_tab_${tab.label.lowercase()}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = startRoute,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 680.dp)
                    ) {
                        composable<AppRoute.Welcome> {
                            WelcomeScreen(
                                onEnterDashboard = {
                                    viewModel.completeOnboarding()
                                    navController.navigate(AppRoute.Dashboard) {
                                        popUpTo<AppRoute.Welcome> { inclusive = true }
                                    }
                                },
                                onQuickConnect = {
                                    viewModel.completeOnboarding()
                                    navController.navigate(AppRoute.ConnectDevices) {
                                        popUpTo<AppRoute.Welcome> { inclusive = true }
                                    }
                                }
                            )
                        }

                        composable<AppRoute.Dashboard> {
                            DashboardScreen(
                                connectionStatus = connectionStatus,
                                connectedDesktop = connectedDesktop,
                                isStreaming = isStreaming,
                                activeSource = activeSource,
                                volumeState = volumeState,
                                syncMetrics = syncMetrics,
                                waveform = waveform,
                                statusMessage = statusMessage,
                                onToggleStreaming = viewModel::toggleStreaming,
                                onAndroidVolumeChange = viewModel::setAndroidVolume,
                                onToggleAndroidMute = viewModel::toggleAndroidMute,
                                onLaptopVolumeChange = viewModel::setLaptopVolume,
                                onToggleLaptopMute = viewModel::toggleLaptopMute,
                                onNavigate = navigateTo
                            )
                        }

                        composable<AppRoute.ConnectDevices> {
                            ConnectDevicesScreen(
                                settings = settings,
                                connectionStatus = connectionStatus,
                                connectedDesktop = connectedDesktop,
                                discoveredDevices = discoveredDevices,
                                isScanning = isScanning,
                                statusMessage = statusMessage,
                                lastError = lastError,
                                onStartDiscovery = viewModel::startDiscovery,
                                onStopDiscovery = viewModel::stopDiscovery,
                                onRefreshDiscovery = viewModel::refreshDiscovery,
                                onConnect = viewModel::connect,
                                onConnectPayload = viewModel::connectWithPayload,
                                onDisconnect = viewModel::disconnect
                            )
                        }

                        composable<AppRoute.AudioStreaming> {
                            AudioStreamingScreen(
                                connectionStatus = connectionStatus,
                                isStreaming = isStreaming,
                                activeSource = activeSource,
                                syncMetrics = syncMetrics,
                                waveform = waveform,
                                encryptedAudio = settings.encryptAudioStream,
                                onToggleStreaming = viewModel::toggleStreaming,
                                onNavigateConnect = { navigateTo(AppRoute.ConnectDevices) }
                            )
                        }

                        composable<AppRoute.SyncSettings> {
                            SyncSettingsScreen(
                                settings = settings,
                                syncMetrics = syncMetrics,
                                onSelectPreset = viewModel::selectLatencyPreset,
                                onTargetBufferChange = viewModel::setTargetBufferMs,
                                onCalibrationChange = viewModel::setCalibrationOffsetMs,
                                onDriftCorrectionToggle = viewModel::setDriftCorrection
                            )
                        }

                        composable<AppRoute.VolumeControls> {
                            VolumeControlsScreen(
                                connectionStatus = connectionStatus,
                                connectedDesktop = connectedDesktop,
                                volumeState = volumeState,
                                onLaptopVolumeChange = viewModel::setLaptopVolume,
                                onToggleLaptopMute = viewModel::toggleLaptopMute,
                                onAndroidVolumeChange = viewModel::setAndroidVolume,
                                onToggleAndroidMute = viewModel::toggleAndroidMute,
                                onResetVolumes = viewModel::resetVolumes
                            )
                        }

                        composable<AppRoute.AudioSources> {
                            AudioSourcesScreen(
                                activeSource = activeSource,
                                androidMicEnabled = androidMicEnabled,
                                waveform = waveform,
                                connectionStatus = connectionStatus,
                                onSelectSource = viewModel::selectAudioSource,
                                onToggleAndroidMic = viewModel::setAndroidMicEnabled
                            )
                        }

                        composable<AppRoute.DeviceSettings> {
                            DeviceSettingsScreen(
                                settings = settings,
                                onUpdateSettings = viewModel::updateDeviceSettings,
                                onClearSavedPairing = viewModel::clearSavedPairing
                            )
                        }

                        composable<AppRoute.AboutApp> {
                            AboutAppScreen()
                        }
                    }
                }
            }
        }
    }
}
