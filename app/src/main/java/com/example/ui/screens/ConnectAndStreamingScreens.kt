package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.model.AppSettings
import com.example.model.AudioSourceType
import com.example.model.ConnectionStatus
import com.example.model.ConnectionTransport
import com.example.model.DiscoveredDesktop
import com.example.model.LatencyPreset
import com.example.model.PairingPayload
import com.example.model.SyncMetrics
import com.example.model.WaveformSnapshot
import com.example.protocol.ProtocolConstants
import com.example.ui.components.ConnectionStatusPill
import com.example.ui.components.LiveSpectrumVisualizer
import com.example.ui.components.QrScannerDialog
import com.example.ui.components.StudioCard
import com.example.ui.theme.DeepPurple
import com.example.ui.theme.ErrorCoral
import com.example.ui.theme.MutedLavender
import com.example.ui.theme.NeonGlow
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.UsbCyan
import kotlin.math.roundToInt

@Composable
fun ConnectDevicesScreen(
    settings: AppSettings,
    connectionStatus: ConnectionStatus,
    connectedDesktop: DiscoveredDesktop?,
    discoveredDevices: List<DiscoveredDesktop>,
    isScanning: Boolean,
    statusMessage: String,
    lastError: String?,
    onStartDiscovery: () -> Unit,
    onStopDiscovery: () -> Unit,
    onRefreshDiscovery: () -> Unit,
    onConnect: (host: String, port: Int, code: String, name: String, os: String, transport: ConnectionTransport) -> Unit,
    onConnectPayload: (PairingPayload, ConnectionTransport) -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    DisposableEffect(Unit) {
        onStartDiscovery()
        onDispose { onStopDiscovery() }
    }

    var selectedTransport by remember(settings.preferredTransport) {
        mutableStateOf(
            runCatching { ConnectionTransport.valueOf(settings.preferredTransport) }
                .getOrDefault(ConnectionTransport.WIFI)
        )
    }
    var hostInput by remember(settings.lastHost) {
        mutableStateOf(
            if (selectedTransport == ConnectionTransport.USB && settings.lastHost.isBlank()) "127.0.0.1"
            else settings.lastHost
        )
    }
    var portInput by remember(settings.lastPort) { mutableStateOf(settings.lastPort.toString()) }
    var pairingCodeInput by remember(settings.lastPairingCode) { mutableStateOf(settings.lastPairingCode) }
    var showQrScanner by remember { mutableStateOf(false) }

    if (showQrScanner) {
        QrScannerDialog(
            onDismiss = { showQrScanner = false },
            onScanned = { payload ->
                showQrScanner = false
                hostInput = payload.host
                portInput = payload.port.toString()
                pairingCodeInput = payload.pairingCode
                onConnectPayload(payload, selectedTransport)
            }
        )
    }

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
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Device Connection", style = MaterialTheme.typography.headlineSmall)
                        Text(statusMessage, style = MaterialTheme.typography.bodyMedium, color = MutedLavender)
                    }
                    ConnectionStatusPill(status = connectionStatus)
                }

                if (!lastError.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = lastError,
                        style = MaterialTheme.typography.bodyMedium,
                        color = ErrorCoral
                    )
                }

                if (connectedDesktop != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onDisconnect,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("disconnect_button")
                    ) {
                        Icon(Icons.Default.LinkOff, contentDescription = null, tint = ErrorCoral)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Disconnect from ${connectedDesktop.name}", color = ErrorCoral)
                    }
                }
            }
        }

        item {
            StudioCard {
                Text("Transport Mode", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ConnectionTransport.entries.forEach { transport ->
                        FilterChip(
                            selected = selectedTransport == transport,
                            onClick = {
                                selectedTransport = transport
                                if (transport == ConnectionTransport.USB && hostInput.isBlank()) {
                                    hostInput = "127.0.0.1"
                                }
                            },
                            label = { Text(transport.label) },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (transport == ConnectionTransport.USB) Icons.Default.Usb else Icons.Default.Wifi,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            modifier = Modifier.testTag("transport_chip_${transport.name.lowercase()}")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (selectedTransport == ConnectionTransport.USB) {
                        "USB Tunnel connects via ADB reverse (adb reverse tcp:49151 tcp:49151 && adb reverse tcp:49152 tcp:49152) on 127.0.0.1 or USB Tethering IP."
                    } else {
                        "Wi-Fi LAN uses UDP audio streaming with ECDH P-256 + AES-256-GCM encrypted control."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedLavender
                )
            }
        }

        item {
            StudioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Pair with Code or QR", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(
                        onClick = { showQrScanner = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("open_qr_scanner_button")
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Scan QR")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = hostInput,
                        onValueChange = { hostInput = it },
                        label = { Text("Laptop IP / Host") },
                        placeholder = { Text("192.168.1.42 or 127.0.0.1") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(2f)
                            .testTag("host_ip_input")
                    )
                    OutlinedTextField(
                        value = portInput,
                        onValueChange = { portInput = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Port") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("host_port_input")
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = pairingCodeInput,
                    onValueChange = { pairingCodeInput = it.filter { ch -> ch.isDigit() }.take(6) },
                    label = { Text("6-Digit Pairing Code") },
                    placeholder = { Text("Shown on Laptop Companion") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pairing_code_input")
                )

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = {
                        val port = portInput.toIntOrNull() ?: ProtocolConstants.CONTROL_PORT
                        onConnect(
                            hostInput,
                            port,
                            pairingCodeInput,
                            hostInput,
                            selectedTransport.label,
                            selectedTransport
                        )
                    },
                    enabled = hostInput.isNotBlank() && pairingCodeInput.length >= 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("pair_connect_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NeonPurple,
                        contentColor = ObsidianBlack
                    )
                ) {
                    Text("Authenticate & Connect", fontWeight = FontWeight.Bold)
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Discovered Companions", style = MaterialTheme.typography.titleMedium)
                    if (isScanning) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = NeonPurple)
                    }
                }
                IconButton(
                    onClick = onRefreshDiscovery,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("refresh_discovery_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh discovered devices", tint = NeonGlow)
                }
            }
        }

        if (discoveredDevices.isEmpty()) {
            item {
                StudioCard {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Default.Computer, contentDescription = null, tint = MutedLavender, modifier = Modifier.size(34.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Listening for Fam Sound Companions on LAN & USB...", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Start the desktop companion on Windows, macOS, or Linux on the same Wi-Fi network, or plug in USB with ADB reverse.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedLavender
                        )
                    }
                }
            }
        } else {
            items(discoveredDevices, key = { it.id }) { device ->
                StudioCard(
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.medium)
                        .clickable {
                            hostInput = device.host
                            portInput = device.controlPort.toString()
                            selectedTransport = device.transport
                            if (pairingCodeInput.length >= 4) {
                                onConnect(
                                    device.host,
                                    device.controlPort,
                                    pairingCodeInput,
                                    device.name,
                                    device.osPlatform,
                                    device.transport
                                )
                            }
                        }
                        .testTag("discovered_device_${device.id}")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(device.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${device.osPlatform} • ${device.host}:${device.controlPort}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MutedLavender
                            )
                        }
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = DeepPurple
                        ) {
                            Text(
                                text = "${device.signalQualityPercent}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (device.transport == ConnectionTransport.USB) UsbCyan else SignalEmerald,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AudioStreamingScreen(
    connectionStatus: ConnectionStatus,
    isStreaming: Boolean,
    activeSource: AudioSourceType,
    syncMetrics: SyncMetrics,
    waveform: WaveformSnapshot,
    encryptedAudio: Boolean,
    onToggleStreaming: () -> Unit,
    onNavigateConnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var notifGranted by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            } else true
        )
    }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifGranted = granted
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            StudioCard(highlighted = isStreaming) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Audio Streaming Engine", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            text = "48 kHz • 16-bit Stereo PCM • ${syncMetrics.bitrateKbps} kbps",
                            style = MaterialTheme.typography.labelMedium,
                            color = NeonGlow
                        )
                    }
                    ConnectionStatusPill(status = connectionStatus)
                }

                Spacer(modifier = Modifier.height(16.dp))
                LiveSpectrumVisualizer(waveform = waveform, isStreaming = isStreaming)
                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = {
                        if (connectionStatus == ConnectionStatus.CONNECTED) onToggleStreaming()
                        else onNavigateConnect()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("streaming_toggle_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isStreaming) DeepPurple else NeonPurple,
                        contentColor = if (isStreaming) NeonGlow else ObsidianBlack
                    )
                ) {
                    Icon(if (isStreaming) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = when {
                            connectionStatus != ConnectionStatus.CONNECTED -> "Connect Companion to Stream"
                            isStreaming -> "Pause Audio Playback"
                            else -> "Start Audio Playback"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (!notifGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            item {
                StudioCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = NeonPurple)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Background Playback Notification", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Allow notification permission so the foreground service notification stays visible when minimized.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MutedLavender
                            )
                        }
                        OutlinedButton(onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                            Text("Allow")
                        }
                    }
                }
            }
        }

        item {
            StudioCard {
                Text("Stream Pipeline Telemetry", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(12.dp))
                TelemetryRow("Active Source", activeSource.label)
                TelemetryRow("Transport Security", if (encryptedAudio) "AES-256-GCM Encrypted" else "Plain PCM (Trusted LAN/USB)")
                TelemetryRow("Jitter Buffer Fill", "${syncMetrics.bufferFillMs.roundToInt()} ms")
                TelemetryRow("Measured Jitter", String.format("%.2f ms", syncMetrics.jitterMs))
                TelemetryRow("Packets Received", "${syncMetrics.packetsReceived}")
                TelemetryRow("PLC Recovered Frames", "${syncMetrics.packetsRecovered}")
                TelemetryRow("Dropped / Late Packets", "${syncMetrics.packetsDropped}")
                TelemetryRow("Packet Loss Rate", String.format("%.2f%%", syncMetrics.packetLossPercent))
            }
        }
    }
}

