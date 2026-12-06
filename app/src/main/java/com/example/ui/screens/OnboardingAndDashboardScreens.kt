package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AudioSourceType
import com.example.model.ConnectionStatus
import com.example.model.ConnectionTransport
import com.example.model.DiscoveredDesktop
import com.example.model.SyncMetrics
import com.example.model.VolumeState
import com.example.model.WaveformSnapshot
import com.example.ui.components.ConnectionStatusPill
import com.example.ui.components.GlowingAudioWaveLogo
import com.example.ui.components.LiveSpectrumVisualizer
import com.example.ui.components.StudioCard
import com.example.ui.components.VolumeChannelControl
import com.example.ui.navigation.AppRoute
import com.example.ui.theme.DeepPurple
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.MutedLavender
import com.example.ui.theme.NeonGlow
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.UsbCyan
import kotlin.math.roundToInt

@Composable
fun WelcomeScreen(
    onEnterDashboard: () -> Unit,
    onQuickConnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(230.dp)
                .clip(MaterialTheme.shapes.large)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_hero_soundwave),
                contentDescription = "Fam Sound Tracker glowing waveform hero art",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                ObsidianBlack.copy(alpha = 0.2f),
                                ObsidianBlack.copy(alpha = 0.88f)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(20.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlowingAudioWaveLogo(size = 54.dp, active = true)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "FAM SOUND TRACKER",
                            style = MaterialTheme.typography.labelMedium,
                            color = NeonGlow
                        )
                        Text(
                            text = "Dual-Device Studio Sync",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }
        }

        StudioCard(highlighted = true) {
            Text(
                text = "Stream Laptop Audio to Android in Real Time",
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Turn your Android phone into a synchronized second speaker over Wi-Fi or USB with 48 kHz stereo PCM audio, adaptive jitter buffering, and independent device volume sliders.",
                style = MaterialTheme.typography.bodyMedium,
                color = MutedLavender
            )
            Spacer(modifier = Modifier.height(16.dp))
            FeatureHighlightRow(
                icon = Icons.Default.Wifi,
                title = "Wi-Fi LAN & USB Tunnel",
                subtitle = "Encrypted AES-256-GCM control & audio with automatic reconnection"
            )
            Spacer(modifier = Modifier.height(10.dp))
            FeatureHighlightRow(
                icon = Icons.Default.Sync,
                title = "NTP-Style Clock & Calibration",
                subtitle = "1ms fine latency calibration and drift correction across Windows, macOS & Linux"
            )
            Spacer(modifier = Modifier.height(10.dp))
            FeatureHighlightRow(
                icon = Icons.Default.Security,
                title = "Explicit Pairing Security",
                subtitle = "ECDH P-256 key exchange authenticated with QR code or 6-digit pairing PIN"
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onQuickConnect,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("welcome_connect_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = NeonPurple,
                    contentColor = ObsidianBlack
                )
            ) {
                Icon(Icons.Default.Link, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Connect Laptop Companion", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = onEnterDashboard,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("welcome_dashboard_button")
            ) {
                Text("Open Studio Dashboard")
            }
        }
    }
}

@Composable
private fun FeatureHighlightRow(icon: ImageVector, title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            shape = CircleShape,
            color = DeepPurple,
            modifier = Modifier.size(36.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = NeonGlow, modifier = Modifier.size(18.dp))
            }
        }
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MutedLavender)
        }
    }
}

