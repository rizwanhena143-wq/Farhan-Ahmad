package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AppSettings
import com.example.model.ConnectionTransport
import com.example.model.LatencyPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.famSoundDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "fam_sound_tracker_prefs"
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val LAST_HOST = stringPreferencesKey("last_host")
        val LAST_PORT = intPreferencesKey("last_port")
        val LAST_DEVICE_NAME = stringPreferencesKey("last_device_name")
        val LAST_PAIRING_CODE = stringPreferencesKey("last_pairing_code")
        val PREFERRED_TRANSPORT = stringPreferencesKey("preferred_transport")
        val LATENCY_PRESET = stringPreferencesKey("latency_preset")
        val TARGET_BUFFER_MS = intPreferencesKey("target_buffer_ms")
        val CALIBRATION_OFFSET_MS = intPreferencesKey("calibration_offset_ms")
        val DRIFT_CORRECTION = booleanPreferencesKey("drift_correction")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        val ENCRYPT_AUDIO = booleanPreferencesKey("encrypt_audio")
        val KEEP_SCREEN_AWAKE = booleanPreferencesKey("keep_screen_awake")
        val BATTERY_OPTIMIZED = booleanPreferencesKey("battery_optimized")
        val USE_TCP_AUDIO_FALLBACK = booleanPreferencesKey("use_tcp_audio_fallback")
    }

    val settingsFlow: Flow<AppSettings> = context.famSoundDataStore.data.map { prefs ->
        AppSettings(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            lastHost = prefs[Keys.LAST_HOST] ?: "",
            lastPort = prefs[Keys.LAST_PORT] ?: 49151,
            lastDeviceName = prefs[Keys.LAST_DEVICE_NAME] ?: "",
            lastPairingCode = prefs[Keys.LAST_PAIRING_CODE] ?: "",
            preferredTransport = prefs[Keys.PREFERRED_TRANSPORT] ?: ConnectionTransport.WIFI.name,
            latencyPreset = prefs[Keys.LATENCY_PRESET] ?: LatencyPreset.BALANCED.name,
            targetBufferMs = prefs[Keys.TARGET_BUFFER_MS] ?: 45,
            calibrationOffsetMs = prefs[Keys.CALIBRATION_OFFSET_MS] ?: 0,
            driftCorrectionEnabled = prefs[Keys.DRIFT_CORRECTION] ?: true,
            autoReconnect = prefs[Keys.AUTO_RECONNECT] ?: true,
            encryptAudioStream = prefs[Keys.ENCRYPT_AUDIO] ?: true,
            keepScreenAwake = prefs[Keys.KEEP_SCREEN_AWAKE] ?: false,
            batteryOptimizedBuffer = prefs[Keys.BATTERY_OPTIMIZED] ?: false,
            useTcpAudioFallback = prefs[Keys.USE_TCP_AUDIO_FALLBACK] ?: false
        )
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.famSoundDataStore.edit { prefs ->
            val current = AppSettings(
                onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
                lastHost = prefs[Keys.LAST_HOST] ?: "",
                lastPort = prefs[Keys.LAST_PORT] ?: 49151,
                lastDeviceName = prefs[Keys.LAST_DEVICE_NAME] ?: "",
                lastPairingCode = prefs[Keys.LAST_PAIRING_CODE] ?: "",
                preferredTransport = prefs[Keys.PREFERRED_TRANSPORT] ?: ConnectionTransport.WIFI.name,
                latencyPreset = prefs[Keys.LATENCY_PRESET] ?: LatencyPreset.BALANCED.name,
                targetBufferMs = prefs[Keys.TARGET_BUFFER_MS] ?: 45,
                calibrationOffsetMs = prefs[Keys.CALIBRATION_OFFSET_MS] ?: 0,
                driftCorrectionEnabled = prefs[Keys.DRIFT_CORRECTION] ?: true,
                autoReconnect = prefs[Keys.AUTO_RECONNECT] ?: true,
                encryptAudioStream = prefs[Keys.ENCRYPT_AUDIO] ?: true,
                keepScreenAwake = prefs[Keys.KEEP_SCREEN_AWAKE] ?: false,
                batteryOptimizedBuffer = prefs[Keys.BATTERY_OPTIMIZED] ?: false,
                useTcpAudioFallback = prefs[Keys.USE_TCP_AUDIO_FALLBACK] ?: false
            )
            val updated = transform(current)
            prefs[Keys.ONBOARDING_COMPLETED] = updated.onboardingCompleted
            prefs[Keys.LAST_HOST] = updated.lastHost
            prefs[Keys.LAST_PORT] = updated.lastPort
            prefs[Keys.LAST_DEVICE_NAME] = updated.lastDeviceName
            prefs[Keys.LAST_PAIRING_CODE] = updated.lastPairingCode
            prefs[Keys.PREFERRED_TRANSPORT] = updated.preferredTransport
            prefs[Keys.LATENCY_PRESET] = updated.latencyPreset
            prefs[Keys.TARGET_BUFFER_MS] = updated.targetBufferMs
            prefs[Keys.CALIBRATION_OFFSET_MS] = updated.calibrationOffsetMs
            prefs[Keys.DRIFT_CORRECTION] = updated.driftCorrectionEnabled
            prefs[Keys.AUTO_RECONNECT] = updated.autoReconnect
            prefs[Keys.ENCRYPT_AUDIO] = updated.encryptAudioStream
            prefs[Keys.KEEP_SCREEN_AWAKE] = updated.keepScreenAwake
            prefs[Keys.BATTERY_OPTIMIZED] = updated.batteryOptimizedBuffer
            prefs[Keys.USE_TCP_AUDIO_FALLBACK] = updated.useTcpAudioFallback
        }
    }
}