@Composable
fun SyncSettingsScreen(
    settings: AppSettings,
    syncMetrics: SyncMetrics,
    onSelectPreset: (LatencyPreset) -> Unit,
    onTargetBufferChange: (Int) -> Unit,
    onCalibrationChange: (Int) -> Unit,
    onDriftCorrectionToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val activePreset = runCatching { LatencyPreset.valueOf(settings.latencyPreset) }
        .getOrDefault(LatencyPreset.BALANCED)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            StudioCard(highlighted = true) {
                Text("Clock Synchronization", style = MaterialTheme.typography.headlineSmall)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Continuous NTP-style timestamp exchange aligns laptop and Android speaker playback while compensating for hardware crystal drift.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedLavender
                )
                Spacer(modifier = Modifier.height(12.dp))
                TelemetryRow("Clock Offset", String.format("%+.2f ms", syncMetrics.clockOffsetMs))
                TelemetryRow("Network Round-Trip", String.format("%.2f ms", syncMetrics.roundTripMs))
                TelemetryRow("Estimated Clock Drift", String.format("%+.1f ppm", syncMetrics.driftPpm))
                TelemetryRow("Effective Playback Delay", String.format("~%.1f ms", syncMetrics.effectiveDelayMs))
            }
        }

        item {
            StudioCard {
                Text("Latency & Buffer Presets", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LatencyPreset.entries.filter { it != LatencyPreset.CUSTOM }.forEach { preset ->
                        FilterChip(
                            selected = activePreset == preset,
                            onClick = { onSelectPreset(preset) },
                            label = { Text("${preset.label} (${preset.bufferMs}ms)") },
                            modifier = Modifier.testTag("preset_chip_${preset.name.lowercase()}")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(activePreset.description, style = MaterialTheme.typography.bodyMedium, color = MutedLavender)

                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Adaptive Jitter Buffer Target", style = MaterialTheme.typography.titleMedium)
                    Text("${settings.targetBufferMs} ms", style = MaterialTheme.typography.labelLarge, color = NeonGlow)
                }
                Slider(
                    value = settings.targetBufferMs.toFloat(),
                    onValueChange = { onTargetBufferChange(it.roundToInt()) },
                    valueRange = 15f..220f,
                    modifier = Modifier.testTag("buffer_target_slider")
                )
            }
        }

        item {
            StudioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Manual Latency Calibration", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Fine-tune speaker alignment offset if phone AudioTrack or Bluetooth/DAC delay differs from laptop.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedLavender
                        )
                    }
                    Text(
                        text = "${if (settings.calibrationOffsetMs >= 0) "+" else ""}${settings.calibrationOffsetMs} ms",
                        style = MaterialTheme.typography.labelLarge,
                        color = NeonGlow
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { onCalibrationChange((settings.calibrationOffsetMs - 5).coerceIn(-150, 150)) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("calibration_minus_5")
                    ) {
                        Icon(Icons.Default.Remove, contentDescription = "Decrease offset by 5ms")
                    }
                    Slider(
                        value = settings.calibrationOffsetMs.toFloat(),
                        onValueChange = { onCalibrationChange(it.roundToInt()) },
                        valueRange = -150f..150f,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("calibration_slider")
                    )
                    IconButton(
                        onClick = { onCalibrationChange((settings.calibrationOffsetMs + 5).coerceIn(-150, 150)) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("calibration_plus_5")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Increase offset by 5ms")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Adaptive Drift Correction", style = MaterialTheme.typography.titleMedium)
                        Text("Prevents gradual audio lag over long playback sessions", style = MaterialTheme.typography.bodyMedium, color = MutedLavender)
                    }
                    Switch(
                        checked = settings.driftCorrectionEnabled,
                        onCheckedChange = onDriftCorrectionToggle,
                        modifier = Modifier.testTag("drift_correction_switch")
                    )
                }
            }
        }
    }
}

@Composable
internal fun TelemetryRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MutedLavender)
        Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}