@Composable
fun DashboardScreen(
    connectionStatus: ConnectionStatus,
    connectedDesktop: DiscoveredDesktop?,
    isStreaming: Boolean,
    activeSource: AudioSourceType,
    volumeState: VolumeState,
    syncMetrics: SyncMetrics,
    waveform: WaveformSnapshot,
    statusMessage: String,
    onToggleStreaming: () -> Unit,
    onAndroidVolumeChange: (Float) -> Unit,
    onToggleAndroidMute: () -> Unit,
    onLaptopVolumeChange: (Float) -> Unit,
    onToggleLaptopMute: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            StudioCard(highlighted = connectionStatus == ConnectionStatus.CONNECTED) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlowingAudioWaveLogo(size = 46.dp, active = isStreaming)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = connectedDesktop?.name ?: "No Companion Linked",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = statusMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MutedLavender
                            )
                        }
                    }
                    ConnectionStatusPill(status = connectionStatus)
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricChip(
                        label = "TRANSPORT",
                        value = connectedDesktop?.transport?.label ?: "Standby",
                        icon = if (connectedDesktop?.transport == ConnectionTransport.USB) Icons.Default.Usb else Icons.Default.Wifi,
                        tint = if (connectedDesktop?.transport == ConnectionTransport.USB) UsbCyan else NeonGlow,
                        modifier = Modifier.weight(1f)
                    )
                    MetricChip(
                        label = "SIGNAL",
                        value = if (connectedDesktop != null) "${connectedDesktop.signalQualityPercent}%" else "--",
                        icon = Icons.Default.GraphicEq,
                        tint = SignalEmerald,
                        modifier = Modifier.weight(1f)
                    )
                    MetricChip(
                        label = "SYNC RTT",
                        value = if (connectionStatus == ConnectionStatus.CONNECTED) "${syncMetrics.roundTripMs.roundToInt()} ms" else "--",
                        icon = Icons.Default.Sync,
                        tint = NeonPurple,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            if (connectionStatus == ConnectionStatus.CONNECTED) {
                                onToggleStreaming()
                            } else {
                                onNavigate(AppRoute.ConnectDevices)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("dashboard_primary_action"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isStreaming) ElectricViolet else NeonPurple,
                            contentColor = if (isStreaming) MaterialTheme.colorScheme.onSecondary else ObsidianBlack
                        )
                    ) {
                        Icon(
                            imageVector = when {
                                connectionStatus != ConnectionStatus.CONNECTED -> Icons.Default.Link
                                isStreaming -> Icons.Default.Pause
                                else -> Icons.Default.PlayArrow
                            },
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = when {
                                connectionStatus != ConnectionStatus.CONNECTED -> "Connect Laptop"
                                isStreaming -> "Pause Stream"
                                else -> "Resume Stream"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }

                    OutlinedButton(
                        onClick = { onNavigate(AppRoute.AudioStreaming) },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("dashboard_open_stream")
                    ) {
                        Text("Telemetry")
                    }
                }
            }
        }

        item {
            StudioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Live Audio Monitor", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${activeSource.label} • 48 kHz PCM",
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonGlow
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                LiveSpectrumVisualizer(waveform = waveform, isStreaming = isStreaming)
            }
        }

        item {
            VolumeChannelControl(
                title = "Laptop Speaker",
                subtitle = connectedDesktop?.osPlatform ?: "Remote Companion Output",
                icon = Icons.Default.Computer,
                volume = volumeState.laptopVolume,
                isMuted = volumeState.laptopMuted,
                onVolumeChange = onLaptopVolumeChange,
                onToggleMute = onToggleLaptopMute,
                sliderTestTag = "dashboard_laptop_volume_slider",
                muteTestTag = "dashboard_laptop_mute_button"
            )
        }

        item {
            VolumeChannelControl(
                title = "Android Speaker",
                subtitle = "Local AudioTrack Output",
                icon = Icons.Default.PhoneAndroid,
                volume = volumeState.androidVolume,
                isMuted = volumeState.androidMuted,
                onVolumeChange = onAndroidVolumeChange,
                onToggleMute = onToggleAndroidMute,
                sliderTestTag = "dashboard_android_volume_slider",
                muteTestTag = "dashboard_android_mute_button"
            )
        }

        item {
            Text("Studio Modules", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(10.dp))
            val modules = listOf(
                Triple(AppRoute.ConnectDevices, "Connect Devices", Icons.Default.Link),
                Triple(AppRoute.AudioStreaming, "Audio Streaming", Icons.Default.GraphicEq),
                Triple(AppRoute.SyncSettings, "Sync & Latency", Icons.Default.Tune),
                Triple(AppRoute.VolumeControls, "Volume Mixer", Icons.AutoMirrored.Filled.VolumeUp),
                Triple(AppRoute.AudioSources, "Audio Sources", Icons.Default.Mic),
                Triple(AppRoute.DeviceSettings, "Device Settings", Icons.Default.Settings),
                Triple(AppRoute.AboutApp, "About & Guide", Icons.Default.Info)
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                modules.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        pair.forEach { (route, title, icon) ->
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = SurfaceElevated,
                                tonalElevation = 2.dp,
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .clip(MaterialTheme.shapes.medium)
                                    .clickable { onNavigate(route) }
                                    .testTag("module_card_${route::class.simpleName}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(icon, contentDescription = null, tint = NeonPurple)
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricChip(
    label: String,
    value: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = DeepPurple.copy(alpha = 0.45f)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
                Text(label, style = MaterialTheme.typography.labelSmall, color = MutedLavender)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(value, style = MaterialTheme.typography.labelLarge, color = tint)
        }
    }
}
