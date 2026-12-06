package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.StreamingSessionManager
import com.example.model.AppSettings
import com.example.model.AudioSourceType
import com.example.model.ConnectionStatus
import com.example.model.ConnectionTransport
import com.example.model.DiscoveredDesktop
import com.example.model.LatencyPreset
import com.example.model.PairingPayload
import com.example.model.SyncMetrics
import com.example.model.VolumeState
import com.example.model.WaveformSnapshot
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class FamSoundViewModel(application: Application) : AndroidViewModel(application) {
    private val session = StreamingSessionManager.getInstance(application)

    val settings: StateFlow<AppSettings> = session.settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val connectionStatus: StateFlow<ConnectionStatus> = session.connectionStatus
    val connectedDesktop: StateFlow<DiscoveredDesktop?> = session.connectedDesktop
    val isStreaming: StateFlow<Boolean> = session.isStreaming
    val activeSource: StateFlow<AudioSourceType> = session.activeSource
    val volumeState: StateFlow<VolumeState> = session.volumeState
    val syncMetrics: StateFlow<SyncMetrics> = session.syncMetrics
    val waveform: StateFlow<WaveformSnapshot> = session.waveform
    val statusMessage: StateFlow<String> = session.statusMessage
    val lastError: StateFlow<String?> = session.lastError
    val androidMicEnabled: StateFlow<Boolean> = session.androidMicEnabled
    val discoveredDevices: StateFlow<List<DiscoveredDesktop>> = session.discoveryManager.discoveredDevices
    val isScanning: StateFlow<Boolean> = session.discoveryManager.isScanning

    fun startDiscovery() {
        session.discoveryManager.startDiscovery(viewModelScope)
    }

    fun stopDiscovery() {
        session.discoveryManager.stopDiscovery()
    }

    fun refreshDiscovery() {
        viewModelScope.launch {
            session.discoveryManager.refreshOnce()
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            session.settingsRepository.update { it.copy(onboardingCompleted = true) }
        }
    }

    fun connect(
        host: String,
        port: Int,
        pairingCode: String,
        deviceName: String,
        osPlatform: String,
        transport: ConnectionTransport
    ) {
        session.connect(host, port, pairingCode, deviceName, osPlatform, transport)
    }

    fun connectWithPayload(payload: PairingPayload, transport: ConnectionTransport) {
        session.connectWithPayload(payload, transport)
    }

    fun disconnect() {
        session.disconnect()
    }

    fun toggleStreaming() {
        session.toggleStreaming()
    }

    fun setAndroidVolume(vol: Float) {
        session.setAndroidVolume(vol)
    }

    fun toggleAndroidMute() {
        session.toggleAndroidMute()
    }

    fun setLaptopVolume(vol: Float) {
        session.setLaptopVolume(vol)
    }

    fun toggleLaptopMute() {
        session.toggleLaptopMute()
    }

    fun resetVolumes() {
        session.resetVolumes()
    }

    fun selectAudioSource(source: AudioSourceType) {
        session.selectAudioSource(source)
    }

    fun setAndroidMicEnabled(enabled: Boolean): Boolean {
        return session.toggleAndroidMic(enabled)
    }

    fun selectLatencyPreset(preset: LatencyPreset) {
        session.updateSyncSettings(preset = preset, targetBufferMs = preset.bufferMs)
    }

    fun setTargetBufferMs(ms: Int) {
        session.updateSyncSettings(preset = LatencyPreset.CUSTOM, targetBufferMs = ms)
    }

    fun setCalibrationOffsetMs(offsetMs: Int) {
        session.updateSyncSettings(calibrationOffsetMs = offsetMs)
    }

    fun setDriftCorrection(enabled: Boolean) {
        session.updateSyncSettings(driftCorrectionEnabled = enabled)
    }

    fun updateDeviceSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            session.settingsRepository.update(transform)
        }
    }

    fun clearSavedPairing() {
        viewModelScope.launch {
            session.settingsRepository.update {
                it.copy(lastHost = "", lastDeviceName = "", lastPairingCode = "")
            }
        }
    }

    override fun onCleared() {
        session.discoveryManager.stopDiscovery()
        super.onCleared()
    }
}
