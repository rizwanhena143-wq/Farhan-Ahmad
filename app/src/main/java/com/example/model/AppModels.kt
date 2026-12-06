package com.example.model

import kotlinx.serialization.Serializable

enum class ConnectionTransport(val label: String, val description: String) {
    WIFI("Wi-Fi LAN", "Low-latency UDP/TCP over local wireless network"),
    USB("USB Tunnel", "Ultra-stable wired link via ADB USB reverse or USB tethering")
}

enum class ConnectionStatus(val label: String) {
    DISCONNECTED("Disconnected"),
    DISCOVERING("Scanning LAN"),
    PAIRING("Authenticating"),
    CONNECTED("Synchronized"),
    RECONNECTING("Reconnecting"),
    ERROR("Connection Error")
}

enum class AudioSourceType(val wireValue: String, val label: String, val detail: String) {
    LAPTOP_SYSTEM("system", "Laptop System Audio", "Loopback capture of all desktop playback"),
    LAPTOP_MIC("mic", "Laptop Microphone", "Stream laptop mic input to Android speakers"),
    LAPTOP_MIXED("mixed", "System + Laptop Mic", "Mix desktop audio with laptop microphone"),
    ANDROID_MIC("android_mic", "Android Microphone Uplink", "Send phone mic audio to desktop companion")
}

enum class LatencyPreset(
    val label: String,
    val bufferMs: Int,
    val description: String
) {
    ULTRA_LOW("Ultra Low", 20, "Best for wired USB or strong 5 GHz Wi-Fi"),
    BALANCED("Balanced", 45, "Recommended low-latency sync with jitter protection"),
    STABLE("High Stability", 95, "Extra buffer for congested or 2.4 GHz networks"),
    CUSTOM("Custom", 60, "Manual buffer & calibration target")
}

data class DiscoveredDesktop(
    val id: String,
    val name: String,
    val host: String,
    val controlPort: Int = 49151,
    val audioPort: Int = 49152,
    val osPlatform: String = "Desktop",
    val transport: ConnectionTransport = ConnectionTransport.WIFI,
    val signalQualityPercent: Int = 92,
    val estimatedRttMs: Double = 0.0,
    val requiresPairing: Boolean = true
)

data class PairingPayload(
    val host: String,
    val port: Int,
    val pairingCode: String,
    val deviceName: String,
    val osPlatform: String
)

data class SyncMetrics(
    val clockOffsetMs: Double = 0.0,
    val roundTripMs: Double = 0.0,
    val jitterMs: Double = 0.0,
    val bufferFillMs: Double = 0.0,
    val packetLossPercent: Double = 0.0,
    val driftPpm: Double = 0.0,
    val packetsReceived: Long = 0L,
    val packetsDropped: Long = 0L,
    val packetsRecovered: Long = 0L,
    val effectiveDelayMs: Double = 0.0,
    val bitrateKbps: Int = 1536
)

data class VolumeState(
    val laptopVolume: Float = 0.85f,
    val androidVolume: Float = 0.85f,
    val laptopMuted: Boolean = false,
    val androidMuted: Boolean = false
)

data class WaveformSnapshot(
    val leftRms: Float = 0f,
    val rightRms: Float = 0f,
    val spectrumBars: List<Float> = List(20) { 0f },
    val androidMicActive: Boolean = false,
    val androidMicRms: Float = 0f
)

@Serializable
data class AppSettings(
    val onboardingCompleted: Boolean = false,
    val lastHost: String = "",
    val lastPort: Int = 49151,
    val lastDeviceName: String = "",
    val lastPairingCode: String = "",
    val preferredTransport: String = ConnectionTransport.WIFI.name,
    val latencyPreset: String = LatencyPreset.BALANCED.name,
    val targetBufferMs: Int = 45,
    val calibrationOffsetMs: Int = 0,
    val driftCorrectionEnabled: Boolean = true,
    val autoReconnect: Boolean = true,
    val encryptAudioStream: Boolean = true,
    val keepScreenAwake: Boolean = false,
    val batteryOptimizedBuffer: Boolean = false,
    val useTcpAudioFallback: Boolean = false
)
