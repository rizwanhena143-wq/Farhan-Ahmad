package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.model.AppSettings
import com.example.model.AudioSourceType
import com.example.model.ConnectionStatus
import com.example.model.DiscoveredDesktop
import com.example.model.VolumeState
import com.example.model.WaveformSnapshot
import com.example.ui.components.GlowingAudioWaveLogo
import com.example.ui.components.StudioCard
import com.example.ui.components.VolumeChannelControl
import com.example.ui.theme.ErrorCoral
import com.example.ui.theme.MutedLavender
import com.example.ui.theme.NeonGlow
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SignalEmerald

@Composable
fun VolumeControlsScreen(
    connectionStatus: ConnectionStatus,
    connectedDesktop: DiscoveredDesktop?,
    volumeState: VolumeState,
    onLaptopVolumeChange: (Float) -> Unit,
    onToggleLaptopMute: () -> Unit,
    onAndroidVolumeChange: (Float) -> Unit,
    onToggleAndroidMute: () -> Unit,
    onResetVolumes: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        StudioCard {
            Text("Dual-Output Volume Mixer", style = MaterialTheme.typography.headlineSmall)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (connectionStatus == ConnectionStatus.CONNECTED) {
                    "Adjust laptop and Android speakers independently without interrupting the synchronized audio stream."
                } else {
                    "Android volume adjusts immediately; connect your laptop companion to control desktop speaker output remotely."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MutedLavender
            )
        }

        VolumeChannelControl(
            title = connectedDesktop?.name ?: "Laptop Speaker",
            subtitle = "Controlled via encrypted TCP channel",
            icon = Icons.Default.Computer,
            volume = volumeState.laptopVolume,
            isMuted = volumeState.laptopMuted,
            onVolumeChange = onLaptopVolumeChange,
            onToggleMute = onToggleLaptopMute,
            sliderTestTag = "mixer_laptop_volume_slider",
            muteTestTag = "mixer_laptop_mute_button"
        )

        VolumeChannelControl(
            title = "Android Speaker",
            subtitle = "Hardware AudioTrack output gain",
            icon = Icons.Default.PhoneAndroid,
            volume = volumeState.androidVolume,
            isMuted = volumeState.androidMuted,
            onVolumeChange = onAndroidVolumeChange,
            onToggleMute = onToggleAndroidMute,
            sliderTestTag = "mixer_android_volume_slider",
            muteTestTag = "mixer_android_mute_button"
        )

        Button(
            onClick = onResetVolumes,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("reset_volumes_button"),
            colors = ButtonDefaults.buttonColors(
                containerColor = NeonPurple,
                contentColor = ObsidianBlack
            )
        ) {
            Icon(Icons.Default.RestartAlt, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Reset Both Channels to 85%", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun AudioSourcesScreen(
    activeSource: AudioSourceType,
    androidMicEnabled: Boolean,
    waveform: WaveformSnapshot,
    connectionStatus: ConnectionStatus,
    onSelectSource: (AudioSourceType) -> Unit,
    onToggleAndroidMic: (Boolean) -> Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var micPermissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var micNotice by remember { mutableStateOf<String?>(null) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        micPermissionGranted = granted
        if (granted) {
            val started = onToggleAndroidMic(true)
            micNotice = if (started) null else "Connect to a desktop companion first to stream Android mic audio."
        } else {
            micNotice = "Microphone permission denied. Android mic uplink stays disabled."
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            StudioCard {
                Text("Laptop Capture Source", style = MaterialTheme.typography.headlineSmall)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Choose what audio stream the desktop companion captures and sends to your Android phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedLavender
                )
                Spacer(modifier = Modifier.height(12.dp))

                listOf(
                    AudioSourceType.LAPTOP_SYSTEM,
                    AudioSourceType.LAPTOP_MIC,
                    AudioSourceType.LAPTOP_MIXED
                ).forEach { source ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clip(MaterialTheme.shapes.small)
                            .clickable { onSelectSource(source) }
                            .padding(vertical = 8.dp, horizontal = 4.dp)
                            .testTag("source_option_${source.wireValue}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = activeSource == source,
                            onClick = { onSelectSource(source) }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(source.label, style = MaterialTheme.typography.titleMedium)
                            Text(source.detail, style = MaterialTheme.typography.bodyMedium, color = MutedLavender)
                        }
                    }
                }
            }
        }

        item {
            StudioCard(highlighted = androidMicEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Default.Mic,
                            contentDescription = null,
                            tint = if (androidMicEnabled) SignalEmerald else NeonPurple
                        )
                        Column {
                            Text("Android Microphone Uplink", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Optional 48 kHz encrypted mic feed sent to laptop companion",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MutedLavender
                            )
                        }
                    }
                    Switch(
                        checked = androidMicEnabled,
                        onCheckedChange = { enable ->
                            if (!enable) {
                                onToggleAndroidMic(false)
                                micNotice = null
                            } else if (!micPermissionGranted) {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            } else {
                                val started = onToggleAndroidMic(true)
                                micNotice = if (!started && connectionStatus != ConnectionStatus.CONNECTED) {
                                    "Connect to a desktop companion first to stream Android mic audio."
                                } else null
                            }
                        },
                        modifier = Modifier.testTag("android_mic_switch")
                    )
                }

                if (androidMicEnabled) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Live Android Mic Input Level", style = MaterialTheme.typography.labelMedium, color = SignalEmerald)
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { waveform.androidMicRms.coerceIn(0.02f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp),
                        color = SignalEmerald
                    )
                }

                if (micNotice != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(micNotice!!, style = MaterialTheme.typography.bodyMedium, color = ErrorCoral)
                }
            }
        }

        item {
            StudioCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Speaker, contentDescription = null, tint = NeonGlow)
                    Text("Capture & Privacy Compliance", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Fam Sound Tracker never captures protected DRM streams or phone calls. Android microphone capture only activates after explicit runtime permission and user toggle.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedLavender
                )
            }
        }
    }
}

@Composable
fun DeviceSettingsScreen(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onClearSavedPairing: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            StudioCard {
                Text("Network & Security Preferences", style = MaterialTheme.typography.headlineSmall)
                Spacer(modifier = Modifier.height(12.dp))

                SettingToggleRow(
                    icon = Icons.Default.Sync,
                    title = "Auto-Reconnect on Drop",
                    subtitle = "Automatically restore connection with exponential backoff",
                    checked = settings.autoReconnect,
                    testTag = "setting_auto_reconnect",
                    onCheckedChange = { v -> onUpdateSettings { it.copy(autoReconnect = v) } }
                )

                SettingToggleRow(
                    icon = Icons.Default.Lock,
                    title = "Encrypt Audio Packets (AES-256-GCM)",
                    subtitle = "Protects audio packets on shared Wi-Fi networks",
                    checked = settings.encryptAudioStream,
                    testTag = "setting_encrypt_audio",
                    onCheckedChange = { v -> onUpdateSettings { it.copy(encryptAudioStream = v) } }
                )

                SettingToggleRow(
                    icon = Icons.Default.Usb,
                    title = "Force TCP Audio Transport",
                    subtitle = "Required for USB ADB reverse tunnel or strict Wi-Fi routers",
                    checked = settings.useTcpAudioFallback,
                    testTag = "setting_tcp_fallback",
                    onCheckedChange = { v -> onUpdateSettings { it.copy(useTcpAudioFallback = v) } }
                )
            }
        }

        item {
            StudioCard {
                Text("Power & Performance", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(12.dp))

                SettingToggleRow(
                    icon = Icons.Default.BatteryChargingFull,
                    title = "Battery-Optimized AudioTrack",
                    subtitle = "Uses power-saving AudioTrack buffer when ultra-low latency is not required",
                    checked = settings.batteryOptimizedBuffer,
                    testTag = "setting_battery_mode",
                    onCheckedChange = { v -> onUpdateSettings { it.copy(batteryOptimizedBuffer = v) } }
                )

                SettingToggleRow(
                    icon = Icons.Default.PhoneAndroid,
                    title = "Keep Screen Awake",
                    subtitle = "Prevents screen timeout while viewing live waveform telemetry",
                    checked = settings.keepScreenAwake,
                    testTag = "setting_keep_awake",
                    onCheckedChange = { v -> onUpdateSettings { it.copy(keepScreenAwake = v) } }
                )
            }
        }

        item {
            StudioCard {
                Text("Saved Companion Profile", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (settings.lastHost.isNotBlank()) {
                        "${settings.lastDeviceName.ifBlank { settings.lastHost }} (${settings.lastHost}:${settings.lastPort})"
                    } else {
                        "No saved companion host"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedLavender
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onClearSavedPairing,
                    enabled = settings.lastHost.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("clear_pairing_button")
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Clear Saved Pairing Credentials")
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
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
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = NeonPurple)
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MutedLavender)
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
fun AboutAppScreen(modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            StudioCard(highlighted = true) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    GlowingAudioWaveLogo(size = 64.dp, active = true)
                    Column {
                        Text("Fam Sound Tracker", style = MaterialTheme.typography.headlineSmall)
                        Text("Version 1.0 • FST1 Encrypted Audio Protocol", style = MaterialTheme.typography.labelMedium, color = NeonGlow)
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    "Low-latency synchronized audio ecosystem linking Windows, macOS, and Linux laptops with Android devices over Wi-Fi LAN or USB.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedLavender
                )
            }
        }

        item {
            StudioCard {
                Text("Desktop Companion Architecture", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                TelemetryRow("Windows Companion", "WASAPI Loopback + Core Audio Volume API")
                TelemetryRow("macOS Companion", "ScreenCaptureKit System Audio + CoreAudio")
                TelemetryRow("Linux Companion", "PipeWire / PulseAudio Monitor Source")
                TelemetryRow("Security", "ECDH P-256 + HKDF-SHA256 + AES-256-GCM")
                TelemetryRow("Audio Format", "48 kHz • 16-bit Stereo PCM • 10ms Frames")
            }
        }

        item {
            StudioCard {
                Text("Realistic Latency & Hardware Notes", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Zero-millisecond latency is physically impossible over wireless networks and consumer audio HALs. Fam Sound Tracker uses NTP-style 4-timestamp clock synchronization, adaptive jitter buffering (20–95 ms), and manual calibration offsets to align both speakers as tightly as your hardware permits. For lowest variance, use USB Tunnel mode or 5 GHz Wi-Fi.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedLavender
                )
            }
        }
    }
}
